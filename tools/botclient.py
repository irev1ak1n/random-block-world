import json
import queue
import subprocess
import threading
import time
from pathlib import Path

import protocol_client

BOT = Path(__file__).resolve().parent / "bot" / "client.js"

# releases mineflayer lacks under their own name, mapped to one with the same network protocol
SAME_PROTOCOL = {"1.20.3": "1.20.4", "1.20.5": "1.20.6", "1.21": "1.21.1", "1.21.2": "1.21.3",
                 "1.21.7": "1.21.8", "1.21.10": "1.21.9", "26.1.1": "26.1", "26.1.2": "26.1"}
# mineflayer has no packet definitions for these; MCProtocolLib (tools/protocol-client) speaks them
JAVA_CLIENT = {"26.3"}
UNSUPPORTED = {"26.2", "26.4"}


class Bot:
    def __init__(self, name, server, timeout=90):
        self.name = name
        self.events = []
        self._replies = queue.Queue()
        self._next = 0
        self._spawned = threading.Event()
        self.ended = threading.Event()
        client_version = SAME_PROTOCOL.get(server.version, server.version)
        command = ["node", str(BOT), name, client_version, str(server.port)]
        if server.version in JAVA_CLIENT:
            command = protocol_client.command(server.version, name, server.port)
        self.process = subprocess.Popen(command,
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                        text=True, encoding="utf-8", errors="replace")
        threading.Thread(target=self._pump, daemon=True).start()
        if not self._spawned.wait(timeout):
            self.kill()
            raise RuntimeError(f"bot {name} did not spawn: {self.events[-10:]}")

    def _pump(self):
        for line in self.process.stdout:
            try:
                message = json.loads(line)
            except json.JSONDecodeError:
                self.events.append({"event": "log", "text": line.rstrip()})
                continue
            if "id" in message:
                self._replies.put(message)
            else:
                self.events.append(message)
                if message.get("event") == "spawn":
                    self._spawned.set()
        self.ended.set()

    def call(self, op, timeout=60, **arguments):
        self._next += 1
        request = {"id": self._next, "op": op, **arguments}
        try:
            self.process.stdin.write(json.dumps(request) + "\n")
            self.process.stdin.flush()
        except OSError:
            raise RuntimeError(f"bot {self.name} has exited; last events {self.events[-6:]}")
        deadline = time.time() + timeout
        while True:
            reply = self._replies.get(timeout=max(0.1, deadline - time.time()))
            if reply["id"] == self._next:
                if "error" in reply:
                    raise RuntimeError(f"{op}: {reply['error']}")
                return reply["result"]

    def state(self):
        return self.call("state")

    def block(self, pos):
        return self.call("block", pos=list(pos))

    def messages(self):
        return [e["text"] for e in self.events if e.get("event") == "message"]

    def kicked(self):
        return [e for e in self.events if e.get("event") in ("kicked", "error")]

    def quit(self):
        if not self.ended.is_set():
            try:
                self.call("quit", timeout=10)
            except Exception:
                pass
        self.ended.wait(15)
        self.kill()

    def kill(self):
        if self.process.poll() is None:
            self.process.kill()
