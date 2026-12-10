"""Locations for the desktop build, per-user data and the installed Codex app."""
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parent
DATA = Path(os.environ.get("MATEBRIDGE_DATA_DIR") or ROOT)
APPS = (Path("/Applications"), Path.home() / "Applications")

def desktop():
    for base in APPS:
        for name in ("ChatGPT.app", "Codex.app"):
            app = base / name
            for relative in ("codex-cli/bin/codex", "codex"):
                cli = app / "Contents/Resources" / relative
                if cli.is_file() and os.access(cli, os.X_OK):
                    return app, cli
    raise FileNotFoundError("请先安装带有 Codex 的 Mac 桌面 App")
