"""A small Minecraft client and a dedicated server to test the mod with, started on import.

Usage: PROTOCOL=779 SCRIPT SERVER_DIR PACKETS_JSON PORT
PROTOCOL is the protocol_version in the server jar's version.json.

SERVER_DIR holds server.jar (Fabric's server launcher) and mods/. PACKETS_JSON is the packet list
of that Minecraft version: java -DbundlerMainClass=net.minecraft.data.Main -jar server.jar --reports
The world in SERVER_DIR is deleted first.
"""
import hashlib
import json
import os
import re
import shutil
import socket
import struct
import subprocess
import sys
import threading
import time
import uuid
import zlib
from pathlib import Path

directory, packets, port = Path(sys.argv[1]), json.loads(Path(sys.argv[2]).read_text()), int(sys.argv[3])
ECHOES_POSITION = 777  # Minecraft 26.3: the client answers a teleport with where it ended up


def varint(n):
    n &= 0xFFFFFFFF
    out = b""
    while n > 127:
        out += bytes([n & 127 | 128])
        n >>= 7
    return out + bytes([n])


def read_varint(data, i):
    n = shift = 0
    while True:
        b = data[i]
        i += 1
        n |= (b & 127) << shift
        if b < 128:
            return n, i
        shift += 7


def string(s):
    return varint(len(s.encode())) + s.encode()


class Client:
    """Just enough of a Minecraft client to join, stay connected and vanish."""

    def __init__(self, name, stop_at=None):
        self.name, self.stop_at = name, stop_at
        self.state, self.compressed, self.compress_later, self.refused = "login", False, False, None
        self.position = [0.0] * 5
        self.joined = threading.Event()
        self.sock = socket.create_connection(("127.0.0.1", port))
        self.send("handshake", "intention", varint(server.protocol) + string("localhost") + struct.pack(">H", port) + varint(2))
        offline = bytearray(hashlib.md5(f"OfflinePlayer:{name}".encode()).digest())
        offline[6], offline[8] = offline[6] & 15 | 48, offline[8] & 63 | 128
        self.send("login", "hello", string(name) + uuid.UUID(bytes=bytes(offline)).bytes)
        threading.Thread(target=self.run, daemon=True).start()

    def send(self, state, name, body=b""):
        data = varint(packets[state]["serverbound"]["minecraft:" + name]["protocol_id"]) + body
        if self.compressed:
            data = varint(0) + data
        self.sock.sendall(varint(len(data)) + data)

    def exactly(self, n):
        data = b""
        while len(data) < n:
            part = self.sock.recv(n - len(data))
            if not part:
                raise ConnectionError
            data += part
        return data

    def run(self):
        try:
            while True:
                head = b""
                while not head or head[-1] > 127:
                    head += self.exactly(1)
                data = self.exactly(read_varint(head, 0)[0])
                if self.compressed:
                    size, i = read_varint(data, 0)
                    data = zlib.decompress(data[i:]) if size else data[i:]
                number, i = read_varint(data, 0)
                names = packets[self.state]["clientbound"]
                self.handle(next(n for n, p in names.items() if p["protocol_id"] == number)[10:], data[i:])
        except OSError:
            pass

    def handle(self, name, body):
        if name == "login_compression":
            self.compressed = True
        elif name == "setup_compression":  # 26.4: starts once the login is acknowledged
            self.compress_later = True
        elif name in ("login_disconnect", "disconnect"):
            self.refused = body
        elif name == "login_finished":
            self.send("login", "login_acknowledged")
            self.compressed = self.compressed or self.compress_later
            self.state = "configuration"
        elif name == self.stop_at:
            self.quit()
        elif name == "select_known_packs":
            self.send("configuration", "select_known_packs", body)
        elif name == "finish_configuration":
            self.send("configuration", "finish_configuration")
            self.state = "play"
        elif name == "keep_alive":
            self.send(self.state, "keep_alive", body)
        elif name == "ping":
            self.send(self.state, "pong", body)
        elif name == "player_position":
            self.accept_teleport(body)
            if not self.joined.is_set():
                self.send("play", "player_loaded")
                self.joined.set()

    def accept_teleport(self, body):
        number, i = read_varint(body, 0)
        x, y, z, _, _, _, yaw, pitch, relative = struct.unpack_from(">6d2fI", body, i)
        target = [x, y, z, yaw, pitch]
        self.position = [v + old if relative >> bit & 1 else v for bit, (v, old) in enumerate(zip(target, self.position))]
        answer = varint(number)
        if server.protocol >= ECHOES_POSITION:
            answer += struct.pack(">3d2f", *self.position)
        self.send("play", "accept_teleportation", answer)

    def command(self, line):
        self.send("play", "chat_command", string(line))

    def respawn(self):
        self.send("play", "client_command", varint(0))

    def quit(self):
        self.sock.close() if self.state != "play" else self.sock.shutdown(socket.SHUT_RDWR)


class Server:
    def start(self):
        self.lines = []
        java = os.environ.get("JAVA", "java")
        self.process = subprocess.Popen([java, "-Xmx1500M", "-jar", "server.jar", "nogui"], cwd=directory, text=True,
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
        threading.Thread(target=self.read, daemon=True).start()
        self.wait(r"Done \(", 0, 240)

    def read(self):
        for line in self.process.stdout:
            self.lines.append(line.rstrip())

    def wait(self, pattern, start, seconds=15):
        end = time.time() + seconds
        while time.time() < end:
            for line in self.lines[start:]:
                if re.search(pattern, line):
                    return line
            if self.process.poll() is not None:
                break
            time.sleep(0.05)
        print("\n".join(self.lines[-40:]))
        raise AssertionError(f"no line matching {pattern!r}")

    def run(self, command, answer=None):
        start = len(self.lines)
        self.process.stdin.write(command + "\n")
        self.process.stdin.flush()
        if answer:
            return self.wait(answer, start)

    def mark(self):
        return len(self.lines)

    def settle(self):
        """Waits until everything sent so far is done: the console answers commands in order."""
        time.sleep(0.5)
        self.run("list", "players online")

    def online(self):
        return set(re.search(r"online: ?(.*)", self.run("list", "players online"))[1].replace(" ", "").split(",")) - {""}

    def since(self, start):
        return "\n".join(self.lines[start:])

    def stop(self):
        self.run("stop")
        self.process.wait(60)

    def crash(self):
        self.process.kill()
        self.process.wait()


def check(what, ok):
    print(("ok    " if ok else "FAIL  ") + what, flush=True)
    if not ok:
        print("\n".join(server.lines[-30:]))
        server.crash()
        sys.exit(1)


def join(name):
    client = Client(name)
    if not client.joined.wait(10) and client.state == "login":
        # the first connection to a new server sometimes gets no answer at all, also without this mod
        client.quit()
        client = Client(name)
    check(f"{name} joins", client.joined.wait(30))
    server.settle()
    return client


def leave(client):
    start = server.mark()
    client.quit()
    server.wait(f"{client.name} lost connection", start)
    server.settle()
    return server.since(start)


def data(name, path):
    return server.run(f"data get entity {name} {path}", "has the following entity data").split("entity data: ")[1]


for old in ("world", "logs"):
    shutil.rmtree(directory / old, ignore_errors=True)
for old in ("ops", "banned-players", "usercache"):
    (directory / f"{old}.json").unlink(missing_ok=True)
(directory / "eula.txt").write_text("eula=true\n")
(directory / "server.properties").write_text(
    f"online-mode=false\nserver-port={port}\nserver-ip=127.0.0.1\nmax-players=1\nlevel-type=minecraft\\:flat\n"
    "spawn-protection=0\nview-distance=4\nsimulation-distance=4\ndifficulty=peaceful\nwhite-list=false\n")
server = Server()
server.protocol = int(os.environ["PROTOCOL"])
server.start()
