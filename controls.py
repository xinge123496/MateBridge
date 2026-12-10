import base64
import hashlib
import json
import os
import re
import subprocess
import uuid
from pathlib import Path

from paths import DATA, ROOT, desktop

FILES=DATA/"手机附件"
LIMIT=128*1024*1024

def target(tid, fid):
    return FILES/str(uuid.UUID(tid))/str(uuid.UUID(fid))

def upload(tid, req):
    folder=target(tid,req["file"])
    name=req["name"]
    if (not name or len(name.encode())>220 or name!=Path(name).name or name.startswith(".")
            or any(ord(c)<32 for c in name)):
        raise ValueError("文件名无效")
    folder.mkdir(parents=True,exist_ok=True,mode=0o700)
    dest=folder/name
    meta=folder/".name"
    if meta.exists() and meta.read_text()!=name:raise ValueError("附件标识冲突")
    meta.write_text(name)
    data=base64.b64decode(req["data"],validate=True)
    offset=req["offset"]
    if not isinstance(offset,int) or offset<0 or offset+len(data)>LIMIT:raise ValueError("单个附件上限为 128 MB")
    part=folder/".partial"
    current=dest if dest.is_file() else part
    with current.open("a+b") as fp:
        size=fp.tell()
        if offset==size and not dest.exists():fp.write(data)
        elif offset+len(data)<=size:
            fp.seek(offset)
            if fp.read(len(data))!=data:raise ValueError("附件内容冲突")
        else:raise ValueError("附件位置不一致，请重新选择")
    if req.get("end"):
        if current.stat().st_size!=offset+len(data):raise ValueError("附件不完整")
        with current.open("rb") as fp:
            if hashlib.file_digest(fp,"sha256").hexdigest()!=req["sha"]:raise ValueError("附件校验失败")
        if current==part:part.replace(dest)
    return {"offset":offset+len(data)}

def inputs(tid,req):
    paths=[]
    for fid in req.get("files",[]):
        folder=target(tid,fid)
        if not (folder/".name").exists():raise ValueError("附件未上传")
        p=folder/(folder/".name").read_text()
        if not p.is_file():raise ValueError("附件上传未完成")
        paths.append(p)
    text=req["text"].strip()
    if paths:text+="\n\n手机附件（请读取以下本地文件）：\n"+"\n".join(str(p) for p in paths)
    result=[dict(type="text",text=text,text_elements=[])]
    result.extend(dict(type="localImage",path=str(p)) for p in paths if p.suffix.lower() in {".png",".jpg",".jpeg",".webp",".gif"})
    return result

def models(reader,provider):
    found=[];cursor=None
    while True:
        response=reader.call("model/list",dict(modelProvider=provider,cursor=cursor))
        for m in response["data"]:
            found.append(dict(id=m["model"],name=m["displayName"],efforts=[e["reasoningEffort"] for e in m["supportedReasoningEfforts"]],
                              default=m["defaultReasoningEffort"],tiers=["default"]+[t["id"] for t in m["serviceTiers"] if t["id"]!="default"]))
        cursor=response.get("nextCursor")
        if not cursor:return found

def configure(reader,row,req):
    model=req["model"];effort=req["effort"];tier=req["tier"]
    entry=next((m for m in models(reader,row["model_provider"]) if m["id"]==model),None)
    if not entry or effort not in entry["efforts"] or tier not in entry["tiers"]:raise ValueError("模型不支持此组合")
    tid=row["id"]
    params=dict(threadId=tid,model=model,effort=effort,serviceTier=None if tier=="default" else tier)
    try:
        reader.call("thread/resume",dict(threadId=tid,excludeTurns=True))
    except RuntimeError as e:
        if "active writer" not in str(e):raise
        # Bring the requested desktop window forward before starting the signed helper.
        subprocess.run(["open","-a",str(desktop()[0]),"codex://threads/"+tid],
                       check=True,timeout=8)
        import time
        time.sleep(0.6)
        import tempfile
        with tempfile.TemporaryDirectory() as scratch:
            output=Path(scratch)/"result"
            error=Path(scratch)/"error"
            subprocess.run(["/usr/bin/open","-W","-n","-g","-a",str(ROOT/"Mac 对话模型设置.app"),
                            "--stdout",str(output),"--stderr",str(error),"--args",tid,row["title"],model,effort,tier],
                           check=True,timeout=48)
            if not output.exists() or output.read_text().strip()!="confirmed":
                raise ValueError((error.read_text().strip()[-250:] if error.exists() else "") or "Mac 未确认设置")
    else:
        try:
            reader.call("thread/settings/update",params)
            saved=reader.call("thread/resume",dict(threadId=tid,excludeTurns=True))
            if saved.get("model")!=model or saved.get("reasoningEffort")!=effort or (saved.get("serviceTier") or "default")!=tier:
                raise ValueError("Mac 未确认全部设置")
        finally:reader.call("thread/unsubscribe",{"threadId":tid})
    return {"model":model,"effort":effort,"tier":tier}
