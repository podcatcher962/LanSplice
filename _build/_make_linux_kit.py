# -*- coding: utf-8 -*-
"""
打一个「信创系统验证包」：源码 + 自检脚本 → tar.gz

    python _build/_make_linux_kit.py

产物：
    _linux_kit/dist/LanSplice-<版本>-linux-kit/
    _linux_kit/dist/LanSplice-<版本>-linux-kit.tar.gz

为什么不用 zip：Linux 上 unzip 不一定装，tar 一定有。
"""
import hashlib
import os
import re
import shutil
import sys
import tarfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
KIT = os.path.join(ROOT, "_linux_kit")
DIST = os.path.join(KIT, "dist")

PY_FILES = [
    "link2pc_core.py", "link2pc_gui.py", "link2pc_cli.py",
    "link2pc_platform.py", "link2pc_paths.py", "link2pc_history.py",
    "link2pc_i18n.py", "link2pc_web.py", "link2pc_tray.py",
    "link2pc_deps.py",
    # v1.7.3 内网聊天。漏了这两个，Linux 版会静默降级成「没有聊天」——
    # gui 里是 try/except 导入的，不报错、只是功能没长出来。
    "link2pc_chat.py", "link2pc_chatwin.py",
    # v1.8.0 目录自动同步
    "link2pc_sync.py",
    # v2.0.0 网络体检（内置窗口）。这几个漏了 Linux 版不会崩 ——
    # gui 里是 try/except 导入，会自动退回 v1.x 的纯文本诊断，
    # 但用户在 Linux 上看不到那个三栏窗口，等于新功能白做了。
    "link2pc_diag.py",
    "netcheck_core.py", "netcheck_rules.py",
    "netcheck_scan.py", "netcheck_report.py",
]
KIT_FILES = [
    ("使用说明.md", 0o644),
    ("verify.sh", 0o755),
    ("uos_check.py", 0o755),
]
# v2.0.3：README.md 变成英文正文，中文那份单独一个文件。两份都塞进包，
# 信创机器上的中英文用户都能直接看自己那份。
EXTRA = [("app.ico", 0o644), ("LICENSE", 0o644), ("README.md", 0o644),
         ("README.zh-CN.md", 0o644), ("install.sh", 0o755)]
DOCS = ["linux.md"]
WHEEL_FLAVOR = "cp37-x86_64"


def app_ver():
    with open(os.path.join(ROOT, "link2pc_core.py"), encoding="utf-8") as f:
        m = re.search(r'APP_VER\s*=\s*["\']([^"\']+)', f.read())
    return m.group(1) if m else "0.0.0"


def main():
    ver = app_ver()
    name = "LanSplice-%s-linux-kit" % ver
    stage = os.path.join(DIST, name)
    if os.path.isdir(stage):
        shutil.rmtree(stage)
    os.makedirs(stage)
    os.makedirs(os.path.join(stage, "docs"), exist_ok=True)

    missing = []
    n = 0
    for f in PY_FILES:
        src = os.path.join(ROOT, f)
        if not os.path.isfile(src):
            missing.append(f)
            continue
        shutil.copy2(src, os.path.join(stage, f))
        os.chmod(os.path.join(stage, f), 0o644)
        n += 1
    for f, mode in EXTRA:
        src = os.path.join(ROOT, f)
        if os.path.isfile(src):
            shutil.copy2(src, os.path.join(stage, f))
            os.chmod(os.path.join(stage, f), mode)
            n += 1
        else:
            missing.append(f)
    for f, mode in KIT_FILES:
        src = os.path.join(KIT, f)
        if not os.path.isfile(src):
            missing.append(f)
            continue
        shutil.copy2(src, os.path.join(stage, f))
        os.chmod(os.path.join(stage, f), mode)
        n += 1
    for f in DOCS:
        src = os.path.join(ROOT, "docs", f)
        if os.path.isfile(src):
            shutil.copy2(src, os.path.join(stage, "docs", f))
            n += 1
        else:
            missing.append("docs/" + f)

    # UOS 20 / Python 3.7 / x86_64 的离线加密依赖。
    # wheel 原样入包，安装或便携自检时才解包，许可证也随 dist-info 保留。
    wheel_src = os.path.join(KIT, "wheels")
    wheel_dst = os.path.join(stage, "wheels", WHEEL_FLAVOR)
    wheel_names = sorted(f for f in os.listdir(wheel_src) if f.endswith(".whl"))
    if not wheel_names:
        missing.append("wheels/" + WHEEL_FLAVOR)
    else:
        os.makedirs(wheel_dst)
        for f in wheel_names:
            shutil.copy2(os.path.join(wheel_src, f), os.path.join(wheel_dst, f))
            os.chmod(os.path.join(wheel_dst, f), 0o644)
            n += 1

    if missing:
        print("缺文件：%s" % ", ".join(missing))
        return 2

    # tar.gz：顶层目录名要带版本，解开就是一个文件夹
    tar_path = os.path.join(DIST, name + ".tar.gz")
    if os.path.exists(tar_path):
        os.remove(tar_path)

    def _filter(ti):
        ti.uid = ti.gid = 0
        ti.uname = ti.gname = "root"
        ti.mtime = int(time.time())
        return ti

    with tarfile.open(tar_path, "w:gz", compresslevel=9) as tf:
        tf.add(stage, arcname=name, filter=_filter)

    size = os.path.getsize(tar_path)
    h = hashlib.sha256()
    with open(tar_path, "rb") as f:
        for b in iter(lambda: f.read(1 << 16), b""):
            h.update(b)

    print("版本   %s" % ver)
    print("文件   %d 个" % n)
    print("包     %s" % tar_path)
    print("大小   %s（%d 字节）" % (_human(size), size))
    print("sha256 %s" % h.hexdigest())
    return 0


def _human(n):
    for u in ("B", "KB", "MB", "GB"):
        if n < 1024:
            return ("%d B" % n) if u == "B" else ("%.1f %s" % (n, u))
        n /= 1024.0
    return "%.1f TB" % n


if __name__ == "__main__":
    sys.exit(main())
