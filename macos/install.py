"""Install the pre-verified distribution for the current macOS login."""
import fcntl
import json
import os
import plistlib
import shutil
import subprocess
import sys
import tarfile
import tempfile
import time
from pathlib import Path

LABEL = "io.github.matebridge.host"
domain = f"gui/{os.getuid()}"
home = Path.home()
base = home / "Library/Application Support/MateBridge"
current = base / "current"
plist = home / "Library/LaunchAgents" / (LABEL + ".plist")
log = home / "Library/Logs/MateBridge-Public.log"

def launch(*args, check=True):
    return subprocess.run(["/bin/launchctl", *args], check=check, capture_output=True, text=True)

def write_atomic(path, data):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as f:
        f.write(data)
    Path(f.name).replace(path)

def point_to(target):
    temp = base / ".next"
    temp.unlink(missing_ok=True)
    temp.symlink_to(target, target_is_directory=True)
    temp.replace(current)

def install(payload, stage, show):
    host = stage / "host"
    shutil.copytree(payload / "host", host)
    py = stage / "python/bin/python3"
    subprocess.run([py,"-I","-m","pip","--isolated","--disable-pip-version-check","install",
                    "--no-index","--no-deps","--no-compile","--no-cache-dir","--require-hashes",
                    "--find-links",payload/"deps","-r",payload/"requirements.lock"],check=True)
    tool_dir = host / "toolchain"
    tool_dir.mkdir()
    with tarfile.open(payload/"deps/cloudflared.tgz") as archive:
        member = archive.getmember("cloudflared")
        if not member.isfile():
            raise ValueError("外网连接程序文件无效")
        with archive.extractfile(member) as src, (tool_dir/"cloudflared").open("wb") as dst:
            shutil.copyfileobj(src,dst)
    (tool_dir/"cloudflared").chmod(0o755)
    subprocess.run([tool_dir/"cloudflared","--version"],check=True)
    subprocess.run([py,"-sE","-c","import bridge, chats, media, controls, documents; from paths import desktop; desktop()"],
                   cwd=host,check=True)
    args = [str(current/"python/bin/python3"),"-sE","-u",str(current/"host/bridge.py")]
    previous = plist.read_bytes() if plist.exists() else None
    if previous and plistlib.loads(previous).get("ProgramArguments") != args:
        raise ValueError("登录服务名称已被其他程序占用")
    was_running = launch("print",domain+"/"+LABEL,check=False)
    if was_running.returncode == 0:
        job_path = next((line.strip()[7:] for line in was_running.stdout.splitlines()
                         if line.strip().startswith("path = ")), "")
        if not job_path or Path(job_path).resolve() != plist.resolve():
            raise ValueError("同名登录服务来自其他安装目录")
    old_target = current.readlink() if current.is_symlink() else None
    plist.parent.mkdir(parents=True,exist_ok=True)
    log.parent.mkdir(parents=True,exist_ok=True)
    config = dict(Label=LABEL,ProgramArguments=args,RunAtLoad=True,KeepAlive=True,ThrottleInterval=10,
                  WorkingDirectory=str(home),EnvironmentVariables={"HOME":str(home),"MATEBRIDGE_DATA_DIR":str(base)},
                  StandardOutPath=str(log),StandardErrorPath=str(log))
    page = base/".pairing/配对.html"
    old_stamp = page.stat().st_mtime_ns if page.exists() else 0
    if was_running.returncode==0:
        launch("bootout",domain+"/"+LABEL)
        for _ in range(40):
            if launch("print",domain+"/"+LABEL,check=False).returncode != 0: break
            time.sleep(0.2)
    try:
        point_to(stage)
        write_atomic(plist,plistlib.dumps(config))
        launch("bootstrap",domain,str(plist))
    except Exception:
        if old_target: point_to(old_target)
        else: current.unlink(missing_ok=True)
        if previous:
            write_atomic(plist,previous)
            if was_running.returncode==0: launch("bootstrap",domain,str(plist),check=False)
        else: plist.unlink(missing_ok=True)
        raise
    shutil.copyfile(payload.parent/"打开配对页.command",base/"打开配对页.command")
    (base/"打开配对页.command").chmod(0o700)
    print("已安装，正在等待配对页面…",flush=True)
    for _ in range(90):
        if page.is_file() and page.stat().st_mtime_ns>old_stamp and page.stat().st_size:
            if show: subprocess.run(["/usr/bin/open",page],check=True)
            print("配对页面已生成。请用安卓 App 扫描第二个二维码。")
            return
        time.sleep(1)
    print(f"后台服务已安装，外网连接仍在重试。可稍后打开配对页。诊断日志位于 {log}。")

if __name__=="__main__":
    payload,stage = map(Path, sys.argv[1:3])
    with (base/"install.lock").open("a") as lock:
        try: fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
        except BlockingIOError: sys.exit("另一个安装程序正在运行")
        install(payload,stage,"--no-open" not in sys.argv[3:])
