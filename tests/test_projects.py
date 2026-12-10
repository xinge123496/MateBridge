import json
from pathlib import Path
import sqlite3
import tempfile
import unittest
from unittest.mock import patch

import chats


class DesktopProjectsTest(unittest.TestCase):
    def test_shared_roots_and_desktop_assignments(self):
        with tempfile.TemporaryDirectory() as home, sqlite3.connect(":memory:") as db:
            db.executescript("""
                CREATE TABLE projects(id TEXT);
                INSERT INTO projects VALUES ('first'), ('second'), ('third');
                CREATE TABLE project_roots(project_id TEXT,path TEXT,position INTEGER);
                INSERT INTO project_roots VALUES
                    ('first','/work/a',0),('first','/work/b',1),
                    ('second','/work/b',0),('second','/work/c',1),
                    ('third','/work/c',0);
            """)
            state = {
                "app-server-project-id-by-legacy-project-id-by-host": {"local:"+home: {"earlier":"second"}},
                "thread-project-assignments": {"moved": {"projectKind":"local","projectId":"earlier"}},
                "projectless-thread-ids":["removed"],
            }
            (Path(home)/".codex-global-state.json").write_text(json.dumps(state))
            rows = [{"id":str(i),"cwd":"/work/b","project_id":None} for i in range(6)]
            rows.extend([
                {"id":"moved","cwd":"/work/a","project_id":None},
                {"id":"removed","cwd":"/work/a","project_id":None},
                {"id":"explicit","cwd":"/work/a","project_id":"third"},
                {"id":"sibling","cwd":"/work/aa","project_id":None},
                {"id":"child","cwd":"/work/c/sub","project_id":None},
            ])
            with patch.object(chats,"HOME",Path(home)):
                chats.desktop_memberships(db,rows)
            self.assertEqual([r["project_id"] for r in rows],["second"]*7+[None,"third",None,"third"])

    def test_empty_install_lists_projects_before_history_is_created(self):
        db = sqlite3.connect(":memory:")
        db.row_factory = sqlite3.Row
        db.execute("CREATE TABLE projects(id TEXT, name TEXT, position INTEGER)")
        db.execute("INSERT INTO projects VALUES('first','Project',0)")
        def open_state(name):
            self.assertEqual(name,"state_5.sqlite")
            return db
        with patch.object(chats,"catalog",return_value={}), patch.object(chats,"connect",open_state):
            result=chats.handle({"op":"sync"},None)
        self.assertEqual(result["chats"],[])
        self.assertEqual(result["projects"],[{"id":"first","name":"Project"}])
