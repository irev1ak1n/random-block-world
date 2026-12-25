"""Usage: python tools/bench_runtime.py [--reps N] [version ...]

Three clients explore new terrain on a dedicated server, with and without the mod. Records tick time, TPS,
chunk delivery, memory and shutdown time. Run it on an otherwise idle machine; variants alternate by rep.
"""
import argparse
import ctypes
import json
import re
import statistics
import subprocess
import time
from ctypes import wintypes
from pathlib import Path

from integration import NETHER, join, tested_jar
from mcserver import ROOT, VERSIONS, Server, java_executable

STEPS = 24
DELAY = 2.5
IDLE_SECONDS = 20


class Counters(ctypes.Structure):
    _fields_ = [("cb", wintypes.DWORD), ("PageFaultCount", wintypes.DWORD),
                ("PeakWorkingSetSize", ctypes.c_size_t), ("WorkingSetSize", ctypes.c_size_t),
                ("QuotaPeakPagedPoolUsage", ctypes.c_size_t), ("QuotaPagedPoolUsage", ctypes.c_size_t),
                ("QuotaPeakNonPagedPoolUsage", ctypes.c_size_t), ("QuotaNonPagedPoolUsage", ctypes.c_size_t),
                ("PagefileUsage", ctypes.c_size_t), ("PeakPagefileUsage", ctypes.c_size_t)]


def process_mib(pid):
    """Peak and current working set of a process, in MiB."""
    kernel = ctypes.WinDLL("kernel32", use_last_error=True)
    kernel.OpenProcess.restype = wintypes.HANDLE
    handle = kernel.OpenProcess(0x1000 | 0x0400, False, pid)
    counters = Counters()
    counters.cb = ctypes.sizeof(counters)
    ctypes.WinDLL("psapi").GetProcessMemoryInfo(wintypes.HANDLE(handle), ctypes.byref(counters), counters.cb)
    kernel.CloseHandle(wintypes.HANDLE(handle))
    return round(counters.PeakWorkingSetSize / 1048576), round(counters.WorkingSetSize / 1048576)


class Times(ctypes.Structure):
    _fields_ = [("idle", wintypes.FILETIME), ("kernel", wintypes.FILETIME), ("user", wintypes.FILETIME)]


def cpu_ticks():
    times = Times()
    ctypes.windll.kernel32.GetSystemTimes(*(ctypes.byref(f) for f in (times.idle, times.kernel, times.user)))
    value = lambda f: (f.dwHighDateTime << 32) | f.dwLowDateTime
    return value(times.idle), value(times.kernel) + value(times.user)


def cpu_percent(seconds):
    idle, total = cpu_ticks()
    time.sleep(seconds)
    idle2, total2 = cpu_ticks()
    return round(100 * (1 - (idle2 - idle) / max(1, total2 - total)), 1)


def wait_until_quiet(limit=3600, ceiling=12.0, needed=6):
    """Waits for other programs to leave the CPU alone; returns the background load, or None on timeout."""
    deadline = time.time() + limit
    calm = []
    while time.time() < deadline:
        calm = (calm + [cpu_percent(5)])[-needed:]
        if len(calm) == needed and max(calm) < ceiling:
            return round(statistics.mean(calm), 1)
        if len(calm) == needed:
            time.sleep(25)
    return None


def live_heap_mib(server):
    """Heap still in use after a full collection."""
    jcmd = Path(java_executable(VERSIONS[server.version]["java"])).with_name("jcmd.exe")
    if not jcmd.exists():
        return None
    pid = str(server.process.pid)
    subprocess.run([str(jcmd), pid, "GC.run"], capture_output=True, timeout=120)
    out = subprocess.run([str(jcmd), pid, "GC.heap_info"], capture_output=True, text=True, timeout=120).stdout
    used = re.search(r"used (\d+)K", out)
    return round(int(used[1]) / 1024) if used else None


def gametime(server):
    match = re.search(r"is (\d+)", server.text("time query gametime"))
    return int(match[1]) if match else None


def tick_average(server):
    match = re.search(r"Average time per tick: ([\d.]+)", server.text("tick query"))
    return float(match[1]) if match else None


def sample(server, with_tick):
    """One reading: ticks per second over the wall time since the last one, plus the server's own tick time."""
    return gametime(server), time.time(), tick_average(server) if with_tick else None


def rates(readings):
    tps = [(b[0] - a[0]) / (b[1] - a[1]) for a, b in zip(readings, readings[1:]) if None not in (a[0], b[0])]
    ticks = [r[2] for r in readings if r[2] is not None]
    return tps, ticks


def summary(values):
    if not values:
        return None
    ordered = sorted(values)
    return {"mean": round(statistics.mean(values), 1), "median": round(statistics.median(values), 1),
            "p95": round(ordered[min(len(ordered) - 1, int(len(ordered) * 0.95))], 1), "max": round(max(values), 1)}


def measure(version, variant):
    modded = variant == "modded"
    background = wait_until_quiet()
    print(f"{version} {variant}: background cpu {background}%", flush=True)
    server = Server(f"bench-rt-{version}-{variant}", version, port=25590, mod=modded, memory="3G",
                    properties={"view-distance": "10", "simulation-distance": "6"}).setup()
    started = time.time()
    server.start()
    data = {"backgroundCpu": background, "startupSeconds": round(time.time() - started, 1)}
    with_tick = "Unknown or incomplete" not in server.text("tick query")
    bots = []
    try:
        for name in ("Dora", "Eli", "Finn"):
            bots.append(join(server, name))
            server.command(f"op {name}")
            server.command(f"gamemode creative {name}")
        time.sleep(3)
        cpu_ticks_before = cpu_ticks()
        before = sum(b.state()["chunksReceived"] for b in bots)
        readings = [sample(server, with_tick)]
        began = time.time()
        for step in range(STEPS):
            x, z = 40000 + step * 330, 20000 + step * 170
            server.command(f"tp {bots[0].name} {x} 200 {z}")
            server.command(f"tp {bots[1].name} {x + 8} 200 {z + 8}")
            server.command(f"execute in {NETHER} run tp {bots[2].name} {step * 90} 100 {-step * 60}")
            time.sleep(DELAY)
            readings.append(sample(server, with_tick))
        seconds = time.time() - began
        idle_now, total_now = cpu_ticks()
        data["systemCpuDuring"] = round(100 * (1 - (idle_now - cpu_ticks_before[0]) / max(1, total_now - cpu_ticks_before[1])), 1)
        data["chunksPerSecond"] = round((sum(b.state()["chunksReceived"] for b in bots) - before) / seconds, 1)
        tps, ticks = rates(readings)
        data["tps"] = summary(tps)
        data["msptAverage"] = summary(ticks)
        data["lagWarnings"] = sum("Can't keep up" in line for line in server.lines)
        data["alive"] = not any(b.ended.is_set() or b.kicked() for b in bots)
        data["errors"] = sum("Exception" in line or "ERROR" in line for line in server.lines)
        # chunks keep arriving for a while after the last teleport, so idle readings start after a pause
        time.sleep(IDLE_SECONDS)
        idle = [sample(server, with_tick)]
        time.sleep(IDLE_SECONDS)
        idle.append(sample(server, with_tick))
        idle_tps, idle_ticks = rates(idle)
        data["idleTps"] = round(idle_tps[0], 1) if idle_tps else None
        data["idleMspt"] = idle_ticks[-1] if idle_ticks else None
        data["peakMemoryMiB"], data["memoryMiB"] = process_mib(server.process.pid)
        data["liveHeapMiB"] = live_heap_mib(server)
        if modded:
            data["stats"] = server.text("randomblocks stats")
    finally:
        for bot in bots:
            bot.kill()
    stopping = time.time()
    try:
        server.stop(timeout=600)
        data["shutdownSeconds"] = round(time.time() - stopping, 1)
    except Exception as error:
        data["shutdownSeconds"] = None
        data["shutdownError"] = repr(error)[:120]
        server.kill()
    return data


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("versions", nargs="*", default=["1.20.1", "1.21.1"])
    parser.add_argument("--reps", type=int, default=3)
    args = parser.parse_args()
    out = ROOT / "test-results" / "bench-runtime.json"
    report = json.loads(out.read_text()) if out.exists() else {}
    for version in args.versions:
        jar = tested_jar(version)
        entry = report.get(version, {})
        if entry.get("sha256") != jar["sha256"]:
            entry = {**jar, "runs": []}
        report[version] = entry
        for rep in range(args.reps):
            order = ["vanilla", "modded"] if rep % 2 == 0 else ["modded", "vanilla"]
            for variant in order:
                if any(r["variant"] == variant and r["rep"] == rep for r in entry["runs"]):
                    continue
                run = {"variant": variant, "rep": rep, **measure(version, variant)}
                entry["runs"].append(run)
                out.write_text(json.dumps(report, indent=1))
                print(version, json.dumps(run), flush=True)


if __name__ == "__main__":
    main()
