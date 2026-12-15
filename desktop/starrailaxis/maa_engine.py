"""MaaFramework 桌面端接入（Win32 控制器 + 模板匹配流水线）。"""

from __future__ import annotations

import threading
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np

from . import windows
from .paths import cache_dir
from .settings import AppSettings
from .targets import target_by_id
from .windows import WindowInfo

LogFn = Callable[[str], None]


class EngineError(RuntimeError):
    """引擎/控制器错误。"""


class Cancelled(EngineError):
    """操作被用户取消。"""


@dataclass
class RunOutcome:
    success: bool
    cancelled: bool
    message: str


def framework_version() -> str:
    try:
        from maa.library import Library

        return Library.version()
    except Exception:
        return ""


def _noop(_: str) -> None:
    pass


def create_win32_controller(hwnd: int, settings: AppSettings):
    """为游戏窗口创建 Win32 控制器。"""
    try:
        from maa.controller import Win32Controller
        from maa.define import MaaWin32InputMethodEnum, MaaWin32ScreencapMethodEnum
    except Exception as exc:
        raise EngineError(f"未安装或无法加载 MaaFramework（maafw）：{exc}") from exc

    screencap_map = {
        "background": MaaWin32ScreencapMethodEnum.Background,
        "foreground": MaaWin32ScreencapMethodEnum.Foreground,
        "all": MaaWin32ScreencapMethodEnum.All,
    }
    mouse_map = {
        "seize": MaaWin32InputMethodEnum.Seize,
        "post_message": MaaWin32InputMethodEnum.PostMessage,
        "send_message": MaaWin32InputMethodEnum.SendMessage,
    }
    controller = Win32Controller(
        int(hwnd),
        screencap_method=screencap_map.get(
            settings.screenshot_method, screencap_map["background"]
        ),
        mouse_method=mouse_map.get(settings.mouse_method, mouse_map["seize"]),
        keyboard_method=MaaWin32InputMethodEnum.Seize,
    )
    # 与 Android 版的 1280x720 虚拟屏保持一致，模板按 720p 比例匹配
    controller.set_screenshot_target_long_side(1280)
    return controller


def connect_controller(controller) -> None:
    job = controller.post_connection()
    job.wait()
    if not job.succeeded:
        raise EngineError("控制器连接失败，请确认游戏窗口仍然存在")


def capture(controller) -> np.ndarray:
    job = controller.post_screencap()
    job.wait()
    if not job.succeeded:
        raise EngineError("截图失败，请确认游戏窗口可见且未被最小化")
    return controller.cached_image.copy()


class PreviewController:
    """编辑器实时预览用，独立于任务执行。"""

    def __init__(self, settings: AppSettings) -> None:
        self.settings = settings
        self._controller = None
        self._hwnd: int | None = None
        self._lock = threading.Lock()

    def capture(self) -> tuple[WindowInfo | None, np.ndarray | None, str]:
        with self._lock:
            window = windows.find_game_window(self.settings.window_keyword)
            if window is None:
                self._close_locked()
                return None, None, "未找到游戏窗口"
            try:
                if self._controller is None or self._hwnd != window.hwnd:
                    self._close_locked()
                    controller = create_win32_controller(window.hwnd, self.settings)
                    connect_controller(controller)
                    self._controller = controller
                    self._hwnd = window.hwnd
                return window, capture(self._controller), ""
            except Exception as exc:  # 窗口重建后重试
                self._close_locked()
                return window, None, str(exc)

    def close(self) -> None:
        with self._lock:
            self._close_locked()

    def _close_locked(self) -> None:
        if self._controller is not None:
            controller = self._controller
            self._controller = None
            self._hwnd = None
            try:
                controller.post_inactive().wait()
            except Exception:
                pass
            del controller


def describe_node(node, step_labels: list[str] | None) -> str:
    name = node.name
    if name == "Start":
        label = "开始"
    elif name.startswith("Step_"):
        try:
            index = int(name.split("_", 1)[1])
        except ValueError:
            index = -1
        if step_labels and 0 <= index < len(step_labels):
            label = f"步骤 {index + 1}：{step_labels[index]}"
        else:
            label = f"步骤 {index + 1}"
    else:
        label = name

    parts: list[str] = []
    recognition = node.recognition
    if recognition is not None:
        hit = "命中" if recognition.hit else "未命中"
        score = ""
        try:
            if recognition.best_result is not None:
                score = f"（{recognition.best_result.score:.2f}）"
        except Exception:
            score = ""
        parts.append(f"识别{hit}{score}")
    action = node.action
    if action is not None:
        parts.append("动作成功" if action.success else "动作失败")
    if not node.completed:
        parts.append("未完成")
    return f"[{label}] " + "，".join(parts) if parts else f"[{label}]"


def run_pipeline(
    controller,
    resource_dir: Path,
    entry: str = "Start",
    stop_event: threading.Event | None = None,
    log: LogFn | None = None,
    step_labels: list[str] | None = None,
) -> RunOutcome:
    """在当前已连接的控制器上执行一个用户任务流水线。"""
    try:
        from maa.define import LoggingLevelEnum
        from maa.resource import Resource
        from maa.tasker import Tasker
    except Exception as exc:
        raise EngineError(f"未安装或无法加载 MaaFramework（maafw）：{exc}") from exc

    log = log or _noop
    try:
        log_dir = cache_dir() / "maa"
        log_dir.mkdir(parents=True, exist_ok=True)
        Tasker.set_log_dir(str(log_dir))
        Tasker.set_save_draw(False)
        Tasker.set_stdout_level(LoggingLevelEnum.Error)
    except Exception:
        pass

    resource = Resource()
    load_job = resource.post_bundle(str(resource_dir))
    load_job.wait()
    if not load_job.succeeded:
        raise EngineError("MaaFramework 资源加载失败")

    tasker = Tasker()
    if not tasker.bind(resource, controller):
        raise EngineError("MaaFramework 任务绑定失败")

    job = tasker.post_task(entry)
    stopped = False
    while not job.done:
        if stop_event is not None and stop_event.is_set():
            stopped = True
            try:
                tasker.post_stop().wait()
            except Exception:
                pass
            break
        time.sleep(0.05)

    status = job.status
    detail = None
    try:
        detail = tasker.get_task_detail(job.job_id)
        if detail is not None:
            for node in detail.nodes:
                log(describe_node(node, step_labels))
    except Exception as exc:
        log(f"读取任务详情失败：{exc}")

    # 手动停止时优先按取消处理
    cancelled = stopped or status.cancelled
    if cancelled:
        return RunOutcome(False, True, "任务已停止")
    if status.succeeded:
        return RunOutcome(True, False, "任务执行成功")
    return RunOutcome(
        False, False, "任务执行失败，请查看日志或确认游戏画面与模板是否匹配"
    )


def launch_and_wait(
    target_id: str,
    settings: AppSettings,
    stop_event: threading.Event | None = None,
    log: LogFn | None = None,
) -> WindowInfo:
    """确保游戏窗口存在；需要时启动配置的程序并等待窗口出现。"""
    log = log or _noop
    target = target_by_id(target_id)
    if target.cloud:
        url = settings.url_for(target.id)
        log(f"打开云·星穹铁道：{url}")
        if not windows.open_url(url):
            raise EngineError("未能打开浏览器")
        raise EngineError("云游戏在浏览器中运行，桌面端暂不支持窗口抓取和自动点击")

    window = windows.find_game_window(settings.window_keyword)
    if window is not None:
        return window

    if not settings.auto_launch:
        raise EngineError("未找到游戏窗口，且“运行前自动启动游戏”已关闭")

    exe = settings.game_path(target.id)
    if not exe:
        hint = windows.detect_running_game_exe()
        raise EngineError(
            f"尚未配置「{target.label}」的游戏程序路径，请到设置里选择 StarRail.exe"
            + (f"（检测到运行中的：{hint}）" if hint else "")
        )
    path = Path(exe)
    if not path.is_file():
        raise EngineError(f"游戏程序不存在：{exe}")

    log(f"启动游戏：{path}")
    windows.launch_exe(path)

    deadline = time.monotonic() + max(5, settings.launch_timeout)
    last_notice = 0.0
    while time.monotonic() < deadline:
        if stop_event is not None and stop_event.is_set():
            raise Cancelled("已取消")
        window = windows.find_game_window(settings.window_keyword)
        if window is not None:
            log(f"已检测到游戏窗口：{window.title} · {window.exe_name}")
            return window
        now = time.monotonic()
        if now - last_notice >= 5:
            last_notice = now
            remaining = int(deadline - now)
            log(f"等待游戏窗口出现…（剩余 {remaining} 秒）")
        time.sleep(0.3)
    raise EngineError(f"等待游戏窗口超时（{settings.launch_timeout} 秒）")


def execute_user_task(
    task,
    data,
    settings: AppSettings,
    store,
    stop_event: threading.Event,
    log: LogFn,
) -> RunOutcome:
    """完整执行一个用户任务：找窗口 → 启动/置前 → 打包 → 运行流水线。"""
    from .pipeline import describe_step

    target = target_by_id(task.server)
    if target.cloud:
        raise EngineError("云·星穹铁道在浏览器中运行，桌面端暂不支持自动点击")

    window = launch_and_wait(task.server, settings, stop_event, log)
    if settings.bring_to_front:
        if windows.bring_to_front(window.hwnd):
            log("已将游戏窗口置于前台")
        else:
            log("提示：未能将游戏窗口置于前台，点击可能落在其他窗口上")

    if stop_event.is_set():
        raise Cancelled("已取消")

    controller = create_win32_controller(window.hwnd, settings)
    try:
        connect_controller(controller)
        frame = capture(controller)
        height, width = frame.shape[:2]
        if width <= 0 or height <= 0:
            raise EngineError("截图尺寸异常")
        log(f"窗口截图分辨率：{width}×{height}")

        resource_dir = store.materialize_resource(task, data, (width, height))
        labels = [describe_step(step, data) for step in task.steps]
        log(f"开始执行任务：{task.name}（{len(task.steps)} 个步骤）")
        return run_pipeline(controller, resource_dir, "Start", stop_event, log, labels)
    finally:
        try:
            controller.post_inactive().wait()
        except Exception:
            pass
        del controller
