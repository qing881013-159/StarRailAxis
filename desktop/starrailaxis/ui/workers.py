"""后台线程：预览、运行任务、启动游戏。"""

from __future__ import annotations

import threading
import time

from PySide6.QtCore import QThread, Signal
from PySide6.QtGui import QImage

from .. import maa_engine, windows
from ..imageutil import bgr_to_qimage
from ..maa_engine import Cancelled, EngineError, PreviewController, RunOutcome
from ..settings import AppSettings
from ..targets import target_by_id


class PreviewWorker(QThread):
    capture_result = Signal(object, object, str)  # WindowInfo | None, QImage, error

    def __init__(self, settings: AppSettings, parent=None) -> None:
        super().__init__(parent)
        self.settings = settings
        self._stop_event = threading.Event()
        self.source = PreviewController(settings)

    def run(self) -> None:
        try:
            while not self._stop_event.is_set():
                started = time.monotonic()
                window, image, error = self.source.capture()
                if self._stop_event.is_set():
                    break
                if image is not None:
                    self.capture_result.emit(window, bgr_to_qimage(image), "")
                else:
                    self.capture_result.emit(window, QImage(), error)
                interval = max(100, int(self.settings.preview_interval_ms)) / 1000.0
                elapsed = time.monotonic() - started
                remaining = interval - elapsed
                while remaining > 0 and not self._stop_event.is_set():
                    step = min(remaining, 0.05)
                    time.sleep(step)
                    remaining -= step
        finally:
            self.source.close()

    def stop(self) -> None:
        self._stop_event.set()

    def stop_and_wait(self, timeout_ms: int = 3000) -> bool:
        self.stop()
        if self.isRunning():
            return bool(self.wait(timeout_ms))
        return True


class TaskRunWorker(QThread):
    log = Signal(str)
    outcome = Signal(object)

    def __init__(self, task, data, settings: AppSettings, store, parent=None) -> None:
        super().__init__(parent)
        self.task = task
        self.data = data
        self.settings = settings
        self.store = store
        self._stop_event = threading.Event()

    def run(self) -> None:
        try:
            result = maa_engine.execute_user_task(
                self.task,
                self.data,
                self.settings,
                self.store,
                self._stop_event,
                self.log.emit,
            )
        except Cancelled as exc:
            result = RunOutcome(False, True, str(exc) or "任务已停止")
        except EngineError as exc:
            result = RunOutcome(False, False, str(exc))
        except Exception as exc:  # 不让后台异常打断界面
            result = RunOutcome(False, False, f"发生错误：{exc}")
        self.outcome.emit(result)

    def stop(self) -> None:
        self._stop_event.set()


class LaunchWorker(QThread):
    log = Signal(str)
    done = Signal(bool, str)

    def __init__(self, target_id: str, settings: AppSettings, parent=None) -> None:
        super().__init__(parent)
        self.target_id = target_id
        self.settings = settings
        self._stop_event = threading.Event()

    def run(self) -> None:
        target = target_by_id(self.target_id)
        try:
            if target.cloud:
                url = self.settings.url_for(target.id)
                self.log.emit(f"打开云·星穹铁道：{url}")
                if not windows.open_url(url):
                    self.done.emit(False, "未能打开浏览器，请手动访问云游戏地址")
                    return
                self.done.emit(
                    True,
                    "已在浏览器打开云游戏页面。云游戏无法被窗口控制器抓取，桌面端仅支持打开网页。",
                )
                return
            window = maa_engine.launch_and_wait(
                target.id, self.settings, self._stop_event, self.log.emit
            )
            self.done.emit(True, f"游戏已在运行：{window.title or window.exe_name}")
        except Cancelled as exc:
            self.done.emit(False, str(exc) or "已取消")
        except EngineError as exc:
            self.done.emit(False, str(exc))
        except Exception as exc:
            self.done.emit(False, f"启动失败：{exc}")

    def stop(self) -> None:
        self._stop_event.set()
