import json
import os

import pytest
from PySide6.QtGui import QColor, QImage
from PySide6.QtWidgets import QApplication, QDialog

from starrailaxis import paths
from starrailaxis.imageutil import qimage_to_png_bytes
from starrailaxis.models import STEP_CLICK_TEMPLATE, STEP_SWIPE, STEP_WAIT
from starrailaxis.settings import AppSettings
from starrailaxis.state import AppContext
from starrailaxis.store import UserTaskStore

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")


@pytest.fixture
def window(tmp_path, monkeypatch):
    monkeypatch.setenv("STARRAILAXIS_HOME", str(tmp_path / "home"))
    paths.ensure_dirs()
    from starrailaxis.ui import editor_page
    from starrailaxis.ui.main_window import MainWindow
    from starrailaxis.ui.theme import apply_theme

    app = QApplication.instance() or QApplication([])
    apply_theme(app)
    ctx = AppContext(settings=AppSettings.load(), store=UserTaskStore())
    win = MainWindow(ctx)
    win.show()
    win.start()
    app.processEvents()
    yield win, app, editor_page
    win.close()
    app.processEvents()


def test_editor_create_steps_and_crop(window, monkeypatch):
    win, app, editor_page = window
    win.show_page("editor")
    editor = win.editor
    editor.create_task()
    task = editor._current_task()
    assert task is not None
    assert task.steps == []

    editor._add_wait()
    assert task.steps[-1].type == STEP_WAIT
    editor._on_swipe_recorded(0.1, 0.2, 0.6, 0.8, 300)
    assert task.steps[-1].type == STEP_SWIPE

    # 模拟截图裁剪对话框
    image = QImage(64, 64, QImage.Format.Format_RGB888)
    image.fill(QColor("#808080"))
    png = qimage_to_png_bytes(image.copy(0, 0, 20, 10))

    class FakeCropDialog:
        def __init__(self, *args, **kwargs):
            self.result_data = ("按钮", png, 20, 10)

        class DialogCode:
            Accepted = QDialog.DialogCode.Accepted

        def exec(self):
            return QDialog.DialogCode.Accepted

    monkeypatch.setattr(editor_page, "CropDialog", FakeCropDialog)
    editor._last_frame = image
    editor._start_crop()
    task = editor._current_task()
    assert task.steps[-1].type == STEP_CLICK_TEMPLATE
    data = win.ctx.store.load()
    assert data.templates[-1].name == "按钮"
    assert data.tasks[0].steps[-1].template_id == data.templates[-1].id
    assert (paths.templates_dir() / data.templates[-1].file_name).is_file()

    # 修改步骤属性
    editor.steps_list.setCurrentRow(len(task.steps) - 1)
    editor.threshold_spin.setValue(0.65)
    task = editor._current_task()
    assert task.steps[-1].threshold == pytest.approx(0.65)
    saved = json.loads(win.ctx.store.data_file.read_text(encoding="utf-8"))
    assert saved["tasks"][0]["steps"][-1]["threshold"] == pytest.approx(0.65)


def test_my_tasks_page_lists_saved_tasks(window):
    win, app, _ = window
    data = win.ctx.store.load()
    from starrailaxis.models import UserTask

    win.ctx.store.save(
        data.__class__(
            tasks=[UserTask(name="回归测试")],
            templates=data.templates,
        )
    )
    win.show_page("mytasks")
    app.processEvents()
    assert win.my_tasks.list_layout.count() == 1


def test_settings_paths_persist(window):
    win, app, _ = window
    win.show_page("settings")
    page = win.settings_page
    page._path_edits["star_rail"].setText("D:/Games/StarRail.exe")
    page._apply_paths()
    assert win.ctx.settings.game_path("star_rail") == "D:/Games/StarRail.exe"
    assert AppSettings.load().game_path("star_rail") == "D:/Games/StarRail.exe"


def test_crop_widget_select_move_resize(window):
    from PySide6.QtCore import QEvent, QPointF, Qt
    from PySide6.QtGui import QMouseEvent
    from PySide6.QtWidgets import QApplication

    from starrailaxis.ui.preview import CropWidget

    app = QApplication.instance()
    image = QImage(1000, 500, QImage.Format.Format_RGB888)
    image.fill(QColor("#303030"))
    widget = CropWidget(image)
    widget.resize(1000, 500)
    widget.show()
    app.processEvents()

    def send(kind, x, y, button, buttons):
        event = QMouseEvent(
            kind,
            QPointF(x, y),
            QPointF(x, y),
            button,
            buttons,
            Qt.KeyboardModifier.NoModifier,
        )
        QApplication.sendEvent(widget, event)
        app.processEvents()

    def drag(x1, y1, x2, y2):
        send(QEvent.Type.MouseButtonPress, x1, y1, Qt.MouseButton.LeftButton, Qt.MouseButton.LeftButton)
        send(QEvent.Type.MouseMove, x2, y2, Qt.MouseButton.NoButton, Qt.MouseButton.LeftButton)
        send(QEvent.Type.MouseButtonRelease, x2, y2, Qt.MouseButton.LeftButton, Qt.MouseButton.NoButton)

    assert widget.selection().isNull()
    drag(100, 100, 400, 300)
    selection = widget.selection()
    assert (selection.x(), selection.y(), selection.width(), selection.height()) == pytest.approx((100, 100, 300, 200), abs=2)

    # 拖动选区内部移动
    drag(250, 200, 300, 220)
    selection = widget.selection()
    assert selection.x() == pytest.approx(150, abs=2)
    assert selection.y() == pytest.approx(120, abs=2)
    assert selection.width() == pytest.approx(300, abs=2)

    # 拖动右下角缩放
    right = selection.x() + selection.width()
    bottom = selection.y() + selection.height()
    drag(right, bottom, right + 50, bottom + 30)
    resized = widget.selection()
    assert resized.width() == pytest.approx(350, abs=3)
    assert resized.height() == pytest.approx(230, abs=3)

    # 重选清空
    widget.reset_selection()
    assert widget.selection().isNull()
    widget.close()
