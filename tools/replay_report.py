"""python tools/replay_report.py [--root VERSION] [--run 1]"""
import argparse, gzip, json, re, struct, zipfile, html, statistics
from collections import Counter
from contextlib import ExitStack
from uuid import UUID
from datetime import datetime, timedelta
from pathlib import Path
from bisect import bisect_right


def runs(root, limit):
    logs = root / 'logs'
    for path in sorted([*logs.glob('*.log.gz'), *logs.glob('latest.log')],
                       key=lambda p: p.stat().st_mtime, reverse=True):
        sessions, rows, versions = [], [], {}
        day = datetime.fromtimestamp(path.stat().st_mtime).date()
        if path.suffix == '.gz': day = datetime.fromisoformat(path.name[:10]).date()
        with (gzip.open if path.suffix == '.gz' else open)(path, 'rt', encoding='utf8', errors='replace') as f:
            for i, line in enumerate(f, 1):
                if not re.match(r'^\[\d\d:\d\d:\d\d]', line):
                    continue
                if v := re.search(r'\[strata-version\] mod=(\w+) ', line):
                    versions[v[1]] = (i,line.rstrip())
                    continue
                if 'Starting integrated minecraft server' in line:
                    if rows:
                        sessions.append(rows)
                    rows = []
                elif not rows:
                    continue
                stamp = datetime.fromisoformat(f'{day} {line[1:9]}')
                if rows and stamp < rows[-1][0] - timedelta(hours=12):
                    day += timedelta(days=1)
                    stamp += timedelta(days=1)
                if not rows:
                    rows.extend((stamp, number, text) for number,text in versions.values())
                rows.append((stamp, i, line.rstrip()))
                if 'Stopping server' in line and 'Server thread' in line:
                    sessions.append(rows)
                    rows = []
        if rows:
            sessions.append(rows)
        shift = datetime.fromtimestamp(path.stat().st_mtime).date() - day if path.name=='latest.log' else timedelta()
        for rows in reversed(sessions):
            ids = set(m[1] for _, _, l in rows if (m := re.search(r'companion_spawn .*?uuid=([\w-]+)', l)))
            if ids or any('[strata] task_finished' in l for _, _, l in rows):
                yield path, [(t+shift,i,l) for t,i,l in rows], ids
                limit -= 1
                if not limit:
                    return


def packet_position(packet, tracked, agents):
    """Protocol 774 Add Entity and Entity Position Sync. Ignore movement with no UUID anchor."""
    from uuid import UUID
    if not packet or packet[0] not in (1, 0x23):
        return
    entity = 0
    for index, byte in enumerate(packet[1:6]):
        entity |= (byte & 127) << (7*index)
        if byte < 128:
            break
    else:
        return
    offset = 2 + index
    if packet[0] == 1 and len(packet) >= offset+16:
        uid = str(UUID(bytes=packet[offset:offset+16]))
        tracked.pop(entity, None)
        if uid in agents:
            tracked[entity] = uid
    elif packet[0] == 0x23 and entity in tracked and len(packet) == offset+57:
        return tracked[entity], tuple(round(v, 2) for v in struct.unpack_from('>ddd',packet,offset))


def read_feed(packet, agents):
    """Only use timestamped tool activity from a matching companion's live Numen feed."""
    if not packet.startswith(b'\x18\x0enumen_api:feed') or len(packet) < 33:
        return
    uid = str(UUID(bytes=packet[16:32]))
    if uid not in agents:
        return
    size = 0
    for i, byte in enumerate(packet[32:37]):
        size |= (byte & 127) << (7*i)
        if byte < 128:
            break
    else:
        return
    offset = 33+i
    if size > len(packet)-offset:
        return
    try:
        entries = json.loads(packet[offset:offset+size])
    except (ValueError, RecursionError):
        return
    if not isinstance(entries, list):
        return
    for entry in entries:
        if not isinstance(entry, dict) or entry.get('kind') != 'line':
            continue
        line = entry.get('line')
        if not isinstance(line, dict) or line.get('role') not in ('assistant', 'tool'):
            continue
        yield {'_agent':uid, **{key:line[key] for key in ('role','tool_calls','content','tool_call_id','model')
                               if key in line and (key!='content' or line['role']=='tool')}}


def replay(root, start, name, ids=None, positions=None, feed=None):
    folder = root/'replay_recordings'
    names = ([name] if isinstance(name,str) else name) or []
    markers = [s.encode() for s in names if s]
    candidates = []
    for p in [*folder.rglob('*.mcpr'), *folder.rglob('*.mcpr.tmp')]:
        try:
            temporary = p.is_dir()
            if temporary:
                meta = json.loads((p/'changed/metaData.json').read_bytes())
            else:
                with zipfile.ZipFile(p) as z:
                    meta = json.loads(z.read('metaData.json'))
            origin = datetime.fromtimestamp(meta['date']/1000)
            delta = abs((origin-start).total_seconds())
            players = set(meta.get('players') or [])
            if delta > 30 or (players and ids and players.isdisjoint(ids)):
                continue
            candidates.append(((-len(players.intersection(ids or ())),delta,temporary),origin,p,meta.get('protocol')))
        except (KeyError, ValueError, TypeError, zipfile.BadZipFile, OSError, OverflowError):
            continue

    for (_,_,temporary), origin, p, protocol in sorted(candidates, key=lambda x:x[0]):
        if not markers and positions is None and feed is None:
            return origin, [], p.name
        if protocol != 774:
            return origin, [], p.name+'（协议未知，未读取数据包）'
        deaths, tracked, snapshots, history = [], {}, {}, []
        partial = False
        try:
            with ExitStack() as stack:
                if temporary:
                    f = stack.enter_context((p/'changed/recording.tmcpr').open('rb'))
                else:
                    z = stack.enter_context(zipfile.ZipFile(p))
                    f = stack.enter_context(z.open('recording.tmcpr'))
                while h := f.read(8):
                    if len(h) < 8:
                        partial = True
                        break
                    ms, n = struct.unpack('>ii', h)
                    if not 0 < n <= 33554432 or ms < 0:
                        partial = True
                        break
                    packet = f.read(n)
                    if len(packet) < n:
                        partial = True
                        break
                    if positions is not None:
                        sample = packet_position(packet, tracked, ids or ())
                        if sample:
                            uid, pos = sample
                            snapshots.setdefault(uid, []).append((ms/1000, pos))
                    if packet[0] == 0x77 and b'death.' in packet and any(s in packet for s in markers):
                        deaths.append(ms/1000)
                    if feed is not None and packet[0] == 0x18:
                        for line in read_feed(packet, ids or ()):
                            history.append((origin+timedelta(milliseconds=ms),line))
        except (KeyError, ValueError, zipfile.BadZipFile, EOFError, OSError):
            continue
        if positions is not None:
            positions.update(snapshots)
        if feed is not None:
            feed.extend(history)
        return origin, deaths, p.name + ('（只读临时回放）' if temporary else '') + ('（尾部不完整）' if partial else '')
    return start, [], '无回放，使用开服时间'


def merge_history(saved, feed):
    """Prefer saved records. A retransmitted call is not a second attempt."""
    seen = set()
    merged = []
    for t, row in [*saved, *feed]:
        uid = row['_agent']
        role = row.get('role')
        if role == 'assistant' and row.get('tool_calls'):
            unique = []
            for call in row['tool_calls']:
                if not isinstance(call,dict):
                    continue
                key = (uid,role,call.get('id'))
                if key[-1] and key in seen:
                    continue
                seen.add(key)
                unique.append(call)
            if not unique:
                continue
            row = dict(row, tool_calls=unique)
        elif role == 'tool':
            key = (uid,role,row.get('tool_call_id'))
            if key[-1] and key in seen:
                continue
            seen.add(key)
        merged.append((t,row))
    return sorted(merged, key=lambda a:a[0])


def child_outcomes(obj, code, message):
    effects = obj.get('recent_effects') or {}
    structured = [v for k,v in effects.items() if k.startswith('child-') and isinstance(v,dict)] if isinstance(effects,dict) else []
    if structured:
        for effect in structured:
            if effect.get('program') in ('success','failed'):
                yield effect.get('ticket'), effect['program']=='success', str(effect.get('error',''))
    elif 'strata.subagent' in code and re.search(r'\.run\s*\(',code):
        # Legacy scripts printed a serialized receipt. This is an estimate, not trusted structured data.
        for match in re.finditer(r'\{"success":(?:true|false),"message"', message):
            try:
                child, _ = json.JSONDecoder().raw_decode(message, match.start())
            except (ValueError,RecursionError):
                continue
            yield None, child['success'], str(child.get('message',''))


def tool_stats(history):
    stats = Counter()
    pending, seen, prior, reused = {}, set(), set(), set()
    timed, tickets, requests = set(), set(), set()
    for t, row in history:
        uid = row.get('_agent', '')
        for call in row.get('tool_calls') or []:
            identity = (uid, call.get('id'))
            if identity[1] and identity in requests:
                continue
            requests.add(identity)
            args = call.get('arguments', '')
            if not isinstance(args, str):
                args = json.dumps(args, sort_keys=True)
            try:
                code = json.loads(args).get('code', '')
            except (ValueError, AttributeError):
                code = ''
            if isinstance(code, str):
                for module in prior:
                    if re.search(r'(?<![\w.])' + re.escape(module) + r'\.\w+\s*\(', code):
                        reused.add(module)
            key = (uid, call.get('name'), args)
            stats['requests'] += 1
            stats['repeated'] += key in seen
            seen.add(key)
            pending[uid, call.get('id')] = (t, 'numen.api.help' in args, code if isinstance(code,str) else '')
            stats['module_reads'] += 'numen.module.show' in args
        if row.get('role') != 'tool':
            continue
        try:
            obj = json.loads(row.get('content', ''))
        except (ValueError, TypeError):
            continue
        if not isinstance(obj, dict):
            continue
        message = str(obj.get('message', ''))
        identity = (uid, row.get('tool_call_id') or t)
        if identity in timed:
            continue
        timed.add(identity)
        if message:
            stats['lua_limits'] += bool(re.search(r'ran past \d+ seconds', message, re.I))
            stats['interaction_limits'] += len(set(re.findall(
                r'(?m)^line \d+ numen\.use\.\w+: timeout\b', message)))
        for row_text in re.findall(r'\{[^{}]*\}', message):
            module = re.search(r'name = "([a-z0-9_]+\.[a-z0-9_]+)"', row_text)
            last = re.search(r'last_run = (\d+)', row_text)
            if module and last and 'whose = "yours"' in row_text and int(last[1]) < history[0][0].timestamp()*1000:
                prior.add(module[1])
        stats['chars'] += len(message)
        stats['failed'] += obj.get('success') is False
        stats['inner'] += obj.get('failed_calls', len(re.findall(
            r'(?m)^line [0-9]+ [\w.]+: [\w]+ —', message)))
        item = pending.pop((uid, row.get('tool_call_id')), None)
        if item:
            stats['matched'] += 1
            for ticket, ok, detail in child_outcomes(obj,item[2],message):
                if ticket and (uid,ticket) in tickets:
                    continue
                tickets.add((uid,ticket))
                stats['children'] += 1
                stats['legacy_children'] += not ticket
                stats['child_failed'] += not ok
                stats['masked'] += not ok and obj.get('success') is True and not ticket
                stats['scan_limits'] += 'limit of 200 calls' in detail
            stats['ms'] += round((t-item[0]).total_seconds()*1000)
            if item[1]:
                stats['help_chars'] += len(message)
    stats['prior_modules'] = ', '.join(sorted(reused))
    return stats


def arrow_contacts(lines):
    """Join by projectile UUID, including delayed impacts after a task or target change."""
    launches, contacts, totals = {}, {}, {}
    for line in lines:
        if '[strata-arrow]' not in line:
            continue
        data = dict(re.findall(r'(\w+)=([\w-]+)', line.split('[strata-arrow]', 1)[1]))
        key = data.get('id')
        if not key:
            continue
        if 'body' in data and 'target' in data:
            launches[key] = data['body'], data['target']
        elif 'first' in data:
            contacts.setdefault(key, data['first'])
    for key, (body, target) in launches.items():
        hit = contacts.get(key)
        kind = 'unknown' if hit is None else 'target' if hit == target else 'block' if hit == 'BLOCK' else 'other'
        totals.setdefault(body, Counter())[kind] += 1
    return totals


def report(root, run):
    path, rows, ids = run
    start, end = rows[0][0], rows[-1][0]
    names = {m[2]:m[1] for _,_,line in rows if (m:=re.search(r'companion_spawn name=(\S+) uuid=([\w-]+)',line))}
    positions, feed = {}, []
    origin, times, source = replay(root, start, set(names.values()), ids, positions, feed)
    events, turns, history, delays, anchors = [], [], [], [], []
    for uid in ids:
        for p in (root/'saves').glob(f'*/numen/companions/{uid}/chat.jsonl'):
            for raw in p.read_text(encoding='utf8').splitlines():
                try:
                    j = json.loads(raw)
                except ValueError:
                    continue
                t = datetime.fromtimestamp(j.get('ts',0)/1000)
                if start <= t < end+timedelta(seconds=1):
                    history.append((t,{**j,'_agent':uid}))
    saved = len(history)
    history = merge_history(history, feed)
    if not saved and feed:
        source += ' · 工具记录来自回放，时间为收到数据包时刻'
    elif feed:
        source += ' · 优先采用存档记录，按角色与调用编号补入回放'

    for t,j in history:
        if j.get('role')=='assistant':
            turns.append(t)
        if j.get('role')=='tool':
            msg = j.get('content','')
            try:
                obj = json.loads(msg)
            except ValueError:
                continue
            if not isinstance(obj,dict):
                continue
            err = re.search(r'line \d+ ([\w.]+: \w+) —',str(obj.get('message')))
            if err or obj.get('success') is False:
                events.append((t,4,err[1] if err else '工具失败',j.get('tool_call_id','')))
    tasks, controls, by_body, deaths = Counter(), Counter(), {}, Counter()
    callers, jobs = {}, {}
    has_deaths = any('[strata] companion_death' in l for _,_,l in rows)
    task_limits = 0
    began, durations = {}, {}
    intervals = []
    spans, controllers, short = [], {}, {}
    for t,i,l in rows:
        evidence = f'L{i} {l}'
        if m:=re.search(r'chat done in (\d+)ms',l):
            delays.append(int(m[1])/1000)
            spans.append((t-timedelta(seconds=delays[-1]),t))
        if 'Server thread' not in l:
            if 'SSE idle' in l or '/ERROR]' in l:
                events.append((t,4,'客户端错误',f'L{i}'))
            continue
        actor = re.search(r'\buuid=([\w-]+)', l)
        body = actor[1] if actor else '未知'
        if m:=re.search(r'\[strata-body] .*? to=(\S*) hp=',l):
            if body in controllers:
                prev, key = controllers[body]
                intervals.append((prev,t,key))
            controllers[body] = t, body + '/' + (m[1] or 'idle')
        if 'companion_death' in l or 'companion_remove' in l:
            if body in controllers:
                prev, key = controllers.pop(body)
                intervals.append((prev,t,key))
        if m:=re.search(r'\[strata-job\] body=[\w-]+ task=(t\d+) fn=([\w.]+)',l):
            began.setdefault(m[1], (t,evidence))
        if m:=re.search(r'job=(t\d+)/([\w.]+)',l):
            began.setdefault(m[1], (t,evidence))
            if body in ids:
                jobs[m[1]] = body
        if m:=re.search(r'\[strata-child] parent=([\w-]+) child=([\w-]+).* job=(\S+)',l):
            callers[m[3]] = m[1]
            jobs[m[3]] = m[2]
        if m:=re.search(r'\[strata-job] body=([\w-]+) task=(t\d+)',l):
            jobs[m[2]] = m[1]
        if '[strata] companion_death' in l or (not has_deaths and 'halt DEATH' in l):
            if m:=re.search(r'(?:uuid=|numen-entity#)([\w-]+)',l):
                deaths[m[1]] += 1
            anchors.append(t)
            events.append((t,1,'死亡',evidence))
        if 'Arrived[]' in l and re.search('走了 [01] 步 挖 0 放 0',l):
            short.setdefault(body, []).append((t,evidence))
        if m:=re.search(r'\[strata] task_finished id=(\S+) task=(\S+) status=(\w+) result=(.*)',l):
            tid,task,status,result=m.groups()
            tasks[status]+=1
            assigned = re.search(r' body=([\w-]+)$',result)
            uid = assigned[1] if assigned else jobs.get(tid,'未知')
            by_body.setdefault(uid,Counter())[status]+=1
            if tid in callers:
                evidence += ' 下令 '+callers[tid]+' 执行 '+uid
            task_limits += status=='timeout' or 'timed out after' in result
            if tid in began:
                first, line = began.pop(tid)
                seconds=(t-first).total_seconds()
                durations.setdefault(task,[]).append(seconds)
                if task=='strata.vex.attack' and seconds>=30:
                    events.append((first,2,'长攻击待核查 '+tid,line+f' 持续约 {seconds:.0f}s 至 '+evidence))
                elif status=='timeout' or 'timed out after' in result:
                    evidence+=f' 首次观察 {first:%H:%M:%S} 持续至少 {seconds:.0f}s'

            steps = short.pop(uid, [])
            if len(steps)>=15:
                events.extend((s,2,'疑似原地重复寻路 '+tid,e) for s,e in steps)
            built=re.search(r'built (\d+)/(\d+)',result)
            if status=='timeout' or 'timed out after' in result:
                events.append((t,2,task+' 超时',evidence))
            elif status!='done':
                events.append((t,3,task+' '+status+' '+result.split(':')[0][:40],evidence))
            elif built and built[1]!=built[2]:
                events.append((t,3,task+' 部分完成',evidence))
        if '/ERROR]' in l or 'Exception' in l or ('主线程这一刻寻路用了' in l and re.search(r'\b(?:[5-9]\d|\d{3,})\.',l)):
            events.append((t,4,'慢寻路' if '寻路用了' in l else '服务端异常',f'L{i}'))
    intervals.extend((prev,end,key) for prev,key in controllers.values())
    for left,right,who in intervals:
        controls[who]+=sum(max(0,(min(right,b)-max(left,a)).total_seconds()) for a,b in spans)
    if len(times)!=len(anchors):
        times=[]
    sync=dict(zip(anchors,times))
    def estimate(t):
        a=min(sync,key=lambda x:abs((x-t).total_seconds())) if sync else origin
        sec=max(0,int(sync.get(a,0)+(t-a).total_seconds()))
        return sec
    def clock(t):
        sec = estimate(t)
        return ('' if t in sync else '≈')+f'{sec//60:02}:{sec%60:02}'
    groups=[]
    for event in sorted(events,key=lambda e:e[0]):
        t,level,key,_=event
        if not groups or groups[-1][-1][1:3]!=(level,key) or level==1 or (t-groups[-1][-1][0]).total_seconds()>60:
            groups.append([])
        groups[-1].append(event)
    print(path, source, len(sync),'校准点',len(turns),'回合',tasks)
    out=Path('build/replay-reports')/f'{start:%Y%m%d-%H%M%S}.md'
    out.parent.mkdir(parents=True,exist_ok=True)
    with out.open('w',encoding='utf8') as f:
        def emit(s):
            print(s,file=f)
        emit(f'# {start} — {end}\n\n{path.name} · {source} · {len(sync)} 死亡校准点 · ≈ 为估算\n\n'
             f'{len(turns) if history else "未知"} 回合 · {dict(tasks)} · 模型 {sum(delays)/60:.1f} 分钟 · 中位数 {statistics.median(delays or [0]):.1f}s\n')
        s = tool_stats(history)
        receipts = any(row.get("role") == "tool" for _,row in history)
        versions = [m[1] for _,_,line in rows if (m:=re.search(
            r'\[strata-version\] (mod=[\w.+= -]+)$',line))]
        for version in sorted(set(versions)):
            emit(f"- `{version}`")
        emit(f"任务超时 {task_limits} · 交互超时行 {s['interaction_limits'] if receipts else '未知'} · Lua 总时限 {s['lua_limits'] if receipts else '未知'} · 已观测起点但无终态 {len(began)}（各层独立，不求和）\n")
        models = sorted({j['model'] for _,j in history if j.get('model')})
        flags = sorted(set(re.findall(r'(?:vexEnabled|pvpEnabled|vex_pvp|server_pvp|delegate|strata_admin)="?(?:true|false)|pvp_tier="?(?:no_players|other_players|any_player)',
                                      '\n'.join(str(j.get('content','')).replace('\\"','"') for _,j in history))))
        flags = [flag.replace('"','') for flag in flags]
        emit(f"模型 {models or '未知'} · 快照开关 {flags or '未知'}\n")
        for uid in sorted(ids | set(by_body)):
            emit(f"- {names.get(uid,'执行者未标明')} · {uid} · 死亡 {deaths[uid]} · 任务终态 {dict(by_body.get(uid,{}))}\n")
        for uid, counts in arrow_contacts(line for _, _, line in rows).items():
            emit(f"- {names.get(uid, uid)} · 显式攻击发射 {sum(counts.values())} 支箭"
                 f" · 首碰指定目标 {counts['target']} · 方块 {counts['block']} · 其他实体 {counts['other']}"
                 f" · 未观测到首碰 {counts['unknown']}（首碰不代表造成伤害）\n")
        if not receipts:
            emit("缺少本时段的工具回执，调用、交互超时和 Lua 时限统计未知。\n")
        else:
            emit(f"工具 {s['requests']} 次 · 匹配回执 {s['matched']} · 顶层失败 {s['failed']} · 内部失败记录 {s['inner']}（旧日志按行估计）"
                 f" · 相同参数重复 {s['repeated']} · 请求至回执合计 {s['ms']/1000:.3f}s\n")
            emit(f"含帮助查询的回执 {s['help_chars']} / 全部 {s['chars']} 字符 · 读取模块的脚本 {s['module_reads']} 次\n")
            emit(f"可识别的帮手回执 {s['children']} · 失败 {s['child_failed']} · 外层成功且未单列的失败 {s['masked']}"
                 f" · 200 次调用上限 {s['scan_limits']} · 其中旧版输出推断 {s['legacy_children']}（可能漏计）\n")
            if s['prior_modules']:
                emit(f"脚本引用过此前运行的个人模块（按历史回执与调用文本匹配，未确认执行） {s['prior_modules']}\n")
        if positions:
            emit("回放绝对位置采样（按同伴 UUID，暂停会导致估算偏移，采样点不代表动作发生时的位置）\n")
            for uid, samples in positions.items():
                emit(f"- {uid} · {len(samples)} 个采样 · 首尾 {samples[0]} → {samples[-1]}")
                for t,j in history:
                    if j['_agent'] != uid or j.get('role') != 'tool':
                        continue
                    result = j.get('content','')
                    if not re.search(r'"success":\s*false|: (?:failed|denied|not_found) —|"failed_calls":\s*[1-9]', result):
                        continue
                    sec = estimate(t)
                    index = bisect_right(samples, sec, key=lambda sample:sample[0])
                    if index:
                        stamp, pos = samples[index-1]
                        if sec-stamp <= 45:
                            emit(f"  - {t:%H:%M:%S} 工具异常 · 估算前一个位置采样 {stamp:.1f}s {pos}")
            emit("")
        emit("与模型请求同时发生的各角色控制时长估算（秒，多个角色可重叠，不能据此认定使用了模型） "+str({k:round(v,1) for k,v in controls.most_common() if v})+"\n")
        tokens = [tuple(map(int,m.groups())) for _,_,line in rows if (m:=re.search(r'tokens=(\d+)/(\d+)',line))]
        usage = f"{sum(a for a,b in tokens)}/{sum(b for a,b in tokens)}" if tokens else "未知"
        emit(f"请求记录 token 输入/输出（含重复上下文） {usage}\n")
        emit("任务首次观察至结束（仅有控制权记录的样本）\n")
        for task,values in sorted(durations.items()):
            emit(f"- {task} · {len(values)} 次 · 中位数 {statistics.median(values):.1f}s · 最长 {max(values):.1f}s")
        emit("\n## 时间索引\n")
        if not turns:
            emit('缺少 Agent 日志\n')
        for n,g in enumerate(groups,1):
            t,k,key,_=g[0]
            emit(f'- [{clock(t)} {"严重 高 中 低".split()[k-1]} {html.escape(key)} ×{len(g)}](#e{n})')
        for n,g in enumerate(groups,1):
            emit(f'\n<a id="e{n}"></a>\n<details><summary>{n}. {html.escape(g[0][2])}</summary>\n<pre>')
            for t,_,_,line in g:
                emit(f'{clock(t)} {t:%H:%M:%S} R{bisect_right(turns,t+timedelta(milliseconds=999)) or "?"} {html.escape(line)}')
            emit('</pre></details>\n')
    print(out)


if __name__=='__main__':
    parser=argparse.ArgumentParser()
    parser.add_argument('--root',type=Path,default=Path(r'C:\MC\.minecraft\versions\1.21.11-Fabric 0.20.1'))
    parser.add_argument('--run',type=int)
    args=parser.parse_args()
    choices=list(runs(args.root,10))
    for n,(p,r,_) in enumerate(choices,1):
        print(n,r[0][0],'-',r[-1][0],p.name)
    if not choices:
        parser.error('未找到测试，请指定 --root')
    num=args.run or int(input('选择测试编号 > '))
    if not 1<=num<=len(choices):
        parser.error('编号超出范围')
    report(args.root,choices[num-1])

