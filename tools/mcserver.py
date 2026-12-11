"""Real Fabric test servers; set ACCEPT_MINECRAFT_EULA=true if you accept the EULA."""
import json
import os
import queue
import re
import shutil
import subprocess
import threading
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SERVERS = ROOT / "test-servers"
CACHE = SERVERS / "cache"

LOADER = os.environ.get("RBW_LOADER", "0.20.1")
INSTALLER = "1.1.2"
VERSIONS = json.loads((ROOT / "versions.json").read_text())
MOD_VERSION = re.search(r"^mod_version=(\S+)", (ROOT / "gradle.properties").read_text(), re.M)[1]
# what the launcher fetches on first start
RUNTIME_DIRS = ("libraries", "versions", ".fabric")


def java_executable(major):
    binary = Path("bin") / ("java.exe" if os.name == "nt" else "java")
    for name in (f"JAVA_HOME_{major}_X64", f"JAVA_HOME_{major}", "JAVA_HOME"):
        home = os.environ.get(name)
        if home and java_major(Path(home)) == major:
            return str(Path(home) / binary)
    for folder in (ROOT / ".jdks", Path.home() / ".jdks"):
        for home in sorted(folder.glob("*")):
            if java_major(home) == major:
                return str(home / binary)
    raise SystemExit(f"no Java {major} found; set JAVA_HOME_{major}")


def java_major(home):
    release = home / "release"
    if not release.exists():
        return None
    match = re.search(r'JAVA_VERSION="(\d+)', release.read_text(errors="replace"))
    return int(match[1]) if match else None


def download(url, name):
    CACHE.mkdir(parents=True, exist_ok=True)
    target = CACHE / name
    if not target.exists():
        print(f"downloading {url}")
        request = urllib.request.Request(url, headers={"User-Agent": "server-test-harness"})
        partial = target.with_suffix(".part")
        with urllib.request.urlopen(request) as response, open(partial, "wb") as out:
            shutil.copyfileobj(response, out)
        partial.rename(target)
    return target


def built_jar(version):
    name = f"random-block-world-mc{version}-{MOD_VERSION}.jar"
    return ROOT / "versions" / "build" / version / "build" / "libs" / name


def mod_jar(version):
    """Tests only ever load the packaged release jar."""
    manifest = ROOT / "dist" / "manifest.json"
    if manifest.exists():
        for name, versions in json.loads(manifest.read_text()).items():
            if version in versions:
                return manifest.parent / name
    raise SystemExit("run `gradlew build` and `python tools/package.py` first")


def launcher_jar(version):
    url = f"https://meta.fabricmc.net/v2/versions/loader/{version}/{LOADER}/{INSTALLER}/server/jar"
    return download(url, f"fabric-server-{version}-{LOADER}.jar")


def fabric_api_jar(version):
    api = VERSIONS[version]["fabricApi"]
    url = f"https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/{api}/fabric-api-{api}.jar"
    return download(url, f"fabric-api-{api}.jar")


def link_tree(source, target):
    def link(src, dst):
        try:
            os.link(src, dst)
        except OSError:
            shutil.copy2(src, dst)
    shutil.copytree(source, target, copy_function=link, dirs_exist_ok=True)


class Server:
    def __init__(self, name, version, port=25599, mod=True, extra_mods=(), properties=None, memory=None,
                 jvm_args=()):
        self.version = version
        self.dir = SERVERS / name
        self.port = port
        self.mod = mod
        self.extra_mods = list(extra_mods)
        self.properties = properties or {}
        self.memory = memory or os.environ.get("RBW_MEMORY", "2G")
        self.jvm_args = list(jvm_args)
        self.process = None
        self.lines = []
        self._queue = queue.Queue()
        self._marker = 0


    def setup(self, clean=True, config=None):
        if os.environ.get("ACCEPT_MINECRAFT_EULA") != "true":
            raise SystemExit("Set ACCEPT_MINECRAFT_EULA=true if you accept https://aka.ms/MinecraftEULA")
        if clean and self.dir.exists():
            shutil.rmtree(self.dir)
        (self.dir / "mods").mkdir(parents=True, exist_ok=True)
        (self.dir / "config").mkdir(exist_ok=True)
        for name in RUNTIME_DIRS:
            cached = CACHE / f"runtime-{self.version}" / name
            if cached.exists():
                link_tree(cached, self.dir / name)
        shutil.copy(launcher_jar(self.version), self.dir / "server.jar")
        self.set_mods(self.mod)
        (self.dir / "eula.txt").write_text("eula=true\n")
        properties = {
            "online-mode": "false",
            "white-list": "false",
            "server-ip": "127.0.0.1",
            "server-port": str(self.port),
            "level-seed": "8675309",
            "view-distance": "8",
            "simulation-distance": "6",
            "spawn-protection": "0",
            "max-tick-time": "-1",
            "gamemode": "survival",
            "enable-command-block": "false",
            "sync-chunk-writes": "true",
            "pause-when-empty-seconds": "-1",
        }
        properties.update(self.properties)
        (self.dir / "server.properties").write_text("".join(f"{k}={v}\n" for k, v in properties.items()))
        if config is not None:
            (self.dir / "config" / "randomblockworld.json").write_text(config, encoding="utf-8")
        return self

    def set_mods(self, with_mod):
        mods = self.dir / "mods"
        for old in mods.glob("*.jar"):
            old.unlink()
        shutil.copy(fabric_api_jar(self.version), mods)
        if with_mod:
            jar = mod_jar(self.version)
            if not jar.exists():
                raise SystemExit(f"build the mod first: {jar} is missing")
            shutil.copy(jar, mods)
        for jar in self.extra_mods:
            shutil.copy(jar, mods)


    def start(self, timeout=420):
        command = [java_executable(VERSIONS[self.version]["java"]), f"-Xms{self.memory}", f"-Xmx{self.memory}", *self.jvm_args,
                   "-jar", "server.jar", "nogui"]
        self.lines = []
        self._queue = queue.Queue()
        self.process = subprocess.Popen(command, cwd=self.dir, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                        stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace")
        threading.Thread(target=self._pump, args=(self.process,), daemon=True).start()
        self.wait_for(r"Done \([\d.,]+s\)!", timeout)
        self._cache_runtime()
        return self

    def _cache_runtime(self):
        cache = CACHE / f"runtime-{self.version}"
        if cache.exists():
            return
        partial = CACHE / f"runtime-{self.version}.part"
        shutil.rmtree(partial, ignore_errors=True)
        for name in RUNTIME_DIRS:
            if (self.dir / name).exists():
                link_tree(self.dir / name, partial / name)
        partial.rename(cache)

    def _pump(self, process):
        for line in process.stdout:
            line = line.rstrip("\n")
            self.lines.append(line)
            self._queue.put(line)
        self._queue.put(None)

    def wait_for(self, pattern, timeout=120):
        regex = re.compile(pattern)
        deadline = time.time() + timeout
        while True:
            try:
                line = self._queue.get(timeout=max(0.1, deadline - time.time()))
            except queue.Empty:
                line = ""
            if line is None:
                raise RuntimeError("server exited:\n" + "\n".join(self.lines[-60:]))
            if regex.search(line):
                return line
            if time.time() > deadline:
                raise TimeoutError(f"no line matched {pattern!r}:\n" + "\n".join(self.lines[-40:]))

    def send(self, command):
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()

    def command(self, command, timeout=120):
        self._marker += 1
        marker = f"__marker{self._marker}__"
        start = len(self.lines)
        self.send(command)
        self.send(f"say {marker}")
        self.wait_for(marker, timeout)
        output = []
        for line in self.lines[start:]:
            if marker in line:
                break
            output.append(re.sub(r"^\[[^\]]*\] \[[^\]]*\]:\s*", "", line))
        return output

    def text(self, command, timeout=120):
        return "\n".join(self.command(command, timeout))

    def stop(self, timeout=240):
        if self.process and self.process.poll() is None:
            try:
                self.send("stop")
            except OSError:
                pass  # already shutting down after a crash
            self.process.wait(timeout)
        # let the reader thread drain
        time.sleep(0.5)

    def kill(self):
        if self.process and self.process.poll() is None:
            self.process.kill()
            self.process.wait(60)
        time.sleep(0.5)

    def log_text(self):
        return "\n".join(self.lines)


    def forceload(self, x1, z1, x2, z2, dimension="minecraft:overworld", timeout=600):
        chunks = [(x, z) for x in range(x1, x2 + 1) for z in range(z1, z2 + 1)]
        for i in range(x1, x2 + 1, 16):
            for j in range(z1, z2 + 1, 16):
                self.command(f"execute in {dimension} run forceload add {i * 16} {j * 16} "
                             f"{min(i + 15, x2) * 16} {min(j + 15, z2) * 16}", timeout)
        deadline = time.time() + timeout
        pending = chunks
        while pending:
            still = []
            for x, z in pending:
                out = self.text(f"execute in {dimension} if loaded {x * 16} 0 {z * 16}")
                if "Test passed" not in out:
                    still.append((x, z))
                    break
            if still:
                index = pending.index(still[0])
                pending = pending[index:]
                if time.time() > deadline:
                    raise TimeoutError("chunks did not load")
                time.sleep(0.5)
            else:
                pending = []
