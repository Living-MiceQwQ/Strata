"""Production JAR integration checks. Run with Java 21 on PATH after preparing the local
Fabric survival runtime and owner bot. This creates a new loopback-only world per run.
Never connects to a live game. The transient MCP secret stays inside the probe.
"""
import argparse
import json
import os
import shutil
import socket
import subprocess as sp
import sys
import tempfile
import threading
import time
from pathlib import Path


def travel(run, lua, log):
    """Require actual boat motion, arrival on foot and an observed dimension transition."""
    run('tp Tester 0.5 -60 0.5', 0.3)
    run('fill 2 -62 -12 21 -61 12 water', 0.5)
    run('give Tester oak_boat', 0.4)
    lua('return numen.move.walk({x=26,y=-60,z=0},1)', 2)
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
    assert 'task=numen.move.walk status=done' in output and 'dug = 0' in output and 'placed = 0' in output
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
    """Check automatic clearance, then a constrained retreat with defense still active."""
    run('fill 3 -60 -2 3 -56 2 obsidian', 0.3)
    run('give Tester iron_pickaxe', 0.2)
    lua('return numen.move.walk({x=5,y=-60,z=0},1,{y_range={min=-60,max=-60}})', 6)
    run('execute if block 3 -60 0 obsidian run say obstacle_preserved')
    output = ''.join(log)
    assert '[Server] obstacle_preserved' in output and 'task=numen.move.walk status=done' in output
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
    end = 'task=strata.vex.attack status=failed result=blocked_under_threat'
    assert output.count(end) == 1
    assert 'controller=FleeChain job=-' in output.split(end)[1]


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


def pursuit(run, lua, log):
    """With native tunnelling enabled globally, only Numen should open the corridor."""
    run('vexbot settings minetotarget on', 0.3)
    run('time set midnight', 0.2)
    run('fill -1 -61 -1 10 -58 1 bedrock hollow', 0.3)
    run('tp Tester 0.5 -60 0.5', 0.2)
    run('give Tester diamond_sword', 0.2)
    run('give Tester diamond_shovel', 0.2)
    run('summon husk 8.5 -60 0.5 {NoAI:1b,PersistenceRequired:1b}', 0.3)
    # Acquire the target before blocking line of sight.
    lua('local e=numen.scan.entities("hostile")[1] numen.time.wait(1) return strata.vex.attack(e.id)', 0.25)
    run('fill 3 -60 0 3 -59 0 dirt', 0.3)
    for _ in range(60):
        if 'returned: {mined = 2,' in ''.join(log):
            break
        time.sleep(0.25)
    run('execute if block 3 -60 0 air if block 3 -59 0 air run say corridor_open')
    output = ''.join(log)
    assert '[Server] corridor_open' in output
    assert 'task=strata.vex.attack status=done' in output
    assert 'approach dug 2, placed 0' in output and 'returned: {mined = 2,' in output


CASES = {"travel": travel, "supplies": supplies, "safety": safety, "pursuit": pursuit}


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
    server = launch(['java', '-Dfile.encoding=UTF-8', '-Xmx2G', '-cp', os.pathsep.join(map(str, cp)), 'net.fabricmc.loader.impl.launch.knot.KnotServer', 'nogui'])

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
        if case in ("core", "safety", "pursuit"):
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
            CASES[case](run, lua, log)
            assert 'ERROR]' not in ''.join(log)
            passed = True
            print('PASS', case, flush=True)
            return

        lua('return numen.move.walk({x=3,y=-60,z=0},1,{y_range={min=-60,max=-59}})', 3)
        lua('return numen.move.walk({x=2,y=-62,z=0},1,{y_range={min=-60,max=-59}})', 1)
        lua('return numen.move.walk({x=3,y=-60,z=0},1,{y_range={min=10,max=20}})', 1)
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
