import threading
from pathlib import Path

import numpy as np
import pytest
from PIL import Image

from starrailaxis import maa_engine
from starrailaxis.models import (
    STEP_CLICK_TEMPLATE,
    STEP_SWIPE,
    STEP_WAIT,
    UserStep,
    UserTask,
    UserTaskData,
)
from starrailaxis.store import UserTaskStore

pytest.importorskip("maa")


@pytest.fixture(autouse=True)
def isolated_home(tmp_path, monkeypatch):
    monkeypatch.setenv("STARRAILAXIS_HOME", str(tmp_path / "home"))


def make_fake_controller(raw: np.ndarray):
    from maa.controller import CustomController

    class FakeController(CustomController):
        def __init__(self):
            super().__init__()
            self.clicks = []
            self.swipes = []

        def connect(self):
            return True

        def request_uuid(self):
            return "fake"

        def get_features(self):
            return 0

        def start_app(self, intent):
            return True

        def stop_app(self, intent):
            return True

        def screencap(self):
            return raw

        def click(self, x, y):
            self.clicks.append((x, y))
            return True

        def swipe(self, x1, y1, x2, y2, duration):
            self.swipes.append((x1, y1, x2, y2, duration))
            return True

        def touch_down(self, contact, x, y, pressure):
            return True

        def touch_move(self, contact, x, y, pressure):
            return True

        def touch_up(self, contact):
            return True

        def click_key(self, keycode):
            return True

        def input_text(self, text):
            return True

        def key_down(self, keycode):
            return True

        def key_up(self, keycode):
            return True

        def scroll(self, dx, dy):
            return True

        def relative_move(self, dx, dy):
            return True

        def shell(self, cmd, timeout):
            return ""

        def inactive(self):
            return True

        def get_custom_info(self):
            return {}

    return FakeController()


def test_run_pipeline_end_to_end(tmp_path: Path):
    # 1600x900 的“屏幕”，在 (1200,500) 处画一个棋盘格图案
    width, height = 1600, 900
    raw = np.zeros((height, width, 3), dtype=np.uint8)
    for y in range(500, 590, 10):
        for x in range(1200, 1360, 10):
            raw[y : y + 10, x : x + 10] = 255 if ((x // 10 + y // 10) % 2 == 0) else 60
    scale = 1280 / max(width, height)
    scaled = np.array(
        Image.fromarray(raw).resize(
            (int(width * scale), int(height * scale)), Image.LANCZOS
        )
    )

    # 生成模板并保存任务
    x0, y0 = int(1200 * scale), int(500 * scale)
    x1, y1 = int(1360 * scale), int(590 * scale)
    from io import BytesIO

    buffer = BytesIO()
    Image.fromarray(scaled[y0:y1, x0:x1]).save(buffer, format="PNG")
    store = UserTaskStore(tmp_path / "user_task")
    template = store.add_template("棋子", buffer.getvalue(), x1 - x0, y1 - y0)

    task = UserTask(
        name="端到端",
        steps=[
            UserStep(type=STEP_CLICK_TEMPLATE, template_id=template.id, threshold=0.9),
            UserStep(type=STEP_WAIT, wait_ms=20),
            UserStep(
                type=STEP_SWIPE,
                from_x=0.1,
                from_y=0.1,
                to_x=0.2,
                to_y=0.2,
                duration_ms=50,
            ),
        ],
    )
    data = UserTaskData(tasks=[task], templates=[template])
    store.save(data)
    resource_dir = store.materialize_resource(task, data, (1280, 720))

    controller = make_fake_controller(raw)
    controller.set_screenshot_target_long_side(1280)
    maa_engine.connect_controller(controller)

    logs: list[str] = []
    outcome = maa_engine.run_pipeline(
        controller,
        resource_dir,
        "Start",
        threading.Event(),
        logs.append,
        ["识别并点击 棋子", "等待 20 ms", "滑动"],
    )
    assert outcome.success, outcome.message
    assert len(controller.clicks) == 1
    click_x, click_y = controller.clicks[0]
    assert 1200 <= click_x <= 1360 and 500 <= click_y <= 590
    assert len(controller.swipes) == 1
    assert any("步骤 1" in line for line in logs)
    assert any("命中" in line for line in logs)


def test_execute_user_task_orchestration(tmp_path: Path, monkeypatch):
    from io import BytesIO

    from starrailaxis.settings import AppSettings
    from starrailaxis.windows import WindowInfo

    width, height = 1600, 900
    raw = np.zeros((height, width, 3), dtype=np.uint8)
    for y in range(500, 590, 10):
        for x in range(1200, 1360, 10):
            raw[y : y + 10, x : x + 10] = 255 if ((x // 10 + y // 10) % 2 == 0) else 60
    scale = 1280 / max(width, height)
    scaled = np.array(Image.fromarray(raw).resize((int(width * scale), int(height * scale)), Image.LANCZOS))
    x0, y0 = int(1200 * scale), int(500 * scale)
    x1, y1 = int(1360 * scale), int(590 * scale)
    buffer = BytesIO()
    Image.fromarray(scaled[y0:y1, x0:x1]).save(buffer, format="PNG")

    store = UserTaskStore(tmp_path / "user_task")
    template = store.add_template("棋子", buffer.getvalue(), x1 - x0, y1 - y0)
    task = UserTask(
        name="整条链路",
        steps=[
            UserStep(type=STEP_CLICK_TEMPLATE, template_id=template.id, threshold=0.9),
            UserStep(type=STEP_SWIPE, from_x=0.1, from_y=0.1, to_x=0.2, to_y=0.2, duration_ms=50),
        ],
    )
    data = UserTaskData(tasks=[task], templates=[template])
    store.save(data)

    fake = make_fake_controller(raw)
    fake.set_screenshot_target_long_side(1280)
    monkeypatch.setattr(maa_engine, "create_win32_controller", lambda hwnd, settings: fake)
    monkeypatch.setattr(
        maa_engine.windows,
        "find_game_window",
        lambda keyword="": WindowInfo(hwnd=42, title="崩坏：星穹铁道", pid=1, exe="C:/StarRail.exe"),
    )
    monkeypatch.setattr(maa_engine.windows, "bring_to_front", lambda hwnd: True)

    logs: list[str] = []
    settings = AppSettings(bring_to_front=True)
    outcome = maa_engine.execute_user_task(task, data, settings, store, threading.Event(), logs.append)
    assert outcome.success, outcome.message
    assert len(fake.clicks) == 1
    assert len(fake.swipes) == 1
    assert any("开始执行任务" in line for line in logs)
    assert any("截图分辨率" in line for line in logs)
