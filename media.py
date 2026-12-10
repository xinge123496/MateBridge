"""Resolve pictures from the owning message, never from a client-supplied path."""
import base64
import io
import json
import re
from pathlib import Path
from urllib.parse import unquote
from PIL import Image, ImageOps

LINK = re.compile(r'!?\[([^\]\n]*)\]\((?:<([^>\n]+)>|((?:[^()\n]|\([^()\n]*\))+))\)')
SUFFIXES = {".png", ".jpeg", ".jpg", ".webp", ".gif", ".bmp", ".tif", ".tiff"}
from paths import DATA

PRIVATE = DATA / ".pairing"


def pictures(item):
    sources = []
    def add(label, value, fallback=None):
        if value and all(value != v for _, v, _ in sources):
            sources.append((label, value, fallback))
    kind = item["type"]
    if kind == "imageGeneration" and item.get("status") == "completed":
        add("生成图", item.get("savedPath") or "@result", item.get("result"))
    for part in item.get("content", []):
        if part.get("type") == "localImage": add("参考图", part.get("path"))
        if part.get("type") == "image" and part.get("url","").startswith("data:image/"):
            add("参考图", part["url"])
    text = item.get("text","") if kind=="agentMessage" else "\n".join(c.get("text","") for c in item.get("content",[]) if c.get("type")=="text")
    for match in LINK.finditer(text):
        value = unquote(match[2] or match[3])
        if value.startswith("file://"): value=value[7:]
        if value.startswith("/") and Path(value).suffix.lower() in SUFFIXES:
            add(match[1] or Path(value).name,value)
    return sources


def image(db, tid, req):
    hit = db.execute("SELECT item_json FROM thread_items WHERE thread_id=? AND item_id=? AND item_type IN ('agentMessage','userMessage','imageGeneration') LIMIT 1",
                     (tid,req.get("item"))).fetchone()
    index = req.get("index")
    refs = pictures(json.loads(hit[0])) if hit else []
    if type(index) is not int or not 0 <= index < len(refs):
        raise ValueError("这张图片在消息中不存在")
    _, value, fallback = refs[index]
    source = None
    if value.startswith("/"):
        path = Path(value).resolve()
        if path.is_relative_to(PRIVATE): raise ValueError("无法显示此图片")
        if path.is_file(): source = path
    if source is None:
        encoded = value.split(",",1)[1] if value.startswith("data:image/") and "," in value else fallback
        if not encoded: raise ValueError("Mac 上的原图已移动或删除")
        source = io.BytesIO(base64.b64decode(encoded.split(",")[-1]))
    edge = 2560 if req.get("full") is True else 480
    try:
        with Image.open(source) as im:
            im.draft("RGB",(edge,edge))
            im.thumbnail((edge,edge), Image.Resampling.LANCZOS)
            frame=ImageOps.exif_transpose(im).convert("RGBA")
            result=Image.new("RGB",frame.size,"white")
            result.paste(frame,mask=frame.getchannel("A"))
            out=io.BytesIO()
            result.save(out,"JPEG",quality=91 if edge>480 else 79)
        return {"jpeg":base64.b64encode(out.getvalue()).decode()}
    except (OSError, Image.DecompressionBombError) as e:
        raise ValueError("Mac 未能解码这张图片") from e
