"""运行目录与资源路径。"""

from __future__ import annotations

import os
import sys
from pathlib import Path

APP_NAME = "StarRailAxis"
APP_VERSION = "0.1.0"


def _home_dir() -> Path:
    return Path.home()


def data_dir() -> Path:
    """应用数据目录。

    Windows 默认 %APPDATA%/StarRailAxis，其他系统默认 ~/.config/StarRailAxis。
    可用环境变量 STARRAILAXIS_HOME 覆盖（测试与便携模式用）。
    """
    override = os.environ.get("STARRAILAXIS_HOME")
    if override:
        return Path(override).expanduser()
    if sys.platform.startswith("win"):
        base = os.environ.get("APPDATA") or str(_home_dir())
        return Path(base) / APP_NAME
    base = os.environ.get("XDG_CONFIG_HOME") or str(_home_dir() / ".config")
    return Path(base) / APP_NAME


def user_task_root() -> Path:
    return data_dir() / "user_task"


def templates_dir() -> Path:
    return user_task_root() / "templates"


def resources_dir() -> Path:
    return user_task_root() / "resources"


def settings_path() -> Path:
    return data_dir() / "settings.json"


def cache_dir() -> Path:
    return data_dir() / "cache"


def assets_dir() -> Path:
    return Path(__file__).resolve().parent / "assets"


def ensure_dirs() -> None:
    for path in (
        data_dir(),
        user_task_root(),
        templates_dir(),
        resources_dir(),
        cache_dir(),
    ):
        path.mkdir(parents=True, exist_ok=True)
