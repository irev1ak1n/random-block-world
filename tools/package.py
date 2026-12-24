"""Usage: python tools/package.py [versions...]  (after `gradlew build`; writes the release jars to dist/)
With versions named, the other jars already in dist/ are kept."""
import hashlib
import json
import shutil
import sys
import zipfile

from mcserver import MOD_VERSION, ROOT, VERSIONS, built_jar

DIST = ROOT / "dist"


def code_hash(path):
    digest = hashlib.sha256()
    with zipfile.ZipFile(path) as jar:
        for name in sorted(jar.namelist()):
            if name.endswith(".class") or name.endswith(".mixins.json"):
                digest.update(name.encode() + jar.read(name))
    return digest.hexdigest()


def label(versions):
    order = list(VERSIONS)
    first = order.index(versions[0])
    if len(versions) > 1 and order[first:first + len(versions)] == versions:
        return f"{versions[0]}-{versions[-1]}"
    return "+".join(versions)


def main():
    groups = {}
    chosen = sys.argv[1:] or list(VERSIONS)
    for version in chosen:
        groups.setdefault(code_hash(built_jar(version)), []).append(version)
    manifest = {}
    if sys.argv[1:] and (DIST / "manifest.json").exists():
        manifest = json.loads((DIST / "manifest.json").read_text())
    else:
        shutil.rmtree(DIST, ignore_errors=True)
    DIST.mkdir(exist_ok=True)
    for versions in groups.values():
        name = f"random-block-world-{MOD_VERSION}+mc{label(versions)}.jar"
        with zipfile.ZipFile(built_jar(versions[0])) as source, zipfile.ZipFile(DIST / name, "w") as target:
            for item in source.infolist():
                data = source.read(item)
                if item.filename == "fabric.mod.json":
                    metadata = json.loads(data)
                    metadata["depends"]["minecraft"] = versions
                    data = json.dumps(metadata, indent=2).encode()
                target.writestr(item, data)
        manifest[name] = versions
        print(name)
    (DIST / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", newline="\n")
    print(f"{len(manifest)} jars in dist")


if __name__ == "__main__":
    main()
