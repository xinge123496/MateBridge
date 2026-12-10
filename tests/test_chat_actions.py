from contextlib import closing
import sqlite3
import tempfile
import unittest
import uuid
from pathlib import Path
from unittest.mock import Mock, patch

import chats


class ChatDeletionTest(unittest.TestCase):
    def setUp(self):
        home = tempfile.TemporaryDirectory()
        self.addCleanup(home.cleanup)
        self.db = Path(home.name) / "state_5.sqlite"
        self.tid = str(uuid.uuid4())
        self.title = "Sample chat"
        with closing(sqlite3.connect(self.db)) as db, db:
            db.execute("CREATE TABLE threads(id TEXT PRIMARY KEY)")
            db.execute("INSERT INTO threads VALUES (?)", (self.tid,))
        self.reader = Mock()
        self.row = {"title": self.title}
        self.request = {"op": "deleteChat", "thread": self.tid,
                        "confirmed": True, "expectedTitle": self.title}
        address = patch.object(chats, "HOME", Path(home.name))
        address.start()
        self.addCleanup(address.stop)

    def test_only_current_title_and_explicit_confirmation_allow_delete(self):
        for changes in ({"confirmed": False}, {"confirmed": 1}, {"expectedTitle": None},
                        {"expectedTitle": "Before rename"}):
            with self.subTest(changes=changes), self.assertRaises(ValueError):
                chats.manage_chat(dict(self.request, **changes), self.reader, self.row)
        self.reader.call.assert_not_called()

    def test_hidden_or_still_present_thread_is_never_reported_deleted(self):
        with self.assertRaises(ValueError):
            chats.manage_chat(self.request, self.reader, None)
        self.reader.call.assert_not_called()
        with self.assertRaises(ValueError):
            chats.manage_chat(self.request, self.reader, self.row)

    def test_chat_owned_by_desktop_stays_intact(self):
        self.reader.call.side_effect = RuntimeError("already has an active writer")
        with self.assertRaisesRegex(ValueError, "Mac 正在占用"):
            chats.manage_chat(self.request, self.reader, self.row)
        with closing(sqlite3.connect(self.db)) as db:
            self.assertIsNotNone(db.execute("SELECT 1 FROM threads WHERE id=?", (self.tid,)).fetchone())

    def test_delete_and_retry_only_delete_once(self):
        def delete(method, params):
            self.assertEqual((method, params), ("thread/delete", {"threadId": self.tid}))
            with closing(sqlite3.connect(self.db)) as db, db:
                db.execute("DELETE FROM threads WHERE id=?", (self.tid,))
        self.reader.call.side_effect = delete
        for row in (self.row, None):
            self.assertEqual(chats.manage_chat(self.request, self.reader, row), {"deleted": True})
        self.reader.call.assert_called_once()
