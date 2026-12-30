"""关闭游戏后双击运行。只清除此测试实例内 Numen 的对话、笔记、事件和个人 Lua 库。"""
from contextlib import ExitStack
from pathlib import Path
import os
import re
import sys
import stat

CLIENT = Path(r"C:\MC\.minecraft\versions\1.21.11-Fabric 0.20.1")
UUID = re.compile(r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}", re.I)


def check(path):
    try:
        info = path.lstat()
    except FileNotFoundError:
        return False
    if stat.S_ISLNK(info.st_mode) or getattr(info, 'st_file_attributes', 0) & stat.FILE_ATTRIBUTE_REPARSE_POINT:
        raise RuntimeError(f"检测到链接，已停止：{path}")
    return True


def children(folder, uuids=False):
    if check(folder):
        for child in folder.iterdir():
            if (not uuids or UUID.fullmatch(child.name)) and check(child) and child.is_dir():
                yield child


def modules(folder):
    if check(folder):
        yield folder/'modules.json'
        yield folder/'disabled.json'
        yield folder/'strata-origin.json'
        for namespace in children(folder):
            yield from namespace.glob('*.lua')


def targets(root, locks):
    if check(root/'config') and check(root/'config/numen'):
        for player in children(root/'config/numen/players', True):
            yield from modules(player/'modules')
    for world in children(root/'saves'):
        if not check(world/'numen'):
            continue
        lock = world/'session.lock'
        if check(lock):
            handle = locks.enter_context(lock.open('r+b'))
            if os.name == 'nt':
                import msvcrt
                msvcrt.locking(handle.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl
                fcntl.lockf(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
        for body in children(world/'numen/companions', True):
            yield body/'chat.jsonl'
            yield body/'inbox.jsonl'
            if check(body/'memory'):
                yield from (body/'memory').glob('*.md')
        for owner in children(world/'numen/players', True):
            yield from modules(owner/'modules')


def clear(root):
    if not check(root) or root.resolve() != root.absolute():
        raise RuntimeError("客户端路径不存在或指向其他目录")
    with ExitStack() as locks:
        files = [p for p in targets(root, locks) if check(p) and p.is_file()]
        for path in files:
            if not path.resolve().is_relative_to(root.resolve()):
                raise RuntimeError(f"越界路径：{path}")
        for path in files:
            path.unlink()
        return len(files)


if __name__ == '__main__':
    try:
        if not (CLIENT/'mods/numen-fabric-1.21.11-0.1.5.jar').is_file():
            raise RuntimeError("未找到指定测试客户端的 Numen 0.1.5")
        print(f"已清理 {clear(CLIENT)} 个 Numen 记忆文件。")
    except (OSError, RuntimeError) as error:
        print(f"清理未完成，请关闭游戏并检查文件后重试。\n{error}")
        if sys.stdin and sys.stdin.isatty():
            input("按回车退出")
        sys.exit(1)
