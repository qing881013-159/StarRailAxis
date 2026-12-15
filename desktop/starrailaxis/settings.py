"""应用设置（settings.json）。"""

from __future__ import annotations

import json
import os
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from .paths import settings_path
from .targets import DEFAULT_TARGET_ID, TARGETS, target_by_id

DEFAULT_CLOUD_URL = "https://sr.mihoyo.com/cloud/"

SCREENSHOT_METHODS = {
    "background": "后台截图（FramePool / PrintWindow，推荐）",
    "foreground": "前台截图（DXGI / ScreenDC，需要窗口在最前）",
    "all": "全部尝试（按速度自动选择）",
}

MOUSE_METHODS = {
    "seize": "独占鼠标（Seize，兼容性最好，运行时会占用鼠标）",
    "post_message": "后台消息（PostMessage，不移动鼠标，兼容性有限）",
    "send_message": "后台消息（SendMessage，兼容性有限）",
}


@dataclass
class AppSettings:
    target: str = DEFAULT_TARGET_ID
    game_paths: dict[str, str] = field(default_factory=dict)
    cloud_url: str = DEFAULT_CLOUD_URL
    auto_launch: bool = True
    bring_to_front: bool = True
    launch_timeout: int = 30
    window_keyword: str = ""
    screenshot_method: str = "background"
    mouse_method: str = "seize"
    preview_interval_ms: int = 300

    def game_path(self, target_id: str) -> str:
        return self.game_paths.get(target_id, "")

    def set_game_path(self, target_id: str, path: str) -> None:
        self.game_paths[target_id] = path

    def url_for(self, target_id: str) -> str:
        target = target_by_id(target_id)
        if target.cloud:
            return self.cloud_url or target.cloud_url
        return ""

    def to_dict(self) -> dict[str, Any]:
        return {
            "target": self.target,
            "game_paths": dict(self.game_paths),
            "cloud_url": self.cloud_url,
            "auto_launch": self.auto_launch,
            "bring_to_front": self.bring_to_front,
            "launch_timeout": self.launch_timeout,
            "window_keyword": self.window_keyword,
            "screenshot_method": self.screenshot_method,
            "mouse_method": self.mouse_method,
            "preview_interval_ms": self.preview_interval_ms,
        }

    @classmethod
    def from_dict(cls, raw: dict[str, Any]) -> "AppSettings":
        settings = cls()
        if not isinstance(raw, dict):
            return settings
        if target_by_id(raw.get("target")).id == raw.get("target"):
            settings.target = str(raw["target"])
        paths = raw.get("game_paths")
        if isinstance(paths, dict):
            settings.game_paths = {
                str(key): str(value)
                for key, value in paths.items()
                if isinstance(key, str) and isinstance(value, str)
            }
        if isinstance(raw.get("cloud_url"), str) and raw["cloud_url"].strip():
            settings.cloud_url = raw["cloud_url"].strip()
        for name in ("auto_launch", "bring_to_front"):
            if isinstance(raw.get(name), bool):
                setattr(settings, name, raw[name])
        if isinstance(raw.get("launch_timeout"), (int, float)):
            settings.launch_timeout = min(300, max(5, int(raw["launch_timeout"])))
        if isinstance(raw.get("window_keyword"), str):
            settings.window_keyword = raw["window_keyword"].strip()
        if raw.get("screenshot_method") in SCREENSHOT_METHODS:
            settings.screenshot_method = str(raw["screenshot_method"])
        if raw.get("mouse_method") in MOUSE_METHODS:
            settings.mouse_method = str(raw["mouse_method"])
        if isinstance(raw.get("preview_interval_ms"), (int, float)):
            settings.preview_interval_ms = min(
                2000, max(100, int(raw["preview_interval_ms"]))
            )
        return settings

    def save(self, path: Path | None = None) -> None:
        destination = path or settings_path()
        destination.parent.mkdir(parents=True, exist_ok=True)
        temp = destination.with_suffix(destination.suffix + ".tmp")
        temp.write_text(
            json.dumps(self.to_dict(), ensure_ascii=False, indent=2), encoding="utf-8"
        )
        os.replace(temp, destination)

    @classmethod
    def load(cls, path: Path | None = None) -> "AppSettings":
        source = path or settings_path()
        try:
            raw = json.loads(source.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return cls()
        return cls.from_dict(raw)


__all__ = [
    "AppSettings",
    "DEFAULT_CLOUD_URL",
    "MOUSE_METHODS",
    "SCREENSHOT_METHODS",
    "TARGETS",
]
