import gzip
import tempfile
import unittest
from contextlib import chdir
from pathlib import Path

from replay_report import report, runs


class ReplayTests(unittest.TestCase):
    def test_delayed_contacts_are_attributed_to_the_original_target(self):
        from replay_report import arrow_contacts
        stats = arrow_contacts([
            '[strata-arrow] body=a task=t1 target=husk id=x tick=1',
            '[strata-arrow] body=b task=t1 target=other id=y tick=2',
            '[strata-arrow] body=a task=t2 target=other id=z tick=3',
            '[strata-arrow] id=y tick=7 first=BLOCK',
            '[strata-arrow] id=x tick=8 first=husk',
            '[strata-arrow] id=x tick=9 first=BLOCK',
        ])
        self.assertEqual({'target': 1, 'unknown': 1}, stats['a'])
        self.assertEqual({'block': 1}, stats['b'])

    def test_partial_feed_recovers_complete_packets_by_uuid(self):
        from datetime import datetime
        import json, struct, uuid
        from replay_report import replay, merge_history
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            changed = root/'replay_recordings/demo.mcpr.tmp/changed'
            changed.mkdir(parents=True)
            start = datetime.now()
            agent = uuid.uuid4()
            (changed/'metaData.json').write_text(json.dumps({'date':start.timestamp()*1000,'protocol':774}))
            def frame(ms, payload):
                return struct.pack('>ii',ms,len(payload))+payload
            data = json.dumps([{'kind':'line','line':{'role':'tool','tool_call_id':'x','content':'{}'}}]).encode()
            msg = b'\x18\x0enumen_api:feed'+agent.bytes+bytes([len(data)])+data
            raw = frame(7,msg)+frame(8,msg)+frame(10,b'wdeath.fall Runner')+b'\0\1'
            (changed/'recording.tmcpr').write_bytes(raw)
            feed = []
            _, times, source = replay(root,start,{'Operator','Runner'},{str(agent)},feed=feed)
            self.assertIn('尾部不完整', source)
            self.assertEqual([.01],times)
            self.assertEqual(1,len(merge_history(feed[:1],feed)))
            self.assertEqual(str(agent),feed[0][1]['_agent'])
            self.assertEqual(raw,(changed/'recording.tmcpr').read_bytes())

    def test_nested_failures_are_scoped_and_deduplicated(self):
        from datetime import datetime
        import json
        from replay_report import tool_stats
        now = datetime.now()
        call = {'id':'same','arguments':{'code':'strata.subagent.run("child", code)'}}
        failure = '{"success":false,"message":"limit of 200 calls"}'
        rows = []
        for uid in ('a','b'):
            payload = {'success':True,'message':failure}
            if uid == 'b':
                payload['recent_effects'] = {'child-id':{'ticket':'id','program':'failed'}}
            rows.append((now,{'role':'assistant','_agent':uid,'tool_calls':[call]}))
            rows.append((now,{'role':'tool','_agent':uid,'tool_call_id':'same','content':json.dumps(payload)}))
        stats = tool_stats(rows+rows)
        self.assertEqual((2,2,2,1,1),tuple(stats[k] for k in ('requests','matched','child_failed','masked','scan_limits')))

    def test_timeout_layers(self):
        from replay_report import tool_stats
        import json
        row = {'role':'tool','tool_call_id':'x','content':json.dumps({'success':True,
               'message':'line 7 numen.use.hit: timeout — before interaction\nran past 1200 seconds'})}
        stats = tool_stats([(1,row),(2,row)])
        self.assertEqual((1,1),(stats['lua_limits'],stats['interaction_limits']))

    def test_nested_replay_and_caught_failure(self):
        import json, zipfile
        from datetime import datetime
        from replay_report import replay, tool_stats
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            dest = root / 'replay_recordings/recording/test.mcpr'
            dest.parent.mkdir(parents=True)
            start = datetime.now()
            with zipfile.ZipFile(dest, 'w') as z:
                z.writestr('metaData.json', json.dumps({'date': start.timestamp()*1000, 'players':['abc']}))
            self.assertEqual('test.mcpr', replay(root, start, '', {'abc'})[2])
            self.assertNotEqual('test.mcpr', replay(root, start, '', {'def'})[2])
            data = [(start, {'role':'assistant','tool_calls':[{'id':'1','name':'lua','arguments':'{"code":"numen.api.help()"}'}]}),
                    (start, {'role':'tool','tool_call_id':'1','content':json.dumps({'success':True,'failed_calls':2,'message':'ok'})})]
            stats = tool_stats(data)
            self.assertEqual((1,0,2,2), tuple(stats[k] for k in ('requests','failed','inner','help_chars')))

    def test_rotated_midnight_and_missing_sources(self):
        with tempfile.TemporaryDirectory() as folder, chdir(folder):
            root = Path(folder)
            (root / "logs").mkdir()
            with gzip.open(root / "logs/2026-12-15-1.log.gz", "wt") as log:
                for text in [
                    "23:59:57 Starting integrated minecraft server",
                    "00:00:01 [strata] task_finished id=t1 task=dig status=failed result=timed out after 300 s",
                    "00:00:03 Stopping server",
                    "00:05:00 Starting integrated minecraft server",
                    "00:05:01 [strata] task_finished id=t2 task=attack status=timeout result=timed out",
                    "00:05:02 Stopping server",
                ]:
                    log.write(f"[{text[:8]}] [Server thread/INFO]: {text[9:]}\n")
            later, first = runs(root, 2)
            self.assertEqual(later[1][0][0].day, 16)
            report(root, first)
            doc = next(Path("build/replay-reports").glob("*.md")).read_text(encoding="utf8")
            self.assertIn("交互超时行 未知",doc)
            self.assertIn("Lua 总时限 未知",doc)
            self.assertIn("≈00:04 高 dig 超时", doc)
            self.assertIn("缺少 Agent", doc)
            self.assertNotIn("attack", doc)
