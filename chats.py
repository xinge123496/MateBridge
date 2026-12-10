"""Read the desktop's local chat catalog and indexed message history."""
import controls
import documents
import media
import fcntl
import hashlib
import json
import sqlite3
import subprocess
import time
import uuid
from contextlib import closing
from pathlib import Path

from paths import DATA

HOME = Path.home() / ".codex"



def connect(name):
    db = sqlite3.connect((HOME / name).as_uri() + "?mode=ro", uri=True, timeout=3)
    db.row_factory = sqlite3.Row
    return db


def desktop_memberships(db, rows):
    try:
        state = json.loads((HOME / ".codex-global-state.json").read_text())
    except FileNotFoundError:
        state = {}
    local_projects = state.get("local-projects", {})
    aliases = state.get("app-server-project-id-by-legacy-project-id-by-host", {}).get("local:" + str(HOME), {})
    assignments = state.get("thread-project-assignments", {})
    unassigned = set(state.get("projectless-thread-ids", []))
    hosts = state.get("thread-project-membership-host-ids", {})
    known = {r[0] for r in db.execute("SELECT id FROM projects")}
    roots = []
    for project_id, path, position in db.execute("SELECT project_id,path,position FROM project_roots"):
        roots.append((project_id, path.rstrip("/") or "/", position == 0))
    for row in rows:
        tid = row["id"]
        if row["project_id"] in known:
            continue
        if tid in unassigned or hosts.get(tid, "local") != "local":
            row["project_id"] = None
            continue
        if tid in assignments:
            assignment = assignments[tid]
            legacy = assignment.get("projectId")
            project_id = aliases.get(legacy, legacy)
            if project_id not in known and legacy in local_projects:
                paths = local_projects[legacy].get("rootPaths", [])
                matches = {pid for pid, path, primary in roots if primary and path in paths}
                project_id = matches.pop() if len(matches) == 1 else None
            row["project_id"] = project_id if assignment.get("projectKind") == "local" and project_id in known else None
            continue
        # A project may also reference another project's working directory.
        # An equal-length match belongs to the project whose primary root it is.
        cwd = row["cwd"] or ""
        matches = [(len(path), primary, pid) for pid, path, primary in roots
                   if cwd == path or cwd.startswith(path.rstrip("/") + "/")]
        if matches:
            rank = max((length, primary) for length, primary, _ in matches)
            winners = {pid for length, primary, pid in matches if (length, primary) == rank}
            row["project_id"] = winners.pop() if len(winners) == 1 else None


def catalog(with_projects=True):
    with closing(connect("state_5.sqlite")) as db:
        rows = [dict(r) for r in db.execute("""
            SELECT t.id, coalesce(nullif(t.name,''),nullif(t.title,''),t.preview,'') AS title,
                   t.is_pinned OR coalesce(s.name='Pinned',0) AS pinned, t.history_mode,
                   t.section_position,t.updated_at_ms,t.preview,t.model,t.reasoning_effort,t.model_provider,
                   t.project_id,t.cwd
            FROM threads t LEFT JOIN thread_sections s ON s.id=t.thread_section_id
            WHERE t.archived=0 AND t.source NOT LIKE '{%' AND t.attached_thread_parent_id IS NULL
            ORDER BY pinned DESC, CASE WHEN s.name='Pinned' THEN t.section_position END,
                     t.updated_at_ms DESC, t.id
        """)]
        if with_projects:
            desktop_memberships(db, rows)
    return {r["id"]: r for r in rows}


def message(item):
    refs = media.pictures(item)
    body = item.get("text","")
    if item["type"] == "userMessage":
        body = "\n".join(c.get("text","") for c in item["content"] if c["type"]=="text")
    elif item["type"]=="imageGeneration":
        if not refs: return None
    elif item["type"]!="agentMessage" or item.get("phase")=="commentary":
        return None
    return {"id":item["id"], "text":body, "role":"你" if item["type"]=="userMessage" else "Codex",
            "images":[label for label,_,_ in refs], "files":[p.name for p in documents.references(item)]}


def summary(db, row):
    hit = db.execute("""
        SELECT i.item_id,coalesce(i.completed_at_ms,t.completed_at*1000,i.created_at_ms) reply_ms, substr(json_extract(i.item_json,'$.text'),1,180) AS body
        FROM thread_turns t JOIN thread_items i
          ON i.thread_id=t.thread_id AND i.turn_id=t.turn_id AND i.item_id=t.final_agent_item_id
        WHERE t.thread_id=? AND t.final_agent_item_id IS NOT NULL
        ORDER BY t.rollout_ordinal DESC LIMIT 1
    """, (row["id"],)).fetchone()
    return dict(id=row["id"], title=row["title"][:100] or "未命名聊天", pinned=bool(row["pinned"]),
                updated=row["updated_at_ms"], replied=hit["reply_ms"] if hit else 0, project=row["project_id"] or "", model=row["model"] or "",effort=row["reasoning_effort"] or "", preview=hit["body"] if hit else "", last=hit["item_id"] if hit else "")


def history(db, row, cursor, reader):
    tid = row["id"]
    if row["history_mode"] != "paginated":
        page = reader.call("thread/turns/list", dict(threadId=tid,limit=4,itemsView="full",cursor=cursor))
        messages = [m for t in reversed(page["data"]) for i in t["items"] if (m := message(i))]
        for m in messages:m["filePage"]=cursor
        return dict(messages=messages,cursor=page.get("nextCursor"))
    bound = int(cursor) if cursor else 2**63-1
    items = db.execute("""
        SELECT rollout_ordinal, CASE WHEN item_type='imageGeneration' THEN json_remove(item_json,'$.result') ELSE item_json END AS item_json FROM thread_items WHERE thread_id=? AND rollout_ordinal<?
          AND (item_type='userMessage' OR (item_type='imageGeneration' AND json_extract(item_json,'$.status')='completed') OR (item_type='agentMessage' AND
               coalesce(json_extract(item_json,'$.phase'),'')!='commentary'))
        ORDER BY rollout_ordinal DESC LIMIT 13
    """, (tid,bound)).fetchall()
    return dict(messages=[message(json.loads(i["item_json"])) for i in reversed(items[:12])],
                cursor=str(items[11]["rollout_ordinal"]) if len(items)>12 else None)


def quota(reader):
    result = reader.call("account/rateLimits/read", {"excludeResetCreditDetails": True})
    buckets = result.get("rateLimitsByLimitId") or {"codex": result["rateLimits"]}
    windows = []
    for key, bucket in sorted(buckets.items(), key=lambda entry: entry[0] != "codex"):
        for kind in ("primary", "secondary"):
            window = bucket.get(kind)
            if window is None:
                continue
            used = window.get("usedPercent")
            windows.append(dict(bucket=bucket.get("limitName") or ("" if key == "codex" else key),
                                minutes=window.get("windowDurationMins"), reset=window.get("resetsAt"),
                                remaining=None if used is None else max(0, min(100, 100-used))))
    return {"windows": windows, "asOf": int(time.time())}


def create(req, reader):
    rid = str(uuid.UUID(req["id"]))
    project = req["project"]
    text = req["text"].strip()
    if len(text)>8000 or (not text and not req.get("files")):
        raise ValueError("请输入消息或添加附件")
    # The first message owns its staged files even if the network retries the request.
    parts = controls.inputs(rid, req)
    digest = hashlib.sha256(json.dumps([project, text, req.get("files", [])]).encode()).hexdigest()
    source = "matebridge-" + rid
    with reader.temporary_session() as preparer, closing(sqlite3.connect(DATA / ".pairing" / "outbox.sqlite")) as out:
        out.execute("CREATE TABLE IF NOT EXISTS created(id TEXT PRIMARY KEY, digest TEXT, thread TEXT)")
        record = out.execute("SELECT digest,thread FROM created WHERE id=?", (rid,)).fetchone()
        if record and record[0] != digest:
            raise ValueError("新聊天的请求编号冲突")
        if not record:
            out.execute("INSERT INTO created VALUES(?,?,NULL)", (rid,digest))
            out.commit()
        tid = record[1] if record else None
        if not tid:
            with closing(connect("state_5.sqlite")) as state:
                # Recover a committed desktop thread even after a bridge restart.
                found = state.execute("SELECT id FROM threads WHERE thread_source=?", (source,)).fetchone()
                if found:
                    tid = found[0]
                elif project:
                    roots = state.execute("SELECT path FROM project_roots WHERE project_id=? ORDER BY position", (project,))
                    cwd = next((Path(r[0]) for r in roots if Path(r[0]).is_dir()), None)
                    if cwd is None:
                        raise ValueError("该项目没有可用目录，请重新选择项目")
                else:
                    cwd = Path.home() / "Library" / "Application Support" / "MateBridge" / "Chats" / rid
                    cwd.mkdir(mode=0o700, parents=True, exist_ok=True)
            if not tid:
                started = preparer.call("thread/start", dict(cwd=str(cwd), projectId=project or None,
                                      historyMode="paginated", ephemeral=False, threadSource=source))
                tid = started["thread"]["id"]
            out.execute("UPDATE created SET thread=? WHERE id=?", (tid,rid))
            out.commit()
        out.execute("CREATE TABLE IF NOT EXISTS prepared(id TEXT PRIMARY KEY)")
        if not out.execute("SELECT 1 FROM prepared WHERE id=?", (rid,)).fetchone():
            # Materialize the rollout before desktop opens it. Blank rollouts can
            # otherwise lose the assignment when another app-server resumes them.
            title = text.splitlines()[0][:48] if text else "附件聊天"
            preparer.call("thread/name/set", {"threadId":tid, "name":title})
            updated = preparer.call("thread/metadata/update", {"threadId":tid, "projectId":project})
            if (updated["thread"].get("projectId") or "") != project:
                raise ValueError("Mac 尚未确认项目归属，请重试")
            out.execute("INSERT INTO prepared VALUES(?)", (rid,))
            out.commit()
    deliver({"id":tid}, req, reader, parts, wait_for_desktop=True)
    return {"thread":tid,"accepted":True}


def wait_for_desktop_writer(tid):
    lock = HOME / "thread-writer-locks" / (tid + ".lock")
    deadline = time.monotonic() + 7
    while time.monotonic() < deadline:
        try:
            with lock.open("rb") as stream:
                try:
                    fcntl.flock(stream, fcntl.LOCK_SH | fcntl.LOCK_NB)
                except BlockingIOError:
                    return
        except FileNotFoundError:
            pass
        time.sleep(0.1)
    # Return a retryable error so the phone reuses the same request and thread.
    raise TimeoutError("等待桌面接手新聊天超时")


def deliver(row, req, reader, parts=None, wait_for_desktop=False):
    tid, text, rid = row["id"], req["text"].strip(), str(uuid.UUID(req["id"]))
    if len(text)>8000 or (not text and not req.get("files")):
        raise ValueError("请输入 1 至 8000 字")
    digest = hashlib.sha256((tid+"\0"+text+(":"+json.dumps(req["files"]) if req.get("files") else "")).encode()).hexdigest()
    if parts is None: parts=controls.inputs(tid,req)
    with closing(sqlite3.connect(DATA / ".pairing" / "outbox.sqlite")) as db:
        db.execute("CREATE TABLE IF NOT EXISTS sent(id TEXT PRIMARY KEY, digest TEXT, state TEXT)")
        existing = db.execute("SELECT digest,state FROM sent WHERE id=?", (rid,)).fetchone()
        if existing:
            if existing[0] != digest: raise ValueError("请求编号冲突")
            if existing[1] == "sent": return {"accepted":True}
            with closing(connect("thread_history_1.sqlite")) as history_db:
                seen = history_db.execute("SELECT 1 FROM thread_items WHERE thread_id=? AND item_type='userMessage' AND json_extract(item_json,'$.clientId')=? LIMIT 1", (tid,rid)).fetchone()
            queued = reader.call("thread/queue/list", {"threadId":tid})["data"]
            if seen or any(q["clientUserMessageId"] == rid for q in queued):
                db.execute("UPDATE sent SET state='sent' WHERE id=?", (rid,)); db.commit()
                return {"accepted":True}
            # An in-flight submission may not have reached the index yet. A retry
            # uses the same client id so desktop can deduplicate it.
        else:
            db.execute("INSERT INTO sent VALUES(?,?,'sending')",(rid,digest))
            db.commit()
        # Open the selected desktop conversation so its queue has a consumer.
        subprocess.run(["open","-g","codex://threads/"+tid],check=True,timeout=8)
        if wait_for_desktop:
            wait_for_desktop_writer(tid)
        reader.call("thread/queue/add",dict(threadId=tid,clientUserMessageId=rid,input=parts))
        db.execute("UPDATE sent SET state='sent' WHERE id=?",(rid,)); db.commit()
    return {"accepted":True}


def conditional(req, payload):
    version = hashlib.sha256(json.dumps(payload, ensure_ascii=False).encode()).hexdigest()
    if req.get("version") == version:
        return {"unchanged":True}
    return dict(payload,version=version)


def manage_chat(req, reader, row):
    tid = str(uuid.UUID(req["thread"]))
    if req["op"] == "setPinned":
        wanted = req.get("pinned")
        if type(wanted) is not bool or not row:
            raise ValueError("聊天或置顶选项已失效，请刷新")
        if bool(row["pinned"]) != wanted:
            section_id = None
            if wanted:
                with closing(connect("state_5.sqlite")) as state:
                    section = state.execute("SELECT id FROM thread_sections WHERE name='Pinned' ORDER BY id LIMIT 1").fetchone()
                section_id = section[0] if section else reader.call("threadSection/create", {"name":"Pinned"})["section"]["id"]
            reader.call("thread/section/move", {"threadId":tid, "sectionId":section_id})
        saved = catalog(with_projects=False).get(tid)
        if not saved or bool(saved["pinned"]) != wanted:
            raise ValueError("Mac 未确认置顶状态，请刷新")
        return {"pinned":wanted}

    if req.get("confirmed") is not True or not isinstance(req.get("expectedTitle"), str):
        raise ValueError("请先确认要永久删除的聊天")
    if row:
        if req["expectedTitle"] != (row["title"][:100] or "未命名聊天"):
            raise ValueError("聊天标题已改变，请刷新后重新确认")
        try:
            reader.call("thread/delete", {"threadId":tid})
        except RuntimeError as error:
            if "active writer" in str(error):
                raise ValueError("Mac 正在占用这条聊天。请等回复结束，关闭 Mac 中的这条聊天，再左滑删除。") from error
            raise ValueError("Mac 未能删除聊天，请刷新后重试") from error
    # Also handles retries after a successful delete with a lost response.
    with closing(connect("state_5.sqlite")) as state:
        if state.execute("SELECT 1 FROM threads WHERE id=?", (tid,)).fetchone():
            raise ValueError("Mac 上仍有这条聊天，请刷新后重试")
    return {"deleted":True}


def handle(req, reader):
    op = req.get("op")
    if op == "quota": return quota(reader)
    if op == "create": return create(req, reader)
    if op == "uploadDraft": return controls.upload(str(uuid.UUID(req["draft"])), req)
    rows = catalog(with_projects=(op == "sync"))
    if op in ("setPinned", "deleteChat"):
        return manage_chat(req, reader, rows.get(req.get("thread")))
    if op == "sync":
        with closing(connect("state_5.sqlite")) as state:
            projects = [dict(r) for r in state.execute("SELECT id,name FROM projects ORDER BY position,id")]
        items = []
        if rows:
            with closing(connect("thread_history_1.sqlite")) as history_db:
                items = [summary(history_db, row) for row in rows.values()]
        return conditional(req, {"chats":items, "projects":projects})
    with closing(connect("thread_history_1.sqlite")) as db:
        row = rows.get(req.get("thread"))
        if not row: raise ValueError("请从列表选择当前可用的聊天")
        if op == "file": return documents.export(db,row["id"],req,reader if row["history_mode"]!="paginated" else None)
        if op == "image": return media.image(db,row["id"],req)
        if op == "history":
            page=history(db,row,req.get("cursor"),reader)
            turn=db.execute("select turn_id,status from thread_turns where thread_id=? order by rollout_ordinal desc limit 1",(row["id"],)).fetchone()
            live=""
            if turn and turn["status"]=="inProgress":
                last=db.execute("select item_type,completed_at_ms from thread_items where thread_id=? and turn_id=? order by rollout_ordinal desc limit 1",(row["id"],turn["turn_id"])).fetchone()
                live="处理中"
                if last and last["item_type"]=="reasoning" and not last["completed_at_ms"]:live="正在思考"
                elif last and last["item_type"] in ("commandExecution","mcpToolCall","dynamicToolCall","webSearch") and not last["completed_at_ms"]:live="正在使用工具"
            page.update(activity=live,model=row["model"] or "",effort=row["reasoning_effort"] or "")
            return conditional(req,page)
        if op=="models":return {"models":controls.models(reader,row["model_provider"])}
        if op=="configure":return controls.configure(reader,row,req)
        if op=="upload":return controls.upload(row["id"],req)
        if op == "send": return deliver(row,req,reader)
        raise ValueError("请安装新版 Mac 对话")
