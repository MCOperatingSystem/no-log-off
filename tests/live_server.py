#!/usr/bin/env python3
"""Plays through log-offs on a real dedicated server with the built jar, Carpet and Fabric API.

Usage: PROTOCOL=779 live_server.py SERVER_DIR PACKETS_JSON PORT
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
try:
    server.run("setworldspawn 0 -60 0")

    bob = join("Bob")
    server.run("give Bob diamond 5")
    server.run("tp Bob 1000 101 1000 90 0", "Teleported")
    time.sleep(1)
    server.run("fill 995 100 995 1005 100 1005 stone", "filled")
    server.run("tp Bob 1000 101 1000 90 0", "Teleported")
    server.run("damage Bob 6", "Applied")
    said = leave(bob)
    check("a stand-in isn't healed", float(data("Bob", "Health")[:-1]) < 18)
    check("it replaces a player who quits", "standing in for Bob" in said and server.online() == {"Bob"})
    check("chat says left, not joined", "Bob left the game" in said and "Bob joined" not in said)
    time.sleep(1)
    check("the stand-in has the items", "minecraft:diamond" in data("Bob", "Inventory"))
    check("it stands in the same place", data("Bob", "Pos") == "[1000.5d, 101.0d, 1000.5d]")
    server.run("execute if loaded 1000 101 1000 run say chunk loaded", "chunk loaded")
    check("its chunks stay loaded", True)

    amy = join("Amy")
    check("a stand-in takes no slot (max-players=1)", server.online() == {"Amy", "Bob"})
    carl = Client("Carl")
    time.sleep(2)
    check("real players still do", not carl.joined.is_set() and b"server_full" in (carl.refused or b""))

    server.run("gamemode survival Amy")
    server.run("setblock 1 -60 3 red_bed[part=foot,facing=south]")
    server.run("setblock 1 -60 4 red_bed[part=head,facing=south]")
    server.run("tp Amy 1.5 -60 1.5 0 40", "Teleported")
    server.run("player Amy look at 1.5 -59.5 3.5")
    server.run("time set 13000")
    time.sleep(0.5)
    server.run("player Amy use once")
    time.sleep(1)
    check("someone goes to bed", data("Amy", "SleepTimer") != "0s")
    time.sleep(8)
    check("a stand-in doesn't stop them from skipping the night", data("Amy", "SleepTimer") == "0s")
    leave(amy)

    server.run("give Bob emerald 3", "Gave")
    server.run("tp Bob 1002 101 1002", "Teleported")
    start = server.mark()
    bob = join("Bob")
    check("the player takes over from the stand-in", server.online() == {"Amy", "Bob"} and "Bob joined the game" in server.since(start))
    check("chat doesn't say the stand-in left", "Bob left" not in server.since(start))
    items = data("Bob", "Inventory")
    check("with what the stand-in had, once", items.count("minecraft:emerald") == 1 and items.count("minecraft:diamond") == 1)
    check("where the stand-in was", data("Bob", "Pos") == "[1002.5d, 101.0d, 1002.5d]")

    leave(bob)
    dropped = Client("Bob", stop_at="select_known_packs")
    time.sleep(2)
    server.settle()
    check("a join that fails halfway brings the stand-in back", "Bob" in server.online())
    check("with its items", "minecraft:emerald" in data("Bob", "Inventory"))

    start = server.mark()
    server.run("forceload add 1002 1002", "force loaded")  # to look at the items on the ground afterwards
    server.run("damage Bob 100", "Applied")
    time.sleep(1)
    said = server.since(start)
    check("a stand-in can die", "Bob" not in server.online() and "Bob left" not in said)
    server.run("execute positioned 1002 101 1002 if entity @e[type=item,distance=..8,nbt={Item:{id:\"minecraft:diamond\"}}] run say dropped", "dropped")
    server.run("forceload remove all", "Unmarked")
    bob = join("Bob")
    check("its player comes back to the death screen", data("Bob", "Health") == "0.0f")
    bob.respawn()
    time.sleep(1)
    server.run("execute if entity @a[name=Bob,x=0,y=-60,z=0,distance=..40] run say respawned", "respawned")
    check("and respawns with nothing", data("Bob", "Health") == "20.0f" and data("Bob", "Inventory") == "[]")

    server.run("kick Bob", "Kicked")
    server.settle()
    check("a kicked player gets no stand-in", "Bob" not in server.online())
    for _ in range(5):  # what the game reports about a kick depends on timing
        join("Bob")
        server.run("kick Bob behave", "Kicked")
        server.settle()
        check("nor with a custom reason", "Bob" not in server.online())

    bob = join("Bob")
    server.run("tp Bob 1000 101 1000", "Teleported")
    server.run("give Bob diamond 7", "Gave")
    time.sleep(1)
    server.stop()
    server.start()
    server.settle()
    check("everyone is back after a restart, online or not", server.online() == {"Amy", "Bob"})
    time.sleep(3)
    check("in the same place", data("Bob", "Pos") == "[1000.5d, 101.0d, 1000.5d]")
    check("with their items", "minecraft:diamond" in data("Bob", "Inventory"))
    server.crash()
    server.start()
    server.settle()
    check("and after a crash", server.online() == {"Amy", "Bob"})

    server.run("ban Amy", "Banned")
    server.settle()
    check("banning removes the stand-in", server.online() == {"Bob"})
    server.run("player Bob kill")
    server.settle()
    check("so does /player Bob kill", server.online() == set())
    leave(join("Bob"))
    check("(a new one)", server.online() == {"Bob"})
    server.run("kick Bob behave", "Kicked")
    server.settle()
    check("and /kick", server.online() == set())
    server.run("carpet noLogOff false")
    bob = join("Bob")
    leave(bob)
    check("/carpet noLogOff false turns it off", server.online() == set())
    server.stop()
    server.start()
    server.settle()
    check("nobody comes back after that", server.online() == set())
    started = next(i for i, line in enumerate(server.lines) if "Done (" in line)
    errors = [line for line in server.lines[started:] if "/ERROR]" in line or "Exception" in line]
    check("no errors in the log " + "".join(errors), not errors)
    server.stop()
    print("PASS")
finally:
    if server.process.poll() is None:
        server.crash()
