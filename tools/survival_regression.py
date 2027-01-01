"""Production JAR integration checks. Run with Java 21 on PATH after preparing the local
Fabric survival runtime and owner bot. This creates a new loopback-only world per run.
Never connects to a live game. The transient MCP secret stays inside the probe.
"""
import argparse
import json
import os
import re
import shutil
import socket
import subprocess as sp
import sys
import tempfile
import threading
import time
from pathlib import Path


def rescue(run, lua, log, combat=False, boost=False, lava=False):
    run('item replace entity Tester armor.chest with iron_chestplate',.2)
    run('give Tester elytra',.2)
    run('give Tester firework_rocket 12',.2)
    run('fill 3 -61 -9 20 -60 9 lava' if lava else 'fill 3 -64 -9 20 -60 9 air',.2)
    if combat:
        run('give Tester diamond_sword',.2)
        run('summon husk -14 -60 0 {NoAI:1b,PersistenceRequired:1b}',.2)
        lua('local e=numen.scan.entities("hostile")[1] strata.plan.start() return strata.vex.attack(e.id)',.1)
        for _ in range(100):
            if 'to=SlotProxy' in ''.join(log):
                break
            time.sleep(.05)
        assert 'to=SlotProxy' in ''.join(log)
        # A survivable drop over the platform must not seize the controls.
        run('tp Tester -1 -53 0',1.1)
        assert 'to=MLGChain' not in ''.join(log)
    run('tp Tester 10 -58 0' if boost else 'tp Tester 8 -52 0',.3)
    for _ in range(84):
        if 'from=MLGChain' in ''.join(log) or 'companion_death name=Tester' in ''.join(log):
            break
        time.sleep(.25)
    if combat:
        for _ in range(60):
            if 'task=strata.vex.attack status=done' in ''.join(log):
                break
            time.sleep(.25)
    run('data get entity Tester Pos')
    run('data get entity Tester Health')
    run('execute as Tester at @s if items entity @s armor.chest iron_chestplate if entity @s[nbt={OnGround:1b}] run say landed_safe')
    output=''.join(log)
    assert 'open=true' in output and 'companion_death name=Tester' not in output
    assert '[Tester] landed_safe' in output
    if boost:
        assert 'body=Tester boosted' in output
    if lava:
        assert 'risk=LAVA' in output
    if combat:
        assert 'combat=true' in output and 'from=MLGChain to=SlotProxy' in output
        assert 'state=paused' in output and 'state=resumed' in output
        assert 'task=strata.vex.attack status=done' in output


def dry_fall(run, lua, log, pearl=False):
    run('give Tester ' + ('ender_pearl' if pearl else 'elytra'), .3)
    run('tp Tester 0 0 0', .3)
    for _ in range(96):
        if 'from=MLGChain' in ''.join(log) or 'companion_death name=Tester' in ''.join(log):
            break
        time.sleep(.25)
    run('data get entity Tester Pos')
    run('data get entity Tester Health')
    run('execute as Tester if entity @s[nbt={OnGround:1b}] run say dry_landing')
    output=''.join(log)
    assert ('pearl=FLOOR' if pearl else 'open=true') in output
    assert '[Tester] dry_landing' in output and 'companion_death name=Tester' not in output


def flight(run, lua, log):
    run('forceload add -48 -48 207 47', 1)
    run('item replace entity Tester armor.chest with iron_chestplate')
    # 432 max durability, one unusable point, leaves 30 usable. Exactly the round trip gate.
    run('give Tester elytra[minecraft:damage=401]')
    run('give Tester firework_rocket 18', 3)
    lua('return {type(numen.move.walk),type(numen.move.glide),type(strata.move.travel)}')
    lua('return numen.api.help("strata.move.travel")')
    lua('return strata.move.travel({x=152,y=-60,z=0}, 3)', .5)
    for _ in range(155):
        if any('task=strata.move.travel status=' in line for line in log):
            break
        time.sleep(.25)
    run('execute as Tester at @s if items entity @s armor.chest iron_chestplate if entity @s[x=152,y=-60,z=0,distance=..4] run say flight_arrived')
    run('data get entity Tester Inventory')
    output = ''.join(log)
    assert 'returned: {"nil", "nil", "function"}' in output
    assert 'function strata.move.travel(where, distance, opts)' in output
    assert '[strata-travel]' in output and 'task=strata.move.travel status=done' in output
    assert 'flight_arrived' in ''.join(line for line in log if '[Server]' in line or '[Tester]' in line)
    assert 'elytra_damage_before' in output or 'elytraDamageBefore' in output


def travel(run, lua, log):
    """Require actual boat motion, arrival on foot and an observed dimension transition."""
    run('tp Tester 0.5 -60 0.5', 0.3)
    run('fill 2 -62 -12 21 -61 12 water', 0.5)
    run('give Tester oak_boat', 0.4)
    lua('return strata.move.travel({x=26,y=-60,z=0},1)', 2)
    run('data get entity @e[type=oak_boat,limit=1] Pos', 0.2)
    run('data get entity Tester Pos', 0.2)
    run('data get entity Tester Inventory', 7)
    run('data get entity @e[type=oak_boat,limit=1] Pos', 0.2)
    run('data get entity Tester Pos', 3)
    run('data get entity Tester Pos', 0.3)
    output = ''.join(log)
    positions = [s.partition('entity data: [')[2].split('d,')[0] for s in log if 'Oak Boat has the following entity data: [' in s]
    assert positions and max(map(float, positions)) >= 18, 'boat did not reach the far bank'
    assert 'queued strata_route_advice' in output
    assert 'task=strata.move.travel status=done' in output and 'dug = 0' in output and 'placed = 0' in output
    run('fill 2 -62 -12 21 -61 12 dirt', 0.5)
    run('tp Tester 0.5 -60 0.5', 0.3)
    run('effect give Tester resistance 60 5 true', 0.2)
    run('fill 3 -61 -1 3 -57 2 obsidian', 0.2)
    run('fill 3 -60 0 3 -58 1 air', 0.2)
    run('setblock 3 -60 0 fire', 0.4)
    lua('return numen.move.cross({x=3,y=-60,z=0},"minecraft:the_nether")',14)
    run('data get entity Tester Dimension', 1)
    lua('return numen.status.self().dimension',1)
    assert 'returned: {dimension = "minecraft:the_nether"' in ''.join(log)


def safety(run, lua, log):
    """Check survival clearance and exclusive combat control under pressure."""
    run('fill 3 -60 -2 3 -56 2 obsidian', 0.3)
    run('give Tester iron_pickaxe', 0.2)
    lua('return strata.move.travel({x=5,y=-60,z=0},1,{y_range={min=-60,max=-60}})', 6)
    run('execute if block 3 -60 0 obsidian run say obstacle_preserved')
    output = ''.join(log)
    assert '[Server] obstacle_preserved' in output and 'task=strata.move.travel status=done' in output
    assert 'dug = 0' in output and 'placed = 0' in output
    run('fill 3 -60 -2 3 -56 2 air', 0.3)
    run('tp Tester 0 -60 0', 0.2)
    run('give Tester diamond_sword', 0.3)
    run('give Tester shield', 0.3)
    run('give Tester bread 12', 0.3)
    run('fill -2 -60 -2 2 -57 2 obsidian hollow', 0.3)
    run('effect give Tester resistance 30 4 true', 0.3)
    run('effect give Tester instant_damage 1 1 true', 0.2)
    run('effect give Tester slowness 15 9 true', 0.2)
    for pos in ("1 -60 0", "-1 -60 0", "0 -60 1"):
        run('summon husk ' + pos + ' {Invulnerable:1b}', 0.2)
    run('damage Tester 10 minecraft:generic_kill', 0.3)
    lua('local e=numen.scan.entities("hostile")[1] strata.plan.start() return strata.vex.attack(e.id)', 8)
    lua('return numen.task.status()')
    run('data get entity Tester Health')
    output = ''.join(log)
    attack = output.split('fn=strata.vex.attack detached=true')[-1]
    assert 'fn=strata.vex.attack detached=true' in output
    assert 'to=SlotProxy' in attack and 'blocked_under_threat' not in attack
    assert 'to=FleeChain' not in attack and 'to=ProjectileDefenseChain' not in attack
    run('kill @e[type=husk]', 1.5)
    assert 'task=strata.vex.attack status=done' in ''.join(log)


def supplies(run, lua, log):
    """Protect hidden loot and crafting materials, bound transfers and verify furnace pickup."""
    run('setblock 0 -60 2 chest{LootTable:"minecraft:chests/shipwreck_map",LootTableSeed:201L}', 1.5)
    lua('return numen.scan.container({x=0,y=-60,z=2})')
    run('data get block 0 -60 2')
    run('setblock -2 -60 0 trapped_chest{LootTable:"minecraft:chests/ruined_portal",LootTableSeed:345L}', 1.6)
    lua('return numen.scan.container({x=-2,y=-60,z=0})')
    run('data get block -2 -60 0')
    output = ''.join(log)
    assert 'Contents unknown until opened' in output and 'Unopened storage unavailable' in output
    assert output.count('queued strata_loot_nearby') == 1
    assert output.count('following block data: {LootTable:') == 2
    run('give Tester oak_planks 6')
    run('give Tester birch_planks 2')
    lua('return numen.inv.make("chest",1)', 1.5)
    lua('return numen.inv.count("oak_planks")+numen.inv.count("birch_planks")')
    assert 'Recipe materials are reserved' in ''.join(log) and 'returned: 8' in ''.join(log)
    run('give Tester birch_planks 4')
    lua('return numen.inv.make("chest",1)', 3)
    assert 'returned: 1' in ''.join(log)
    run('give Tester oak_planks 24')
    run('give Tester birch_planks 24')
    lua('return numen.inv.make("stick",96)', 3)
    assert 'returned: 96' in ''.join(log)
    run('setblock -1 -60 2 furnace')
    run('give Tester raw_gold 3', 0.2)
    lua('return numen.inv.smelt({x=-1,y=-60,z=2},"raw_gold",1,{mode="load"})', 2)
    run('data get block -1 -60 2')
    assert 'Insufficient usable fuel' in ''.join(log) and 'Items: []' in ''.join(log)
    run('give Tester coal 1')
    lua('return numen.inv.smelt({x=-1,y=-60,z=2},"raw_gold",1)', 14)
    before = len(log)
    lua('return numen.inv.count("gold_ingot")')
    assert 'returned: 1' in ''.join(log[before:])


def pursuit(run, lua, log, mode='native'):
    """Both native tunnelling and fallback must account for the exact two edits."""
    run('vexbot settings minetotarget ' + ('off' if mode == 'fallback' else 'on'), 0.3)
    if mode == 'denied':
        run('numen strata admin Tester off')
        run('give Tester diamond_pickaxe')
    run('time set midnight', 0.2)
    run('fill -1 -61 -1 10 -58 1 bedrock hollow', 0.3)
    run('tp Tester 0.5 -60 0.5', 0.2)
    run('give Tester diamond_sword', 0.2)
    run('give Tester diamond_shovel', 0.2)
    run('summon husk 8.5 -60 0.5 {NoAI:1b,PersistenceRequired:1b}', 0.3)
    # Acquire the target before blocking line of sight.
    lua('local e=numen.scan.entities("hostile")[1] numen.time.wait(1) return strata.vex.attack(e.id)', 0.25)
    run('fill 3 -60 0 3 -59 0 ' + ('spawner' if mode == 'denied' else 'dirt'), 0.3)
    if mode == 'denied':
        for _ in range(120):
            if 'task_finished' in ''.join(log) and 'attack_stalled' in ''.join(log):
                break
            time.sleep(0.25)
        run('execute if block 3 -60 0 spawner if block 3 -59 0 spawner run say intact')
        output = ''.join(log)
        assert '[Server] intact' in output and 'attack_stalled' in output and 'approach dug 0, placed 0' in output
        return
    for _ in range(120):
        if 'returned: {mined = 2,' in ''.join(log):
            break
        time.sleep(0.25)
    run('execute if block 3 -60 0 air if block 3 -59 0 air run say corridor_open')
    output = ''.join(log)
    assert '[Server] corridor_open' in output
    assert ('approachTicks=' in output) == (mode == 'fallback')
    assert 'task=strata.vex.attack status=done' in output
    assert 'approach dug 2, placed 0' in output and 'returned: {mined = 2,' in output


def numen_archery(run, lua, log):
    """Exercise Numen's own AttackCompanionTask and Ballistics entry with Vex disabled."""
    run('time set midnight')
    run('give Tester bow')
    run('give Tester arrow 32')
    run('effect give Tester resistance 30 4 true')
    # Hold both actors within the 5-block automatic defense radius throughout the draw.
    run('effect give Tester slowness 30 9 true', .1)
    run('summon husk 4.5 -60 0.5 {PersistenceRequired:1b}', .1)
    run('attribute @e[type=husk,limit=1] minecraft:knockback_resistance base set 1', .1)
    run('effect give @e[type=husk] slowness 30 9 true', .1)
    run('damage @e[type=husk,limit=1] 1 minecraft:player_attack by Tester')
    time.sleep(5)
    run('clear Tester arrow 0')
    output = ''.join(log)
    assert 'to=MobDefenseChain' in output and '[numen-attack] RANGED' in output
    assert any(f'Found {n} matching' in output for n in range(1,32))
    assert '[strata-shot]' not in output


def arena(run, owner, log, sky=False):
    """Four simultaneous explicit orders against other test companions only."""
    names = ('Tester','North','East','South')
    radius = 52 if sky else 36
    spawns = ((-radius,0),(0,-radius),(radius,0),(0,radius))
    run('forceload add -64 -64 64 64',.2)
    if sky:
        for x,z in spawns:
            run(f'fill {x-5} -44 {z-5} {x+5} -44 {z+5} polished_deepslate',.1)
    else:
        run('fill -43 -44 -43 43 -44 43 polished_deepslate',.25)
    for name,(x,z) in zip(names,spawns):
        if name != 'Tester':
            run(f'/numen player summon {name}',1,owner)
            run(f'numen strata admin {name} on',.2)
        run(f'/numen strata pvp {name} any_player',.3,owner)
        run(f'tp {name} {x+.5} -43 {z+.5}',.15)
        for item in ('diamond_sword','bow','arrow 48','diamond_pickaxe','cobblestone 192'):
            run(f'give {name} {item}',.05)
    start = len(log)
    for name,enemy in zip(names,names[1:]+names[:1]):
        run(f'numen drive {name} for _,e in ipairs(numen.scan.entities("player",{{radius=96}})) do '
            f'if e.name=="{enemy}" then numen.time.wait(3) return strata.vex.attack(e.id) end end error("missing {enemy}")',.2)
    for x,z in spawns:
        run(f'fill {x-4} -43 {z-4} {x+4} -39 {z+4} sandstone hollow',.07)
        run(f'fill {x-3} -43 {z-3} {x+3} -39 {z+3} air',.07)
    time.sleep(75 if sky else 32)
    data=''.join(log[start:])
    for name in names:
        run(f'data get entity {name} Pos',.2)
    assert data.count('fn=strata.vex.attack') >= 4
    shooters=set(re.findall(r'\[strata-arrow\] body=(\S+)',data))
    contacts=dict(re.findall(r'\[strata-arrow\] id=(\S+) tick=\d+ first=(\S+)',data))
    launches=re.findall(r'\[strata-arrow\] body=\S+ task=\S+ target=(\S+) entity=\d+ id=(\S+)',data)
    hits=sum(contacts.get(arrow)==target for target,arrow in launches)
    print(f'arena shooters={len(shooters)} launches={len(launches)} intended={hits}')
    assert len(shooters) >= 2 and hits > 0
    assert 'attack_stalled:' not in data


def adaptive_bow(run, lua, log):
    """Verify the order can clear a lip, shorten the draw, withhold and resume."""
    run("tp Tester 0.5 -60 0.5 -90 0",.2)
    run("attribute Tester minecraft:movement_speed base set 0",.1)
    run("attribute Tester minecraft:jump_strength base set 0",.1)
    run("give Tester bow",.1)
    run("give Tester arrow 48",.1)
    run("summon husk 18.5 -60 0.5 {NoAI:1b,PersistenceRequired:1b}",.3)
    run("attribute @e[type=husk,limit=1] minecraft:knockback_resistance base set 1",.2)
    run("effect give @e[type=husk] resistance 120 4 true",.15)
    lua('local e=numen.scan.entities("hostile",{radius=32})[1] return strata.vex.attack(e.id)',.2)
    def phase(command, seconds):
        start=len(log)
        run(command, .15)
        time.sleep(seconds)
        return ''.join(log[start:])
    def check_hits(data):
        contacts=re.findall(r' first=(\S+)',data)
        hits=sum(bool(re.fullmatch(r'[0-9a-f-]{36}',result)) for result in contacts)
        print(f'bow contacts {hits}/{len(contacts)} targets')
        assert hits >= 2 and hits * 3 >= len(contacts) * 2, contacts

    opening=phase('fill 12 -59 -2 12 -59 2 oak_slab[type=top]', 4)
    check_hits(opening)
    run('fill 12 -59 -2 12 -59 2 air', .1)
    low=phase('fill 9 -60 -2 9 -59 2 bedrock', 6)
    assert 'adjust=16' in low
    check_hits(low)
    high=phase('fill 9 -58 -2 9 -57 2 bedrock', 4)
    assert '[strata-arrow] body=' not in high
    clear=phase('fill 9 -60 -2 9 -57 2 air', 4)
    assert '[strata-arrow] body=' in clear and ' first=' in clear


def islands(run, lua, log, confined=False):
    """Measure actual movement beyond the walls, including a three-block target shift."""
    def cmd(s):
        run(s, .09)

    cmd('forceload add -64 -16 16 64')
    cmd('tp CheckOwner -25 -43 27')
    cmd('time set midnight')
    cmd('fill -57 -44 -5 -47 -44 5 polished_deepslate')
    cmd('fill -5 -44 47 5 -44 57 polished_deepslate')
    cmd('tp Tester -51.5 -43 0.5 -45 0')
    cmd('give Tester diamond_sword')
    cmd('give Tester bow')
    cmd('give Tester arrow 64')
    cmd('give Tester diamond_pickaxe')
    cmd('give Tester cobblestone 192')
    run('summon husk 0.5 -43 52.5 {NoAI:1b,PersistenceRequired:1b}',.3)
    start=len(log)
    lua('local e=numen.scan.entities("hostile",{radius=128})[1] assert(e,"No such target") print("Test target",e.distance) numen.time.wait(2) return strata.vex.attack(e.id)',.2)
    for fill in (
        '-47 -43 -5 -47 -39 5 cut_sandstone',
        '-47 -43 -2 -47 -40 2 oak_planks',
        '-47 -41 0 -47 -41 0 air',
        '-56 -43 -5 -48 -40 -5 mossy_stone_bricks',
        '-56 -43 5 -48 -40 5 mossy_stone_bricks',
        '-52 -41 -5 -51 -40 -5 air',
        '-52 -41 5 -51 -40 5 air',
        '-5 -43 47 5 -39 47 cut_sandstone',
        '-5 -43 48 -5 -40 56 mossy_stone_bricks',
        '5 -43 48 5 -40 56 mossy_stone_bricks',
    ):
        cmd('fill '+fill)
    if confined:
        cmd('fill -53 -43 -1 -51 -40 1 oak_planks hollow')
        cmd('fill -52 -43 0 -52 -40 0 air')
    shifted=False
    for _ in range(85):
        run('data get entity Tester Pos', .5)
        output=''.join(log[start:])
        assert 'attack_stalled:' not in output
        if not confined and not shifted and 'approachTicks=' in output:
            cmd('tp @e[type=husk,limit=1] 3.5 -43 52.5')
            shifted=True
        positions=re.findall(r'Tester has the following entity data: \[([-0-9.]+)d, .*?, ([-0-9.]+)d',output)
        if positions and float(positions[-1][0]) > -43 and float(positions[-1][1]) > 7:
            assert confined or shifted
            return
    raise AssertionError('failed to leave the island')


def archery(run, lua, log):
    """A visible ordinary target must use native draw and release, never a delegated shot."""
    run('give Tester bow')
    run('give Tester arrow 32')
    run('summon husk 24.5 -60 0.5 {NoAI:1b,PersistenceRequired:1b}')
    lua('local e=numen.scan.entities("hostile",{radius=32})[1] return strata.vex.attack(e.id)', .2)
    for _ in range(40):
        if ' first=' in ''.join(log):
            break
        time.sleep(.25)
    output = ''.join(log)
    assert '[strata-arrow] body=' in output and ' first=' in output
    assert '[strata-shot]' not in output and '[strata-attack]' not in output


def ceasefire(run, lua, log, owner):
    run('give Tester bow')
    run('give Tester arrow 16')
    run('summon end_crystal 24.5 -60 0.5 {ShowBottom:0b}')
    for delay in (.15, .50, .85):
        start = len(log)
        lua('for _,e in ipairs(numen.scan.entities("all",{radius=32})) do if e.type=="minecraft:end_crystal" then return strata.vex.attack(e.id) end end', .01)
        for _ in range(250):
            if any('to=' in line and line.rstrip().endswith('minecraft:bow') for line in log[start:]):
                break
            time.sleep(.01)
        else:
            raise AssertionError('no active draw')
        time.sleep(delay)
        run('/numen strata stop', 1.6, owner)
        output = ''.join(log[start:])
        assert 'command stop issued' in output and '[strata-arrow]' not in output
    run('execute if entity @e[type=end_crystal] unless entity @e[type=arrow] run say ceasefire_ok')
    assert '[Server] ceasefire_ok' in ''.join(log)


def arcs(run, lua, log):
    """Only introduce the wall once the target has been seen. Check the actual first collision."""
    run('give Tester bow')
    run('give Tester arrow 32')
    for sign, height in ((1, 4), (-1, 16)):
        start = len(log)
        run(f'summon end_crystal {sign * 48 + .5} -60 0.5 {{ShowBottom:0b}}')
        lua('for _,e in ipairs(numen.scan.entities("all",{radius=60})) do if e.type=="minecraft:end_crystal" then numen.time.wait(1) return strata.vex.attack(e.id) end end', .25)
        x = sign * 24
        run(f'fill {x} -60 -4 {x} {height - 61} 4 bedrock')
        for _ in range(80):
            if 'task=strata.vex.attack status=done' in ''.join(log[start:]):
                break
            time.sleep(.25)
        output = ''.join(log[start:])
        assert 'task=strata.vex.attack status=done' in output and '[strata-shot]' in output
        launch = next(line for line in log[start:] if '[strata-arrow] body=' in line)
        target = launch.split(' target=')[1].split()[0]
        assert ' first=' + target in output
        vertical = float(launch.split('velocity=(')[1].split(',')[1])
        if height == 4:
            assert ' draw=20 ' not in output and vertical < 1
        else:
            assert vertical > 1
        run('tp Tester 0.5 -60 0.5')


def snipe(run, lua, log):
    run('give Tester bow')
    run('give Tester arrow 16')
    run('summon end_crystal 24.5 -60 0.5 {ShowBottom:0b}')
    lua('for _,e in ipairs(numen.scan.entities("all",{radius=32})) do if e.type=="minecraft:end_crystal" then return strata.vex.attack(e.id) end end', 7)
    run('execute unless entity @e[type=end_crystal] run say crystal_gone')
    output = ''.join(log)
    assert '[strata-shot]' in output and '[Server] crystal_gone' in output and 'status=done' in output


def totem(run, lua, log):
    run('vexbot settings totemdelay 2', .3)
    run('item replace entity Tester weapon.mainhand with diamond_sword', .2)
    run('item replace entity Tester weapon.offhand with totem_of_undying', .3)
    run('item replace entity Tester inventory.3 with totem_of_undying', .5)
    run('damage Tester 50 minecraft:generic', .4)
    run('execute unless items entity Tester weapon.offhand totem_of_undying run say waiting_for_totem', .2)
    run('data get entity Tester Health', 2.4)
    run('execute if items entity Tester weapon.offhand totem_of_undying run say totem_replaced')
    output = ''.join(log)
    assert '[Server] waiting_for_totem' in output and '[Server] totem_replaced' in output
    assert 'companion_death name=Tester' not in output


def melee_gear(run, lua, log, spear):
    run('time set midnight', .1)
    run('effect give Tester resistance 60 3 true', .1)
    if spear:
        run('give Tester diamond_spear', .2)
    run('give Tester mace', .2)
    run('summon husk 9 -60 0 {NoAI:1b,PersistenceRequired:1b}', .2)
    lua('local e=numen.scan.entities("hostile",{radius=32})[1] return strata.vex.attack(e.id)', .2)
    for _ in range(80):
        if 'task=strata.vex.attack status=done' in ''.join(log):
            break
        time.sleep(.25)
    run('data get entity Tester Inventory', .2)
    item = 'diamond_spear' if spear else 'mace'
    assert any('entity data:' in line and 'minecraft:damage' in line and item in line for line in log)
    assert any('[strata-hands]' in line and 'to=' in line and item in line.split('to=')[-1] for line in log)
    assert 'task=strata.vex.attack status=done' in ''.join(log)


def spear_guard(run, lua, log):
    run('gamemode survival CheckOwner', .2)
    run('tp CheckOwner 3 -60 0', .2)
    run('give Tester diamond_spear', .2)
    run('summon husk 9 -60 0 {NoAI:1b,PersistenceRequired:1b}', .2)
    lua('local e=numen.scan.entities("hostile",{radius=32})[1] return strata.vex.attack(e.id)', 3)
    run('execute if entity @a[name=CheckOwner,nbt={Health:20.0f}] run say owner_safe', .2)
    run('tp CheckOwner -6 -60 0', .2)
    for _ in range(80):
        if 'task=strata.vex.attack status=done' in ''.join(log):
            break
        time.sleep(.25)
    run('data get entity Tester Inventory', .3)
    assert '[Server] owner_safe' in ''.join(log)
    assert 'task=strata.vex.attack status=done' in ''.join(log)
    assert any('entity data:' in line and 'diamond_spear' in line and 'minecraft:damage' in line for line in log)


def spear_combo(run, lua, log):
    run('give Tester diamond_spear[enchantments={lunge:3}]', .2)
    run('give Tester mace[enchantments={wind_burst:3,density:5}]', .2)
    run('give Tester wind_charge 16', .2)
    run('summon husk 16 -60 0 {NoAI:1b,PersistenceRequired:1b}', .2)
    lua('local e=numen.scan.entities("hostile",{radius=32})[1] return strata.vex.attack(e.id)', .2)
    for _ in range(80):
        if 'task=strata.vex.attack status=done' in ''.join(log):
            break
        run('execute as Tester at @s if entity @s[y=-56,dy=64] run say airborne_combo', .25)
    run('data get entity Tester Inventory', .3)
    assert 'task=strata.vex.attack status=done' in ''.join(log)
    assert any('entity data:' in line and line.count('"minecraft:damage"') == 2 for line in log)
    assert '[Tester] airborne_combo' in ''.join(log)
    assert any('[strata-hands]' in line and 'job=t' in line and 'minecraft:mace' in line.split('to=')[-1] for line in log)


def wind_heal(run, lua, log, wind):
    run('vexbot settings healing windcharge', .2)
    run('give Tester diamond_sword', .1)
    if wind:
        run('give Tester wind_charge 8', .1)
    run('give Tester golden_apple 4', .1)
    run('summon husk 8 -60 0 {NoAI:1b,PersistenceRequired:1b,Invulnerable:1b}', .2)
    lua('local e=numen.scan.entities("hostile",{radius=32})[1] return strata.vex.attack(e.id)', .3)
    run('damage Tester 14 minecraft:generic', .1)
    for _ in range(28):
        run('execute as Tester at @s if entity @s[y=-56,dy=24] run say airborne_heal', .25)
    run('data get entity Tester Inventory', .1)
    run('data get entity Tester Health', .1)
    run('execute if entity @a[name=Tester,nbt={active_effects:[{id:"minecraft:absorption"}]}] run say ate_apple', .3)
    if wind:
        run('scoreboard objectives add charges dummy', .1)
        run('execute store result score Tester charges run clear Tester wind_charge 0', .1)
        run('execute if score Tester charges matches 0..7 run say used_charge', .3)
        assert '[Server] used_charge' in ''.join(log)
    assert ('[Tester] airborne_heal' in ''.join(log)) == wind
    assert '[Server] ate_apple' in ''.join(log)


def retreat_heal(run, lua, log):
    run('vexbot settings healing windcharge', .2)
    run('tp CheckOwner -25 -60 0', .2)
    run('give Tester wind_charge 8', .1)
    run('give Tester golden_apple 4', .1)
    run('summon husk 8 -60 0 {PersistenceRequired:1b}', .2)
    run('damage Tester 16 minecraft:generic', .1)
    for _ in range(24):
        run('execute as Tester at @s if entity @s[y=-56,dy=64] run say airborne_retreat', .25)
    run('data get entity Tester Inventory', .2)
    run('execute if entity @a[name=Tester,nbt={active_effects:[{id:"minecraft:absorption"}]}] run say ate_apple', .3)
    run('execute positioned 0 -60 0 if entity @a[name=Tester,distance=5..] run say moved_away', .3)
    output = ''.join(log)
    assert '[strata-retreat]' in output and '[Server] moved_away' in output
    assert '[Tester] airborne_retreat' not in output and '[Server] ate_apple' in output
    assert any('entity data:' in line and 'count: 8' in line and 'wind_charge' in line for line in log)


def reserve(run, lua, log):
    run('give Tester diamond_sword', .1)
    for item in ('diamond_spear', 'mace'):
        run(f'give Tester {item}[max_damage=100,damage=99,enchantments={{mending:1}}]', .2)
    run('summon husk 9 -60 0 {NoAI:1b,PersistenceRequired:1b}', .2)
    lua('local e=numen.scan.entities("hostile",{radius=32})[1] return strata.vex.attack(e.id)', 7)
    run('data get entity Tester Inventory', .3)
    output = ''.join(log)
    assert 'task=strata.vex.attack status=done' in output
    for item in ('diamond_spear', 'mace'):
        assert any('entity data:' in line and 'minecraft:'+item in line for line in log)
        assert not any('[strata-hands]' in line and 'minecraft:'+item in line for line in log)


CASES = {"retreat_heal":retreat_heal, "spear_guard":spear_guard, "spear_combo":spear_combo, "reserve":reserve, "totem":totem, "spear":lambda *a:melee_gear(*a,True), "mace":lambda *a:melee_gear(*a,False),
         "wind_heal":lambda *a:wind_heal(*a,True), "ground_heal":lambda *a:wind_heal(*a,False),
         "sky":arena, "arena":arena, "adaptive_bow":adaptive_bow, "islands":islands,
         "confined":lambda *args:islands(*args,confined=True),
         "boost":lambda *a:rescue(*a,boost=True), "lava_fall":lambda *a:rescue(*a,lava=True),
         "dry_fall": dry_fall, "pearl_fall": lambda *a:dry_fall(*a,pearl=True), "rescue": rescue, "battle_fall":lambda *a:rescue(*a,combat=True), "flight": flight, "numen_archery": numen_archery, "archery": archery, "ceasefire": ceasefire, "fallback": lambda *a: pursuit(*a, 'fallback'), "denied": lambda *a: pursuit(*a, 'denied'),
         "snipe": snipe, "arcs": arcs, "travel": travel, "supplies": supplies, "safety": safety, "pursuit": pursuit}


def main(case, keep=False):
    root = Path(__file__).resolve().parents[1]
    work = root / 'build' / 'survival-regression'
    work.mkdir(parents=True, exist_ok=True)
    base = root / '.server'
    d = Path(tempfile.mkdtemp(prefix='vex-integration-', dir=work)).resolve()
    assert d.parent == work and (not (d / 'world').exists())
    print(d, flush=True)
    (d / 'mods').mkdir()
    for path in [base / 'server.jar', base / 'eula.txt']:
        shutil.copy(path, d)
    mods = [p for p in (base / 'mods').glob('*.jar') if not p.name.startswith(('strata-', 'vexbot-'))]
    props = dict(line.split('=', 1) for line in (root / 'gradle.properties').read_text().splitlines()
                 if '=' in line and not line.startswith('#'))
    for jar in [*mods, root / f"build/libs/strata-{props['mod_version']}.jar",
                root / f".artifacts/vexbot/vexbot-{props['vexbot_version']}.jar"]:
        shutil.copy(jar, d / 'mods')
    cache = Path.home() / '.gradle/caches/modules-2/files-2.1/net.fabricmc'
    asm_cache = Path.home() / '.gradle/caches/modules-2/files-2.1/org.ow2.asm'
    asm_jars = [
        next((asm_cache / mod / '9.9').rglob(f'{mod}-9.9.jar'))
        for mod in ('asm', 'asm-analysis', 'asm-commons', 'asm-tree', 'asm-util')
    ]
    cp = [
        root / '.server/fabric-loader-0.19.3.jar',
        *asm_jars,
        next((cache / 'sponge-mixin').rglob('sponge-mixin-0.17.3*.jar')),
        next((cache / 'intermediary/1.21.11').rglob('*.jar')),
        d / 'server.jar',
    ]
    with socket.socket() as game, socket.socket() as mcp:
        game.bind(('127.0.0.1', 0))
        mcp.bind(('127.0.0.1', 0))
        port, mport = game.getsockname()[1], mcp.getsockname()[1]
    terrain = dict(layers=[dict(block='minecraft:' + name, height=height)
                           for name, height in [('bedrock', 1), ('dirt', 2), ('grass_block', 1)]],
                   biome='minecraft:plains')
    # Prevent uncontrolled hostile spawns between startup and the first console command.
    (d / 'server.properties').write_text(
        f'server-ip=127.0.0.1\nserver-port={port}\nonline-mode=false\nlevel-name=isolated\n'
        f'level-type=minecraft:flat\ngenerator-settings={json.dumps(terrain)}\n'
        'spawn-protection=0\nview-distance=3\nsimulation-distance=3\n'
        'difficulty=peaceful\nlevel-seed=101109\nmax-tick-time=60000\n')
    cfg = d / 'config/numen/server/mcp_server.json'
    cfg.parent.mkdir(parents=True)
    cfg.write_text(json.dumps(dict(v=1, enabled=True, host='127.0.0.1', port=mport, call_timeout_seconds=8, hidden_tools=[])))
    tokens = []
    log = []

    def launch(args, env=None):
        p = sp.Popen(args, env=env, cwd=d, stdin=sp.PIPE, stdout=sp.PIPE, stderr=sp.STDOUT, encoding='utf8', errors='replace')

        def pump():
            for s in p.stdout:
                if 'BOT_CLIPBOARD' in s:
                    tokens.append(s.split()[-1])
                    continue
                log.append(s)
                print(s.rstrip(), flush=True)
        threading.Thread(target=pump, daemon=True).start()
        return p
    options = ['-Dstrata.vex.tactics.enabled=false'] if case == 'numen_archery' else []
    server = launch(['java', *options, '-Dfile.encoding=UTF-8', '-Xmx2G', '-cp', os.pathsep.join(map(str, cp)), 'net.fabricmc.loader.impl.launch.knot.KnotServer', 'nogui'])

    def wait(s, timeout=60):
        start = time.time()
        while not any((s in r for r in log)):
            if server.poll() is not None or time.time() - start > timeout:
                raise RuntimeError(s)
            time.sleep(0.2)

    def run(s, t=0.8, p=server):
        print('>>>', s, flush=True)
        p.stdin.write(s + '\n')
        p.stdin.flush()
        time.sleep(t)
    owner = None
    passed = False
    try:
        wait('Done (', 90)
        owner = launch(['node', str(root / 'tools/mc_owner_bot.js')], dict(os.environ, NODE_PATH=str(root / '.server/tools/node_modules'), STRATA_MC_HOST='127.0.0.1', STRATA_MC_PORT=str(port), STRATA_BOT_NAME='CheckOwner'))
        wait('BOT_SPAWNED', 22)
        run('vexbot settings stats off', 0.15)
        run('gamerule minecraft:spawn_mobs false', 0.2)
        if case in ("retreat_heal", "spear_guard", "spear_combo", "reserve", "spear", "mace", "totem", "wind_heal", "ground_heal", "adaptive_bow", "islands", "confined", "battle_fall", "core", "safety", "pursuit", "fallback", "denied", "archery", "numen_archery"):
            run("difficulty normal", 0.2)
        run('time set day', 0.2)
        run('/numen player summon Tester', 1, owner)
        wait('companion_spawn name=Tester', 15)
        run('numen strata admin Tester on')
        run('tp CheckOwner -6 -60 0', 0.2)
        run('tp Tester 0 -60 0', 0.2)

        def lua(s, t=0.8):
            run('numen drive Tester ' + s, t)

        if case != "core":
            if case in ("arena","sky"):
                arena(run, owner, log, sky=case == "sky")
            elif case == "ceasefire":
                ceasefire(run, lua, log, owner)
            else:
                CASES[case](run, lua, log)
            assert 'ERROR]' not in ''.join(log)
            passed = True
            print('PASS', case, flush=True)
            return

        lua('return strata.move.travel({x=3,y=-60,z=0},1,{y_range={min=-60,max=-59}})', 3)
        lua('return strata.move.travel({x=2,y=-62,z=0},1,{y_range={min=-60,max=-59}})', 1)
        lua('return strata.move.travel({x=3,y=-60,z=0},1,{y_range={min=10,max=20}})', 1)
        run('tp Tester 0 -60 0')
        run('fill 2 -60 0 2 -60 2 stone', 0.2)
        run('give Tester iron_pickaxe', 0.2)
        lua('local c=numen.scan.blocks({"stone","grass_block"},{radius=4}) print(c[1].counts) local r=strata.work.dig({{x=2,y=-60,z=0},{x=2,y=-60,z=1},{x=2,y=-60,z=2}},{count=1}) return {r.status,r.dug,r.left,r.observed,r.picked_items}', 4)
        run('give Tester diamond_sword', 0.2)
        run('summon husk 6 -60 1 {NoAI:1b}', 0.2)
        lua('local e=numen.scan.entities("hostile")[1] strata.plan.start() return strata.vex.attack(e.id)', 1)
        lua('return numen.task.status()', 4)
        run('data get entity @e[type=husk,limit=1] Health')
        lua('return numen.task.status()')
        run('tp Tester 0 -60 0', 0.3)
        run('setblock 2 -60 0 chest{LootTable:"minecraft:chests/ruined_portal",LootTableSeed:345L}', 1.6)
        run('data get block 2 -60 0')
        lua('return numen.scan.container({x=2,y=-60,z=0})')
        run('data get block 2 -60 0')
        lua('return numen.inv.fetch({x=2,y=-60,z=0},"obsidian",1)', 2)
        run('data get block 2 -60 0')
        lua('return numen.status.self()')
        lua('return numen.scan.blocks({"chest","dirt"}, {radius=4})')
        run('setblock -2 -60 0 chest{LootTable:"minecraft:chests/ruined_portal"}', 1.2)
        lua('return numen.scan.container({x=-2,y=-60,z=0})')
        run('data get block -2 -60 0')
        run('setblock -2 -60 0 air', 0.2)
        run('setblock 2 -60 0 air', 0.2)
        run('give Tester oak_planks 20', 0.2)
        run('give Tester cobblestone 32', 0.2)
        lua('return numen.inv.make("furnace",2)', 3)
        run('setblock 2 -60 1 furnace', 0.2)
        run('give Tester raw_iron 5', 0.2)
        run('give Tester coal 2', 0.2)
        lua('return numen.inv.smelt({x=2,y=-60,z=1},"raw_iron",3,{mode="load"})', 2)
        run('data get block 2 -60 1')
        run('setblock 2 -60 -1 chest', 0.2)
        lua('return numen.inv.store({x=2,y=-60,z=-1},{{item="oak_planks",count=2},{item="cobblestone",count=2}})', 2)
        lua('return numen.inv.fetch({x=2,y=-60,z=-1},{{item="oak_planks",count=1},{item="cobblestone",count=1}})', 2)
        run('data get block 2 -60 -1')
        run('give Tester emerald 6', 0.2)
        run('summon villager 0 -60 2 {NoAI:1b,VillagerData:{type:"minecraft:plains",profession:"minecraft:fletcher",level:2},Offers:{Recipes:[{buy:{id:"minecraft:emerald",count:2},sell:{id:"minecraft:bow",count:1},maxUses:12}]}}', 0.4)
        lua('local v for _,e in ipairs(numen.scan.entities("passive")) do if e.type=="minecraft:villager" then v=e end end local w=numen.use.entity(v.id) print(w.screen) return numen.inv.trade(v.id,w.screen.trades[1],1)', 3)
        run('data get entity Tester Inventory')
        run('data get entity @e[type=villager,limit=1] Offers')
        run('kill @e[type=villager]', 0.3)  # Leave a clear line of sight to the second chest.
        lua('return numen.work.collect(8)')
        lua('strata.plan.start() return numen.inv.make("stick",4)')
        run('gamerule minecraft:keep_inventory true', 0.3)
        run('give Tester golden_helmet', 1.2)
        lua('return numen.gear.wear("golden_helmet")')
        run('give Tester diamond_helmet', 1.5)
        lua('return numen.status.self().equipped.head')
        run('kill Tester', 3)
        lua('return numen.status.self().equipped.head')
        run('tp Tester 0 -60 0', 0.2)
        run('setblock 1 -60 0 stone', 0.2)
        run('setblock 1 -59 0 stone', 0.2)
        run('setblock 3 -60 0 chest{LootTable:"minecraft:chests/ruined_portal",LootTableSeed:345L}', 1.5)
        lua('return numen.scan.container({x=3,y=-60,z=0})')
        run('fill 1 -60 0 1 -59 0 air', 1.3)
        lua('return numen.scan.container({x=3,y=-60,z=0})')
        run('setblock 3 -60 0 air', 0.2)
        run('setblock 3 -60 0 chest{LootTable:"minecraft:chests/ruined_portal",LootTableSeed:345L}', 1.5)
        run('data get block 3 -60 0', 0.4)
        lua('local w=numen.use.block({x=3,y=-60,z=0}) numen.gui.close() return w.menu', 1.2)
        run('data get block 3 -60 0 Items', 0.3)
        run('setblock 0 -60 3 chest{LootTable:"minecraft:chests/ruined_portal",LootTableSeed:345L}', 0.1)
        lua('local w=numen.use.block({x=0,y=-60,z=3}) numen.gui.close() return w.menu', 1.2)
        run('data get block 0 -60 3 Items', 0.3)
        output = ''.join(log)
        assert 'ERROR]' not in output
        for fact in (
            'outside_y_range',
            'left_y_range: y_range requires starting on foot inside',
            'remaining_candidates = 2',
            'status = "running"',
            'task=strata.vex.attack status=done',
            'Estimated minecraft:obsidian x1',
            'Contents unknown until opened',
            'deposited = 3',
            'fuel = 1',
            '["minecraft:cobblestone"] = 2',
            '["minecraft:oak_planks"] = 1',
            'trades = 1',
            '["minecraft:emerald"] = 2',
            'Use numen.work.collect({radius=8})',
            'not_detachable',
            'Unopened storage unavailable',
            'queued strata_respawn'
        ):
            assert fact in output, fact
        assert output.count('returned: minecraft:golden_helmet') == 2
        assert 4 <= output.count('queued strata_loot_nearby') <= 5
        assert sum(('following block data: {LootTable:' in line and '345L' in line for line in log)) >= 3
        slots = [line.partition('following block data: ')[2] for line in log if 'following block data: [' in line]
        assert output.count('returned: minecraft:generic_9x3') == 2
        assert len(slots) == 2 and slots[0] == slots[1], slots
        run('/numen token create brain', 1, owner)
        assert tokens, "Owner did not receive the local MCP credential"
        import urllib.request
        import concurrent.futures as futures
        import re
        sys.path.insert(0, str(root / 'tools'))
        from mcp_probe import decode
        session = None

        def rpc(method, params):
            h = {'Accept': 'application/json, text/event-stream', 'Content-Type': 'application/json', 'Authorization': 'Bearer ' + tokens[-1]}
            if session:
                h['Mcp-Session-Id'] = session
            req = urllib.request.Request('http://127.0.0.1:%d/mcp' % mport, headers=h, data=json.dumps(dict(jsonrpc='2.0', id=1, method=method, params=params)).encode())
            with urllib.request.urlopen(req, timeout=25) as resp:
                return (resp.headers.get('Mcp-Session-Id'), decode(resp))
        session, _ = rpc('initialize', dict(protocolVersion='2025-06-18', capabilities={}, clientInfo=dict(name='LocalCheck', version='1')))
        assert 'control' in [t['name'] for t in rpc('tools/list', {})[1]['result']['tools']]

        def call(name, **kwargs):
            data = rpc('tools/call', dict(name=name, arguments=dict(companion='Tester', **kwargs)))[1]
            value = str(data.get('result', {}).get('content', [{}])[0].get('text', data))
            print('MCP', name, kwargs.get('action', ''), value[:320], flush=True)
            return value
        call('control', action='status')
        with futures.ThreadPoolExecutor() as pool:
            live = pool.submit(call, 'lua', code='numen.time.wait(12) return 47')
            time.sleep(1)
            status = call('control', action='status')
            assert 'stale_id' in call('control', action='cancel', id='obsolete')
            pid = re.search('program_id=(p-[a-f0-9-]+)', status)
            assert pid
            call('control', action='cancel', id=pid[1])
            assert 'stopped' in live.result()
        call('control', action='park')
        assert 'parked' in call('lua', code='return 11')
        call('control', action='resume')
        assert 'running program_id=' in call('lua', code='numen.time.wait(10) return 81')
        time.sleep(5)
        notice = call('get_events', wait_seconds=0)
        assert 'strata_program_finished' in notice and 'returned: 81' in notice
        assert 'strata_program_finished' not in call('get_events', wait_seconds=0)
        passed = True
        print('PASS survival integration', flush=True)
    finally:
        if owner and owner.poll() is None:
            run('__quit__', 0.3, owner)
        if server.poll() is None:
            run('stop')
            server.wait(timeout=30)
        if passed and not keep:
            shutil.rmtree(d, ignore_errors=True)


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("Run without -O so regression assertions are enabled")
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("case", choices=["core", *CASES], default="core", nargs="?")
    parser.add_argument("--keep", action="store_true", help="Keep the temporary server directory after passing")
    args = parser.parse_args()
    main(args.case, keep=args.keep)
