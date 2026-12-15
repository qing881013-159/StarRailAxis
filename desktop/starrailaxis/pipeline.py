"""把用户任务转换成 MaaFramework pipeline。"""

from __future__ import annotations

from typing import Any

from .models import (
    STEP_CLICK_TEMPLATE,
    STEP_SWIPE,
    STEP_WAIT,
    UserStep,
    UserTask,
    UserTaskData,
)

ENTRY = "Start"
START_NODE = "Start"


class PipelineError(Exception):
    """任务无法生成 pipeline（例如模板缺失）。"""


def step_node(index: int) -> str:
    return f"Step_{index}"


def _scale(value: float, maximum: int) -> int:
    value = min(1.0, max(0.0, value))
    return min(maximum - 1, max(0, int(round(value * maximum))))


def _build_step(
    step: UserStep, index: int, data: UserTaskData, resolution: tuple[int, int]
) -> dict[str, Any]:
    width, height = resolution
    node: dict[str, Any] = {}
    if step.type == STEP_CLICK_TEMPLATE:
        template = data.template_by_id(step.template_id)
        if template is None:
            raise PipelineError(f"步骤 {index + 1} 引用的模板不存在")
        node["recognition"] = "TemplateMatch"
        node["template"] = template.file_name
        node["threshold"] = float(step.threshold)
        node["action"] = "Click"
    elif step.type == STEP_WAIT:
        node["recognition"] = "DirectHit"
        node["action"] = "DoNothing"
        node["post_delay"] = int(step.wait_ms)
    elif step.type == STEP_SWIPE:
        node["recognition"] = "DirectHit"
        node["action"] = "Swipe"
        node["begin"] = [_scale(step.from_x, width), _scale(step.from_y, height)]
        node["end"] = [_scale(step.to_x, width), _scale(step.to_y, height)]
        node["duration"] = int(step.duration_ms)
    else:
        raise PipelineError(f"步骤 {index + 1} 类型未知：{step.type}")
    return node


def build(
    task: UserTask, data: UserTaskData, resolution: tuple[int, int] = (1280, 720)
) -> dict[str, Any]:
    """生成 MaaFramework 节点表，入口固定为 Start。

    桌面端由程序自己启动游戏，因此 Start 只负责把流程接到第一步，
    不再使用 Android 版的 StartApp 动作。
    """
    first_node = step_node(0) if task.steps else None
    pipeline: dict[str, Any] = {
        START_NODE: {
            "recognition": "DirectHit",
            "action": "DoNothing",
            "next": [first_node] if first_node else [],
        }
    }
    for index, step in enumerate(task.steps):
        node = _build_step(step, index, data, resolution)
        next_node = step_node(index + 1) if index + 1 < len(task.steps) else None
        node["next"] = [next_node] if next_node else []
        pipeline[step_node(index)] = node
    return pipeline


def describe_step(step: UserStep, data: UserTaskData) -> str:
    """人类可读的步骤描述（界面、日志共用）。"""
    if step.type == STEP_WAIT:
        return f"等待 {step.wait_ms} ms"
    if step.type == STEP_SWIPE:
        return (
            f"滑动 {int(step.from_x * 100)}%,{int(step.from_y * 100)}% → "
            f"{int(step.to_x * 100)}%,{int(step.to_y * 100)}%（{step.duration_ms}ms）"
        )
    template = data.template_by_id(step.template_id)
    name = template.name if template else "模板丢失"
    return f"识别并点击 {name}（阈值 {step.threshold:.2f}）"
