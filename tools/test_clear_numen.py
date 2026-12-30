import runpy
import tempfile
import unittest
from pathlib import Path

class ClearMemoryTest(unittest.TestCase):
    @unittest.skipUnless(__import__('os').name == 'nt', 'uses the Windows world lock')
    def test_open_world_blocks_the_whole_cleanup(self):
        import msvcrt
        clear = runpy.run_path(str(Path(__file__).with_name('clear_numen.py')))['clear']
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root/'saves/busy/numen').mkdir(parents=True)
            module = root/'config/numen/players/00000000-0000-0000-0000-000000000001/modules/my/a.lua'
            module.parent.mkdir(parents=True)
            module.write_text('old')
            with (root/'saves/busy/session.lock').open('w+b') as handle:
                handle.write(b'abc')
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
                with self.assertRaises(OSError):
                    clear(root)
                self.assertTrue(module.exists())
            self.assertEqual(1, clear(root))

    def test_instance(self):
        clear = runpy.run_path(str(Path(__file__).with_name('clear_numen.py')))['clear']
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            uid = '00000000-0000-0000-0000-000000000001'
            body = root/'saves/world/numen/companions'/uid
            owner = root/'config/numen/players'/uid
            remove = [body/'chat.jsonl', body/'memory/home.md', body/'inbox.jsonl',
                      owner/'modules/my/demo.lua', owner/'modules/modules.json',
                      root/'saves/world/numen/players'/uid/'modules/my/demo.lua']
            keep = [body/'binding.json', body/'stats.json', root/'saves/world/level.dat',
                    root/'config/numen/server/modules/mod/default.lua', owner/'prefs.json',
                    root/'config/numen/server/keys/demo.key', owner/'modules/README.txt']
            for path in remove + keep:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text('test')
            self.assertEqual(len(remove), clear(root))
            self.assertFalse(any(p.exists() for p in remove))
            self.assertTrue(all(p.read_text() == 'test' for p in keep))
            self.assertEqual(0, clear(root))

