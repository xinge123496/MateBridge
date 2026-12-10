"""Assemble the Apple Silicon offline distribution from an allowlist."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

repo = Path(__file__).resolve().parents[1]
mac = repo / "macos"
VERSION = "0.7.0"
HOST_FILES = ("bridge.py","chats.py","controls.py","documents.py","media.py","paths.py")

def digest(path):
    with path.open("rb") as f: return hashlib.file_digest(f,"sha256").hexdigest()

def build(apk, cache, output):
    deps = json.loads((mac/"dependencies.json").read_text())
    cache.mkdir(parents=True,exist_ok=True)
    output.mkdir(parents=True,exist_ok=True)
    with tempfile.TemporaryDirectory() as scratch:
        top = Path(scratch)/"MateBridge"
        payload = top/"支持文件"
        host = payload/"host"
        helper = host/"Mac 对话模型设置.app"
        exe = helper/"Contents/MacOS/ModelPicker"
        exe.parent.mkdir(parents=True)
        artifacts = payload/"deps"
        artifacts.mkdir()
        for name in HOST_FILES: shutil.copyfile(repo/name,host/name)
        shutil.copyfile(apk,host/"Mac对话.apk")
        shutil.copyfile(mac/"ModelPicker-Info.plist",helper/"Contents/Info.plist")
        subprocess.run(["swiftc","-O","-target","arm64-apple-macos13.0","-module-name","ModelPicker",
                        "-file-prefix-map",str(repo)+"=.","-debug-prefix-map",str(repo)+"=.",
                        "ModelPicker.swift","-o",str(exe)],cwd=repo,check=True)
        subprocess.run(["codesign","--force","--sign","-","--timestamp=none",helper],check=True)
        subprocess.run(["codesign","--verify","--strict",helper],check=True)
        requirements=[]
        for d in deps:
            n,sha=d["name"],d["sha256"]
            local=cache/n
            if not local.is_file() or digest(local)!=sha:
                subprocess.run(["curl","-fLsS","--retry","2",d["url"],"-o",str(local)],check=True)
            if digest(local)!=sha:raise ValueError(f"依赖校验失败 {n}")
            shutil.copyfile(local,artifacts/n)
            if n.endswith(".whl"):
                name,version=n.split("-")[:2]
                requirements.append(f"{name}=={version} --hash=sha256:{sha}")
        (payload/"requirements.lock").write_text("\n".join(requirements)+"\n")
        shutil.copyfile(mac/"install.py",payload/"install.py")
        shutil.copyfile(mac/"dependencies.json",payload/"dependencies.json")
        shutil.copytree(repo/"third-party",payload/"third-party")
        shutil.copyfile(repo/"README.md",top/"使用说明.md")
        for name in ("安装并启动.command","打开配对页.command"):
            shutil.copyfile(mac/name,top/name);(top/name).chmod(0o755)
        members=sorted(p for p in payload.rglob("*") if p.is_file())
        (payload/"SHA256SUMS").write_text("".join(f"{digest(p)}  {p.relative_to(payload)}\n" for p in members))
        dest=output/f"MateBridge-Mac-AppleSilicon-{VERSION}.zip"
        with zipfile.ZipFile(dest.with_suffix(".tmp"),"w",compression=zipfile.ZIP_DEFLATED,compresslevel=4) as z:
            for p in sorted(top.rglob("*")):
                if p.is_file():z.write(p,p.relative_to(top.parent))
        dest.with_suffix(".tmp").replace(dest)
        print(dest.name,digest(dest))

if __name__=="__main__":
    parser=argparse.ArgumentParser();parser.add_argument("--apk",type=Path,default=repo/"dist/MateBridge-Android-0.7.0.apk")
    parser.add_argument("--cache",type=Path,default=repo/"dist/cache")
    parser.add_argument("--out",type=Path,default=repo/"dist")
    args=parser.parse_args();build(args.apk,args.cache,args.out)
