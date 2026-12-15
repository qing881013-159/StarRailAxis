"""桌面端可选的游戏目标（服务器）。"""

from __future__ import annotations

import os
from dataclasses import dataclass
from pathlib import Path

from . import windows


@dataclass(frozen=True)
class GameTarget:
    id: str
    label: str
    package_name: str
    description: str
    cloud: bool = False
    cloud_url: str = ""


TARGETS: tuple[GameTarget, ...] = (
    GameTarget(
        id="star_rail",
        label="官服",
        package_name="com.miHoYo.hkrpg",
        description="米哈游国服客户端（HoYoPlay / 旧启动器安装的星穹铁道）",
    ),
    GameTarget(
        id="global",
        label="国际服",
        package_name="com.HoYoverse.hkrpgoversea",
        description="HoYoverse 国际服客户端",
    ),
    GameTarget(
        id="bili",
        label="B服",
        package_name="com.miHoYo.hkrpg.bilibili",
        description="哔哩哔哩服务器客户端",
    ),
    GameTarget(
        id="cloud_star_rail",
        label="云·官服",
        package_name="com.miHoYo.cloudgames.hkrpg",
        description="在浏览器中打开云·星穹铁道（仅支持打开网页）",
        cloud=True,
        cloud_url="https://sr.mihoyo.com/cloud/",
    ),
)

DEFAULT_TARGET_ID = "star_rail"


def target_by_id(target_id: str | None) -> GameTarget:
    for target in TARGETS:
        if target.id == target_id:
            return target
    return TARGETS[0]


def target_by_package(package_name: str | None) -> GameTarget | None:
    for target in TARGETS:
        if target.package_name == package_name:
            return target
    return None


def target_index(target_id: str | None) -> int:
    for index, target in enumerate(TARGETS):
        if target.id == target_id:
            return index
    return 0


def common_exe_candidates() -> list[Path]:
    """常见的星铁安装路径，仅作为“自动检测”的候选。"""
    roots = []
    for env in ("ProgramFiles", "ProgramFiles(x86)", "ProgramW6432"):
        value = os.environ.get(env)
        if value:
            roots.append(Path(value))
    if os.environ.get("LOCALAPPDATA"):
        roots.append(Path(os.environ["LOCALAPPDATA"]) / "Programs")
    base = Path.home() / "AppData" / "Local" / "Programs"
    roots.append(base)

    relative = [
        Path("HoYoPlay") / "games" / "Star Rail Game" / "StarRail.exe",
        Path("HoYoPlay") / "games" / "StarRail Game" / "StarRail.exe",
        Path("HoYoPlay") / "games" / "HonkaiStarRail" / "StarRail.exe",
        Path("Star Rail") / "Game" / "StarRail.exe",
        Path("miHoYo Launcher") / "games" / "Star Rail Game" / "StarRail.exe",
        Path("StarRail Game") / "StarRail.exe",
    ]
    candidates: list[Path] = []
    for root in roots:
        for rel in relative:
            candidates.append(root / rel)
    return candidates


def detect_exe_path() -> str:
    """优先从运行中的游戏窗口取 exe，其次扫描常见安装路径。"""
    running = windows.detect_running_game_exe()
    if running:
        return running
    for candidate in common_exe_candidates():
        try:
            if candidate.is_file():
                return str(candidate)
        except OSError:
            continue
    return ""
