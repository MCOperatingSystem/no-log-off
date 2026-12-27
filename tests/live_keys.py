#!/usr/bin/env python3
"""Checks on a real dedicated server that stand-ins press the keys set with /walk and /key.

How to run it is in minecraft.py.
"""
import re
import time

from minecraft import check, data, join, leave, server


def z():
    return float(re.findall(r"[-\d.]+(?=d)", data("Dan", "Pos"))[2])


def keys():
    start = server.mark()
    server.run("execute as Dan run key list", "When you log off")
    server.settle()
    return server.since(start)


def back_with(*commands):
    """Dan comes back, stands at the start again looking south, and types the commands."""
    dan = join("Dan")
    server.run("tp Dan 100.5 -60 100.5 0 0", "Teleported")
    for command in commands:
        dan.command(command)
    server.settle()
    return dan


try:
    server.run("setworldspawn 0 -60 0")
    server.run("gamemode survival @a")

    dan = back_with("walk forward")
    time.sleep(1)
    check("nothing happens while the player is online", z() == 100.5)
    check("/key lists it", "hold W (walk forward)" in keys())
    leave(dan)
    time.sleep(2)
    check("/walk forward walks after logging off", z() > 104)
    server.stop()
    server.start()
    server.settle()
    before = z()
    time.sleep(2)
    check("also after a restart", z() > before + 4)

    dan = back_with("walk stop", "key hold shift", "key press left 1s")
    listed = keys()
    check("/walk stop only stops walking", "walk" not in listed and "hold Shift" in listed)
    check("/key press repeats", "press left click for 1s, then let go for 1s" in listed)
    server.run("summon iron_golem 100.5 -60 102.5 {NoAI:1b,Tags:[target]}", "Summoned")
    leave(dan)
    time.sleep(5.5)
    server.run('execute as Dan if predicate {condition:"minecraft:entity_properties",entity:"this",predicate:{flags:{is_sneaking:true}}} run say sneaking', "sneaking")
    check("/key hold shift sneaks", True)
    hits = 100 - float(server.run("data get entity @e[tag=target,limit=1] Health", "entity data").split("entity data: ")[1][:-1])
    check(f"/key press left 1s hits every 2 seconds ({hits} damage)", 3 <= hits <= 4)
    server.run("kill @e[tag=target]", "Killed")

    dan = back_with("key clear", "key hold left_click", "key hold space")
    server.run("setblock 100 -59 101 dirt", "Changed")
    server.run("setblock 100 -58 101 dirt", "Changed")
    server.run("setblock 100 -57 101 dirt", "Changed")
    leave(dan)
    jumped = False
    for _ in range(20):
        jumped = jumped or "-60.0d" not in data("Dan", "Pos")
        time.sleep(0.05)
    check("/key hold space jumps", jumped)

    dan = back_with("key release space")
    server.run("setblock 100 -59 101 stone")
    server.run("setblock 100 -59 101 dirt", "Changed")
    leave(dan)
    time.sleep(4)
    server.run("execute if block 100 -59 101 air run say mined", "mined")
    check("/key hold left_click mines", True)

    dan = back_with("key clear", "key hold d")
    leave(dan)
    time.sleep(1.5)
    check("/key hold d walks to the right", float(data("Dan", "Pos")[1:].split("d")[0]) < 98)

    dan = back_with("key clear")
    leave(dan)
    time.sleep(1)
    check("/key clear stops everything", z() == 100.5 and "stand still" in keys())

    started = next(i for i, line in enumerate(server.lines) if "Done (" in line)
    errors = [line for line in server.lines[started:] if "/ERROR]" in line or "Exception" in line]
    check("no errors in the log " + "".join(errors), not errors)
    server.stop()
    print("PASS")
finally:
    if server.process.poll() is None:
        server.crash()
