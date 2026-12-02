# -*- mode: python ; coding: utf-8 -*-
#
# Windows 单文件 exe 打包配置（32 位 Python）。
#
# 路径全部按 spec 自身位置推算，不写死任何人的机器：
#   _build/Link2PC.spec  ->  SPECPATH = <仓库>/_build  ->  ROOT = <仓库>
#
# 注意：spec 里没有 __file__，也不能用 os.getcwd()（PyInstaller 会把 cwd 换掉）。
# 只有 SPECPATH / SPEC 这两个全局变量是可靠的 —— 与 Link2PC-mac.spec 用同一套写法。
#
import os
import sys

from PyInstaller.utils.hooks import collect_all

SPEC_DIR = os.path.abspath(SPECPATH)
ROOT = os.path.abspath(os.path.join(SPEC_DIR, os.pardir))
MAIN = os.path.join(ROOT, "link2pc_gui.py")
ICON = os.path.join(ROOT, "app.ico")

if not os.path.isfile(MAIN):
    raise SystemExit(
        "找不到入口文件 %s\n"
        "这个 spec 必须放在仓库的 _build/ 下，且与 link2pc_gui.py 同级目录。"
        % MAIN)
if not os.path.isfile(ICON):
    raise SystemExit("找不到图标 %s" % ICON)

datas = []
binaries = []
hiddenimports = []
tmp_ret = collect_all('tkinterdnd2')
datas += tmp_ret[0]; binaries += tmp_ret[1]; hiddenimports += tmp_ret[2]

# qrcode 和托盘/网页模块是在 try/except 里按需 import 的，
# 静态分析不一定能追到；它们缺了不会崩，但功能会静默消失，所以显式声明。
# cryptography 的 openssl 后端有一批模块是运行时按名导入的，静态分析追不全。
# 少了它们在 exe 里不一定立刻崩，但用到证书相关路径时会 ImportError，
# 而且这类崩溃只在打包后才出现、源码跑的时候一切正常 —— 很难查。
hiddenimports += ['cryptography.hazmat.backends.openssl.x509',
                  'cryptography.hazmat.backends.openssl.decode_asn1',
                  'cryptography.hazmat.backends.openssl.encode_asn1']

hiddenimports += ['qrcode', 'qrcode.constants', 'qrcode.util',
                  'link2pc_tray', 'link2pc_web', 'link2pc_cli',
                  'link2pc_chat', 'link2pc_chatwin',
                  'link2pc_i18n', 'link2pc_core', 'link2pc_history',
                  'link2pc_paths', 'link2pc_platform', 'link2pc_deps',
                  'link2pc_sync',
                  'link2pc_diag',
                  'netcheck_core', 'netcheck_rules', 'netcheck_scan',
                  'netcheck_report']

# conda 版 cryptography 把 OpenSSL 放在 <prefix>/Library/bin，
# PyInstaller 的 hook 只靠 PATH 找得到 —— 换机器或加 --clean 时容易漏，
# 漏了就是启动即报 "DLL load failed while importing _openssl"。
# 这里显式带上，不依赖环境变量。
for _d in (os.path.join(sys.prefix, "Library", "bin"),
           os.path.join(sys.prefix, "DLLs")):
    for _f in ("libcrypto-1_1.dll", "libssl-1_1.dll",
               "libcrypto-3.dll", "libssl-3.dll"):
        _p = os.path.join(_d, _f)
        if os.path.exists(_p):
            binaries.append((_p, "."))


a = Analysis(
    [MAIN],
    pathex=[ROOT],
    binaries=binaries,
    datas=datas,
    hiddenimports=hiddenimports,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    # v1.7.6：显式排除 pywin32。
    # 程序一行 win32com 都没写，但 conda 环境里装了 pywin32，
    # PyInstaller 的钩子顺着 ctypes 把它整包拖了进来 ——
    # 结果 exe 从 13.8 MB 涨到 17.0 MB，还多出 Pythonwin\mfc140u.dll
    # 这种跟本程序毫无关系的东西（MFC 的 COM 组件，正是杀软爱看的）。
    # Python 标准库和本程序都不需要它，直接排掉。
    excludes=['win32com', 'pythoncom', 'pywintypes', 'pywin32',
              'win32ui', 'pywin', 'win32api',
              'win32con', 'win32gui', 'win32process', 'winerror',
              # v2.1.2：这些是构建期工具，运行时一行都不 import。
              # 即使干净 venv，钩子也会把 setuptools(1.04 MB)、
              # pkg_resources(437 KB)、packaging、distutils、pydoc 拖进 PYZ，
              # 多出约 2.2 MB 解压体积。源码里一个都没引用，排掉。
              'setuptools', 'pkg_resources', 'distutils', 'packaging',
              'pefile', 'PyInstaller', 'pydoc', 'pydoc_data',
              'doctest', 'unittest', 'lib2to3', 'xmlrpc'],
    noarchive=False,
    optimize=0,
)
pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    a.binaries,
    a.datas,
    [],
    name='LanSplice',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    upx_exclude=[],
    runtime_tmpdir=None,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=[ICON],
)
