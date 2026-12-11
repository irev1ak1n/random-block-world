"""Builds the protocol-level test client against a local MCProtocolLib checkout."""
import json
import subprocess
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
CACHE = ROOT / "test-servers" / "cache"
CLASSES = CACHE / "protocol-client-classes"


def names_file(version):
    """Block state and item names for one version, written from the server's own data reports."""
    out = CACHE / f"protocol-names-{version}.tsv"
    if out.exists():
        return out
    reports = CACHE / f"reports-{version}" / "out" / "reports"
    blocks = json.loads((reports / "blocks.json").read_text(encoding="utf-8"))
    registries = json.loads((reports / "registries.json").read_text(encoding="utf-8"))
    rows = []
    for name, block in blocks.items():
        for state in block["states"]:
            props = ",".join(f"{k}={v}" for k, v in sorted(state.get("properties", {}).items()))
            rows.append(f"b\t{state['id']}\t{name}|{props}")
    items = registries["minecraft:item"]["entries"]
    rows += [f"i\t{e['protocol_id']}\t{name}" for name, e in items.items()]
    states = 1 + max(int(r.split("\t")[1]) for r in rows if r[0] == "b")
    meta = {"blockStates": states, "items": 1 + max(e["protocol_id"] for e in items.values()),
            "biomes": 100}  # the report omits biomes; vanilla has between 65 and 128, which all need 7 bits
    out.write_text(json.dumps(meta) + "\n" + "\n".join(rows) + "\n", encoding="utf-8")
    return out


def classpath():
    return (CACHE / "mcpl-classpath.txt").read_text().strip()


def build(java_home):
    CLASSES.mkdir(parents=True, exist_ok=True)
    javac = Path(java_home) / "bin" / "javac.exe"
    done = subprocess.run([str(javac), "-nowarn", "-cp", classpath(), "-d", str(CLASSES), str(HERE / "RbwClient.java")],
                          capture_output=True, text=True)
    if done.returncode:
        raise RuntimeError(done.stderr[-3000:])


if __name__ == "__main__":
    build(sys.argv[1])
