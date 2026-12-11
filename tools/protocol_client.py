"""Command line for the MCProtocolLib test client, built on first use."""
import importlib.util
import os
from pathlib import Path

HERE = Path(__file__).resolve().parent
JAVA_HOME = Path(os.environ.get("RBW_JDK25", HERE.parent / ".jdks" / "jdk-25.0.5.1+2"))

_spec = importlib.util.spec_from_file_location("protocol_client_build", HERE / "protocol-client" / "build.py")
_build = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(_build)


def command(version, name, port):
    source = HERE / "protocol-client" / "RbwClient.java"
    compiled = _build.CLASSES / "RbwClient.class"
    if not compiled.exists() or compiled.stat().st_mtime < source.stat().st_mtime:
        _build.build(JAVA_HOME)
    classpath = f"{_build.CLASSES};{_build.classpath()}"
    return [str(JAVA_HOME / "bin" / "java.exe"), "-Xmx256m", "-cp", classpath, "RbwClient", name, str(port),
            str(_build.names_file(version))]
