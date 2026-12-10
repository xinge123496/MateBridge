"""Export message-linked documents and the relative assets named by an HTML page."""
import base64
import hashlib
import json
import os
import re
import zipfile
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit

from media import LINK, PRIVATE

DOCS=set("html htm pdf doc docx xls xlsx xlsm csv ppt pptx txt md zip json".split())
ASSETS=set("html htm css js mjs json csv png jpg jpeg gif webp ico svg avif woff woff2 ttf otf wasm mp3 wav ogg mp4 webm".split())
CHUNK=384*1024

def references(item):
    body=item.get("text","") if item["type"]=="agentMessage" else "\n".join(c.get("text","") for c in item.get("content",[]) if c.get("type")=="text")
    values=[m[2] or m[3] for m in LINK.finditer(body)]
    values+=re.findall(r"`(/[^`\n]+)`",body)
    for line in body.splitlines():
        candidate=line.strip()
        if candidate.startswith("/") and not any(c in candidate for c in ("\x00","`","[","]")):values.append(candidate)
        if candidate.startswith("## ") and ": /" in candidate:values.append(candidate.split(": ",1)[1])
    if item.get("type")=="userMessage" and "手机附件（请读取以下本地文件）：" in body:
        values+=body.split("手机附件（请读取以下本地文件）：",1)[1].splitlines()
    result=[]
    for value in values:
        path=Path(unquote(value.strip().removeprefix("file://")))
        if path.is_absolute() and path.suffix[1:].lower() in DOCS and not any(x.startswith(".") for x in path.parts) and path not in result:
            result.append(path)
    return result

class Links(HTMLParser):
    def __init__(self):
        super().__init__(); self.urls=[]
    def handle_starttag(self,tag,attrs):
        for k,v in attrs:
            if not v:continue
            if k in ("src","href","poster"):self.urls.append(v)
            if k=="srcset":self.urls.extend(x.strip().split()[0] for x in v.split(",") if x.strip())

def assets(path):
    root=path.parent
    todo=[path];seen=set()
    while todo:
        p=todo.pop()
        if p in seen:continue
        seen.add(p)
        if len(seen)>4096:raise ValueError("网页资源过多")
        yield p
        suffix=p.suffix.lower()
        if suffix not in (".html",".htm",".css",".js",".mjs"):continue
        text=p.read_text(encoding="utf-8-sig",errors="replace")
        urls=[]
        if suffix in (".html",".htm"):
            parser=Links();parser.feed(text);urls+=parser.urls
        # fetch() inside an external script resolves against the document URL.
        fetches=re.findall(r"""\bfetch\(\s*['"]([^'"]+)['"]""",text)
        urls+=re.findall(r"""(?:url\(\s*|@import\s+|\bfrom\s+|\bimport\s*\(?\s*|new\s+URL\(\s*)['"]?([^'"()\s]+)""",text)
        for base,ref in [(p.parent,r) for r in urls]+[(root,r) for r in fetches]:
            if ref.startswith(("/", "#","data:")):continue
            try:u=urlsplit(ref)
            except ValueError:continue
            if u.scheme or u.netloc or not u.path:continue
            child=(base/unquote(u.path)).resolve()
            if (child.is_relative_to(root) and child.suffix[1:].lower() in ASSETS
                    and not any(x.startswith(".") for x in child.relative_to(root).parts) and child.is_file()):
                todo.append(child)

def export(db,tid,req,reader=None):
    row=db.execute("select item_json from thread_items where thread_id=? and item_id=? and item_type in ('userMessage','agentMessage') limit 1",(tid,req.get("item"))).fetchone()
    owner=json.loads(row[0]) if row else None
    if owner is None and reader:
        page=reader.call("thread/turns/list",dict(threadId=tid,limit=4,itemsView="full",cursor=req.get("page")))
        owner=next((item for t in page["data"] for item in t["items"] if item["id"]==req.get("item") and item["type"] in ("userMessage","agentMessage")),None)
    refs=references(owner) if owner else []
    i=req.get("index")
    if type(i)!=int or not 0<=i<len(refs):raise ValueError("消息中没有此文件")
    path=refs[i].resolve()
    if not path.is_file() or any(x.startswith(".") for x in path.parts):raise ValueError("Mac 上找不到此文件")
    offset=req.get("offset",0)
    if type(offset)!=int or offset<0:raise ValueError("无效的下载位置")
    source=path
    if path.suffix.lower() in (".html",".htm"):
        # Cache a bundle per content revision. Derive resources from the page, not the phone.
        cache=PRIVATE/"web-cache";cache.mkdir(exist_ok=True)
        paths=list(assets(path))
        key=hashlib.sha256(str([(str(p),p.stat().st_mtime_ns,p.stat().st_size) for p in paths]).encode()).hexdigest()
        source=cache/(key+".zip")
        if not source.exists():
            tmp=source.with_suffix(".tmp")
            try:
                with zipfile.ZipFile(tmp,"w",zipfile.ZIP_DEFLATED) as z:
                    for p in paths:z.write(p,p.relative_to(path.parent).as_posix())
                tmp.replace(source)
            finally:tmp.unlink(missing_ok=True)
        if not offset:
            import time
            for old in cache.glob("*.zip"):
                if old!=source and old.stat().st_mtime<time.time()-86400:old.unlink(missing_ok=True)
    with source.open("rb") as fp:
        st=os.fstat(fp.fileno());revision=f"{st.st_size}-{st.st_mtime_ns}"
        if offset>st.st_size or (offset and req.get("revision")!=revision):raise ValueError("文件已更新，请重新打开")
        fp.seek(offset);data=fp.read(CHUNK)
    return dict(name=path.name,web=source!=path,size=st.st_size,revision=revision,data=base64.b64encode(data).decode())
