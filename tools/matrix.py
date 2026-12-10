"""Usage: python tools/matrix.py [-j N] [version ...]

Runs the integration scenarios for several versions side by side. Safe to rerun: passed scenarios are
skipped while the release jar is unchanged.
"""
import argparse
import subprocess
import sys
import time
from concurrent.futures import ThreadPoolExecutor

from mcserver import ROOT, VERSIONS

LOGS = ROOT / "test-servers" / "logs"


def run(version, timeout):
    started = time.time()
    log = LOGS / f"integration-{version}.log"
    with open(log, "a", encoding="utf-8") as out:
        try:
            code = subprocess.run([sys.executable, "-u", str(ROOT / "tools" / "integration.py"), version, "--resume"],
                                  stdout=out, stderr=subprocess.STDOUT, timeout=timeout).returncode
        except subprocess.TimeoutExpired:
            code = "timeout"
    print(f"{version}: exit {code} after {(time.time() - started) / 60:.0f} min, log {log}", flush=True)
    return code == 0


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("versions", nargs="*", default=list(VERSIONS))
    parser.add_argument("-j", "--jobs", type=int, default=2)
    parser.add_argument("--timeout", type=int, default=5400, help="seconds per version")
    args = parser.parse_args()
    LOGS.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(args.jobs) as pool:
        passed = list(pool.map(lambda v: run(v, args.timeout), args.versions))
    print(f"{sum(passed)}/{len(passed)} versions passed")
    sys.exit(0 if all(passed) else 1)


if __name__ == "__main__":
    main()
