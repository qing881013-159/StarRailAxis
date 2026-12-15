"""任务数据模型。

字段名与 Android 版 StarRailAxis 的 user_task/data.json 保持兼容，
额外增加了桌面端需要的 server / width / height 字段（旧版会忽略未知字段）。
"""

from __future__ import annotations

import time
import uuid
from dataclasses import dataclass, field
from typing import Any

STEP_CLICK_TEMPLATE = "CLICK_TEMPLATE"
STEP_WAIT = "WAIT"
STEP_SWIPE = "SWIPE"
STEP_TYPES = (STEP_CLICK_TEMPLATE, STEP_WAIT, STEP_SWIPE)

DEFAULT_PACKAGE = "com.miHoYo.hkrpg"
DEFAULT_SERVER = "star_rail"


def new_id() -> str:
    return str(uuid.uuid4())


def now_ms() -> int:
    return int(time.time() * 1000)


def _as_float(value: Any, default: float) -> float:
    try:
        return float(value)
    except (TypeError, ValueError):
        return default


def _as_int(value: Any, default: int) -> int:
    try:
        return int(value)
    except (TypeError, ValueError):
        return default


@dataclass
class UserStep:
    id: str = field(default_factory=new_id)
    # 类型：CLICK_TEMPLATE / WAIT / SWIPE
    type: str = STEP_CLICK_TEMPLATE
    template_id: str | None = None
    threshold: float = 0.8
    wait_ms: int = 1000
    # 录制滑动：0..1 归一化坐标，运行时按当前窗口截图分辨率换算
    from_x: float = 0.0
    from_y: float = 0.0
    to_x: float = 0.0
    to_y: float = 0.0
    duration_ms: int = 300
    label: str = ""

    def to_dict(self) -> dict[str, Any]:
        data: dict[str, Any] = {
            "id": self.id,
            "type": self.type,
            "threshold": self.threshold,
            "waitMs": self.wait_ms,
            "fromX": self.from_x,
            "fromY": self.from_y,
            "toX": self.to_x,
            "toY": self.to_y,
            "durationMs": self.duration_ms,
            "label": self.label,
        }
        if self.template_id is not None:
            data["templateId"] = self.template_id
        return data

    @classmethod
    def from_dict(cls, raw: dict[str, Any]) -> "UserStep":
        step_type = str(raw.get("type") or STEP_CLICK_TEMPLATE)
        if step_type not in STEP_TYPES:
            step_type = STEP_CLICK_TEMPLATE
        template_id = raw.get("templateId")
        return cls(
            id=str(raw.get("id") or new_id()),
            type=step_type,
            template_id=str(template_id) if template_id else None,
            threshold=_as_float(raw.get("threshold"), 0.8),
            wait_ms=max(0, _as_int(raw.get("waitMs"), 1000)),
            from_x=min(1.0, max(0.0, _as_float(raw.get("fromX"), 0.0))),
            from_y=min(1.0, max(0.0, _as_float(raw.get("fromY"), 0.0))),
            to_x=min(1.0, max(0.0, _as_float(raw.get("toX"), 0.0))),
            to_y=min(1.0, max(0.0, _as_float(raw.get("toY"), 0.0))),
            duration_ms=max(1, _as_int(raw.get("durationMs"), 300)),
            label=str(raw.get("label") or ""),
        )


@dataclass
class UserTask:
    id: str = field(default_factory=new_id)
    name: str = "新任务"
    server: str = DEFAULT_SERVER
    package_name: str = DEFAULT_PACKAGE
    steps: list[UserStep] = field(default_factory=list)
    created_at: int = field(default_factory=now_ms)

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "name": self.name,
            "server": self.server,
            "packageName": self.package_name,
            "steps": [step.to_dict() for step in self.steps],
            "createdAt": self.created_at,
        }

    @classmethod
    def from_dict(cls, raw: dict[str, Any]) -> "UserTask":
        steps_raw = raw.get("steps") or []
        steps = [
            UserStep.from_dict(item) for item in steps_raw if isinstance(item, dict)
        ]
        package_name = str(raw.get("packageName") or DEFAULT_PACKAGE)
        server = raw.get("server")
        if not server:
            # 兼容 Android 版 data.json：旧数据只有 packageName，按包名推断服务器
            from .targets import target_by_package

            target = target_by_package(package_name)
            server = target.id if target else DEFAULT_SERVER
        return cls(
            id=str(raw.get("id") or new_id()),
            name=str(raw.get("name") or "新任务"),
            server=str(server),
            package_name=package_name,
            steps=steps,
            created_at=_as_int(raw.get("createdAt"), now_ms()),
        )


@dataclass
class UserTemplate:
    id: str = field(default_factory=new_id)
    name: str = "模板"
    file_name: str = ""
    created_at: int = field(default_factory=now_ms)
    # 截图时的像素尺寸，仅用于展示与兼容，不参与匹配
    width: int = 0
    height: int = 0

    def to_dict(self) -> dict[str, Any]:
        return {
            "id": self.id,
            "name": self.name,
            "fileName": self.file_name,
            "createdAt": self.created_at,
            "width": self.width,
            "height": self.height,
        }

    @classmethod
    def from_dict(cls, raw: dict[str, Any]) -> "UserTemplate":
        file_name = str(raw.get("fileName") or "")
        return cls(
            id=str(raw.get("id") or new_id()),
            name=str(raw.get("name") or "模板"),
            file_name=file_name,
            created_at=_as_int(raw.get("createdAt"), now_ms()),
            width=max(0, _as_int(raw.get("width"), 0)),
            height=max(0, _as_int(raw.get("height"), 0)),
        )


@dataclass
class UserTaskData:
    tasks: list[UserTask] = field(default_factory=list)
    templates: list[UserTemplate] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        return {
            "tasks": [task.to_dict() for task in self.tasks],
            "templates": [template.to_dict() for template in self.templates],
        }

    @classmethod
    def from_dict(cls, raw: dict[str, Any]) -> "UserTaskData":
        tasks_raw = raw.get("tasks") or []
        templates_raw = raw.get("templates") or []
        return cls(
            tasks=[
                UserTask.from_dict(item) for item in tasks_raw if isinstance(item, dict)
            ],
            templates=[
                UserTemplate.from_dict(item)
                for item in templates_raw
                if isinstance(item, dict)
            ],
        )

    def template_by_id(self, template_id: str | None) -> UserTemplate | None:
        if not template_id:
            return None
        return next((item for item in self.templates if item.id == template_id), None)

    def task_by_id(self, task_id: str | None) -> UserTask | None:
        if not task_id:
            return None
        return next((item for item in self.tasks if item.id == task_id), None)
