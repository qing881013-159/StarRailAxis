"""任务编辑：步骤编排、实时预览、截图裁剪成模板、录制滑动。"""

from __future__ import annotations

import copy

from PySide6.QtCore import Qt
from PySide6.QtGui import QImage
from PySide6.QtWidgets import (
    QButtonGroup,
    QComboBox,
    QDialog,
    QDoubleSpinBox,
    QFrame,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QListWidget,
    QPlainTextEdit,
    QPushButton,
    QScrollArea,
    QSpinBox,
    QSplitter,
    QVBoxLayout,
    QWidget,
)

from ..models import (
    STEP_CLICK_TEMPLATE,
    STEP_SWIPE,
    STEP_WAIT,
    UserStep,
    UserTask,
    UserTaskData,
)
from ..pipeline import describe_step
from ..state import AppContext
from ..targets import TARGETS, target_by_id
from .preview import CropDialog, FullscreenPreview, PreviewWidget
from .widgets import (
    Card,
    StatusLabel,
    confirm_dialog,
    hint_label,
    info_dialog,
    page_header,
    prompt_text,
)
from .workers import PreviewWorker, TaskRunWorker


class EditorPage(QWidget):
    def __init__(self, ctx: AppContext, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.ctx = ctx
        self._data = UserTaskData()
        self._selected_task_id: str | None = None
        self._loading = False
        self._active = False
        self._recording = False
        self._last_frame = QImage()
        self._preview_worker: PreviewWorker | None = None
        self._run_worker: TaskRunWorker | None = None
        self._fullscreen: FullscreenPreview | None = None
        self._target_chips: dict[str, QPushButton] = {}
        self._target_group = QButtonGroup(self)
        self._target_group.setExclusive(True)
        self._preview_status_text = ""

        root = QVBoxLayout(self)
        root.setContentsMargins(28, 24, 28, 24)
        root.setSpacing(12)
        root.addWidget(
            page_header(
                "任务编辑",
                "通过 MaaFramework Win32 控制器抓取游戏窗口。截图裁剪生成模板后可添加“识别并点击”步骤，"
                "也可以等待、录制滑动。修改会自动保存。",
            )
        )

        task_row = QHBoxLayout()
        task_row.setSpacing(8)
        label = QLabel("任务")
        label.setObjectName("chipLabel")
        task_row.addWidget(label)
        self.task_combo = QComboBox()
        self.task_combo.setMinimumWidth(220)
        self.task_combo.currentIndexChanged.connect(self._on_task_combo_changed)
        task_row.addWidget(self.task_combo, 1)
        self.new_button = QPushButton("新建任务")
        self.new_button.setObjectName("primary")
        self.new_button.clicked.connect(self.create_task)
        task_row.addWidget(self.new_button)
        self.rename_button = QPushButton("重命名")
        self.rename_button.clicked.connect(self._rename_task)
        task_row.addWidget(self.rename_button)
        self.delete_button = QPushButton("删除")
        self.delete_button.setObjectName("danger")
        self.delete_button.clicked.connect(self._delete_task)
        task_row.addWidget(self.delete_button)
        root.addLayout(task_row)

        splitter = QSplitter(Qt.Orientation.Horizontal)
        splitter.setChildrenCollapsible(False)
        root.addWidget(splitter, 1)

        # 左侧：任务属性与步骤
        left_scroll = QScrollArea()
        left_scroll.setWidgetResizable(True)
        left_scroll.setFrameShape(QFrame.Shape.NoFrame)
        left_scroll.setMinimumWidth(360)
        left_widget = QWidget()
        left_scroll.setWidget(left_widget)
        left = QVBoxLayout(left_widget)
        left.setContentsMargins(0, 0, 8, 0)
        left.setSpacing(10)

        name_card = Card("任务属性")
        name_row = QHBoxLayout()
        name_row.addWidget(QLabel("任务名"))
        self.name_edit = QLineEdit()
        self.name_edit.textEdited.connect(self._on_name_edited)
        name_row.addWidget(self.name_edit, 1)
        name_card.body.addLayout(name_row)
        target_title = QLabel("目标游戏")
        target_title.setObjectName("chipLabel")
        name_card.add(target_title)
        target_row = QHBoxLayout()
        target_row.setSpacing(6)
        for target in TARGETS:
            button = QPushButton(target.label)
            button.setObjectName("chip")
            button.setCheckable(True)
            if target.cloud:
                button.setEnabled(False)
                button.setToolTip(
                    "云游戏在浏览器中运行，桌面端暂不支持窗口抓取和自动点击"
                )
            button.clicked.connect(
                lambda _=False, tid=target.id: self._select_target(tid)
            )
            self._target_group.addButton(button)
            self._target_chips[target.id] = button
            target_row.addWidget(button)
        target_row.addStretch(1)
        name_card.body.addLayout(target_row)
        self.target_warning = QLabel()
        self.target_warning.setObjectName("statusWarn")
        self.target_warning.setWordWrap(True)
        self.target_warning.hide()
        name_card.add(self.target_warning)
        left.addWidget(name_card)

        steps_card = Card("步骤")
        self.steps_list = QListWidget()
        self.steps_list.setMinimumHeight(190)
        self.steps_list.currentRowChanged.connect(self._on_step_row_changed)
        steps_card.add(self.steps_list, 1)
        steps_buttons = QHBoxLayout()
        steps_buttons.setSpacing(6)
        self.add_wait_button = QPushButton("添加等待")
        self.add_wait_button.clicked.connect(self._add_wait)
        steps_buttons.addWidget(self.add_wait_button)
        self.up_button = QPushButton("上移")
        self.up_button.clicked.connect(lambda: self._move_step(-1))
        steps_buttons.addWidget(self.up_button)
        self.down_button = QPushButton("下移")
        self.down_button.clicked.connect(lambda: self._move_step(1))
        steps_buttons.addWidget(self.down_button)
        self.remove_step_button = QPushButton("删除步骤")
        self.remove_step_button.clicked.connect(self._remove_step)
        steps_buttons.addWidget(self.remove_step_button)
        steps_card.body.addLayout(steps_buttons)
        left.addWidget(steps_card, 1)

        props_card = Card("步骤属性")
        grid = QGridLayout()
        grid.setHorizontalSpacing(8)
        grid.setVerticalSpacing(8)
        self.props_info = QLabel()
        self.props_info.setObjectName("muted")
        self.props_info.setWordWrap(True)
        grid.addWidget(self.props_info, 0, 0, 1, 2)

        self.threshold_label = QLabel("匹配阈值")
        self.threshold_spin = QDoubleSpinBox()
        self.threshold_spin.setRange(0.10, 1.00)
        self.threshold_spin.setSingleStep(0.05)
        self.threshold_spin.setDecimals(2)
        self.threshold_spin.valueChanged.connect(self._on_threshold_changed)
        grid.addWidget(self.threshold_label, 1, 0)
        grid.addWidget(self.threshold_spin, 1, 1)

        self.wait_label = QLabel("等待时长")
        self.wait_spin = QSpinBox()
        self.wait_spin.setRange(0, 600000)
        self.wait_spin.setSingleStep(100)
        self.wait_spin.setSuffix(" ms")
        self.wait_spin.valueChanged.connect(self._on_wait_changed)
        grid.addWidget(self.wait_label, 2, 0)
        grid.addWidget(self.wait_spin, 2, 1)

        self.duration_label = QLabel("滑动时长")
        self.duration_spin = QSpinBox()
        self.duration_spin.setRange(50, 5000)
        self.duration_spin.setSingleStep(50)
        self.duration_spin.setSuffix(" ms")
        self.duration_spin.valueChanged.connect(self._on_duration_changed)
        grid.addWidget(self.duration_label, 3, 0)
        grid.addWidget(self.duration_spin, 3, 1)
        grid.setColumnStretch(1, 1)
        props_card.body.addLayout(grid)
        left.addWidget(props_card)
        left.addStretch(1)
        splitter.addWidget(left_scroll)

        # 右侧：预览与运行
        right = QWidget()
        right_layout = QVBoxLayout(right)
        right_layout.setContentsMargins(8, 0, 0, 0)
        right_layout.setSpacing(10)

        preview_toolbar = QHBoxLayout()
        preview_toolbar.setSpacing(8)
        preview_title = QLabel("实时预览")
        preview_title.setObjectName("sectionTitle")
        preview_toolbar.addWidget(preview_title)
        self.preview_status = QLabel()
        self.preview_status.setObjectName("muted")
        self.preview_status.setText("等待游戏窗口…")
        preview_toolbar.addWidget(self.preview_status, 1)
        self.refresh_button = QPushButton("刷新")
        self.refresh_button.setObjectName("iconButton")
        self.refresh_button.clicked.connect(self._refresh_preview)
        preview_toolbar.addWidget(self.refresh_button)
        self.crop_button = QPushButton("截图裁剪")
        self.crop_button.setObjectName("iconButton")
        self.crop_button.clicked.connect(self._start_crop)
        preview_toolbar.addWidget(self.crop_button)
        self.record_button = QPushButton("录制滑动")
        self.record_button.setObjectName("recordButton")
        self.record_button.setCheckable(True)
        self.record_button.toggled.connect(self._apply_recording)
        preview_toolbar.addWidget(self.record_button)
        self.fullscreen_button = QPushButton("全屏预览")
        self.fullscreen_button.setObjectName("iconButton")
        self.fullscreen_button.clicked.connect(self._open_fullscreen)
        preview_toolbar.addWidget(self.fullscreen_button)
        right_layout.addLayout(preview_toolbar)

        self.preview = PreviewWidget()
        self.preview.swipe_recorded.connect(self._on_swipe_recorded)
        right_layout.addWidget(self.preview, 1)
        right_layout.addWidget(
            hint_label(
                "开启“录制滑动”后，在预览画面上按住并拖动鼠标即可生成滑动步骤。截图裁剪得到的图片按"
                " 720p 比例参与模板匹配。"
            )
        )

        run_row = QHBoxLayout()
        run_row.setSpacing(8)
        self.run_status = StatusLabel()
        run_row.addWidget(self.run_status, 1)
        self.run_button = QPushButton("运行任务")
        self.run_button.setObjectName("primary")
        self.run_button.clicked.connect(self._run_task)
        run_row.addWidget(self.run_button)
        self.stop_button = QPushButton("停止")
        self.stop_button.setEnabled(False)
        self.stop_button.clicked.connect(self._stop_run)
        run_row.addWidget(self.stop_button)
        right_layout.addLayout(run_row)

        self.log_view = QPlainTextEdit()
        self.log_view.setObjectName("log")
        self.log_view.setReadOnly(True)
        self.log_view.setMinimumHeight(110)
        self.log_view.setMaximumHeight(180)
        right_layout.addWidget(self.log_view)
        splitter.addWidget(right)
        splitter.setStretchFactor(0, 0)
        splitter.setStretchFactor(1, 1)
        splitter.setSizes([400, 760])

    # ---------- 生命周期 ----------
    def on_show(self, task_id: str | None = None) -> None:
        self._active = True
        self._data = self.ctx.store.load()
        if self.ctx.pending_new_task:
            self.ctx.pending_new_task = False
            self._create_task_in_data()
        elif self.ctx.pending_task_id:
            task_id = self.ctx.pending_task_id
            self.ctx.pending_task_id = None
        if task_id and self._data.task_by_id(task_id):
            self._selected_task_id = task_id
        elif not self._data.task_by_id(self._selected_task_id):
            self._selected_task_id = (
                self._data.tasks[0].id if self._data.tasks else None
            )

        self._loading = True
        self._fill_task_combo()
        self._loading = False
        self._populate_task()
        if self._preview_worker is None:
            self._start_preview()

    def on_hide(self) -> None:
        self._active = False
        self._apply_recording(False)
        self._stop_preview()
        self._close_fullscreen()

    def shutdown(self) -> None:
        self.on_hide()
        if self._run_worker is not None:
            self._run_worker.stop()
            self._run_worker.wait(5000)

    # ---------- 任务列表 ----------
    def _fill_task_combo(self) -> None:
        self.task_combo.blockSignals(True)
        self.task_combo.clear()
        for task in self._data.tasks:
            self.task_combo.addItem(task.name or "未命名任务", task.id)
        if self._selected_task_id:
            index = self.task_combo.findData(self._selected_task_id)
            self.task_combo.setCurrentIndex(max(0, index))
        self.task_combo.blockSignals(False)

    def _current_task(self) -> UserTask | None:
        return self._data.task_by_id(self._selected_task_id)

    def _create_task_in_data(self) -> UserTask:
        target = target_by_id(self.ctx.settings.target)
        if target.cloud:
            target = target_by_id("star_rail")
        name = self._unique_task_name("新任务")
        task = UserTask(name=name, server=target.id, package_name=target.package_name)
        self._data.tasks.append(task)
        self.ctx.store.save(self._data)
        self._selected_task_id = task.id
        return task

    def _unique_task_name(self, base: str) -> str:
        existing = {task.name for task in self._data.tasks}
        if base not in existing:
            return base
        index = 2
        while f"{base} {index}" in existing:
            index += 1
        return f"{base} {index}"

    def create_task(self) -> None:
        self._create_task_in_data()
        self._loading = True
        self._fill_task_combo()
        self._loading = False
        self._populate_task()
        self.run_status.set_status("已新建任务", "muted")

    def _on_task_combo_changed(self, index: int) -> None:
        if self._loading or index < 0:
            return
        task_id = self.task_combo.itemData(index)
        if not task_id or task_id == self._selected_task_id:
            return
        self._selected_task_id = task_id
        self._apply_recording(False)
        self._populate_task()

    def _rename_task(self) -> None:
        task = self._current_task()
        if task is None:
            return
        name = prompt_text(self, "重命名任务", "任务名：", task.name)
        if name is None or not name.strip():
            return
        task.name = name.strip()
        self.ctx.store.save(self._data)
        self._fill_task_combo()
        self._populate_task()

    def _delete_task(self) -> None:
        task = self._current_task()
        if task is None:
            return
        if not confirm_dialog(
            self,
            "删除任务",
            f"确定删除任务「{task.name}」吗？\n模板不会一起删除。",
            "删除",
        ):
            return
        self._data.tasks = [item for item in self._data.tasks if item.id != task.id]
        self.ctx.store.save(self._data)
        self._selected_task_id = self._data.tasks[0].id if self._data.tasks else None
        self._fill_task_combo()
        self._populate_task()
        self.run_status.set_status("已删除任务", "muted")

    def _populate_task(self) -> None:
        task = self._current_task()
        self._loading = True
        has_task = task is not None
        self.name_edit.setEnabled(has_task)
        self.rename_button.setEnabled(has_task)
        self.delete_button.setEnabled(has_task)
        self.add_wait_button.setEnabled(has_task)
        self.record_button.setEnabled(has_task)
        self.fullscreen_button.setEnabled(True)
        for target in TARGETS:
            self._target_chips[target.id].setEnabled(has_task and not target.cloud)
        self.task_combo.blockSignals(True)
        if has_task:
            index = self.task_combo.findData(task.id)
            if index >= 0:
                self.task_combo.setCurrentIndex(index)
        self.task_combo.blockSignals(False)
        self.name_edit.setText(task.name if task else "")
        if has_task and task.server == "cloud_star_rail":
            self.target_warning.setText(
                "这个任务的目标是云·官服。云游戏在浏览器中运行，桌面端不支持自动点击，请改选桌面服务器。"
            )
            self.target_warning.show()
        else:
            self.target_warning.hide()
        if has_task:
            for target_id, button in self._target_chips.items():
                button.setChecked(target_id == task.server)
        else:
            for button in self._target_chips.values():
                button.setChecked(False)
        self._loading = False
        self._fill_steps()
        self._update_controls()

    def _on_name_edited(self, text: str) -> None:
        if self._loading:
            return
        task = self._current_task()
        if task is None:
            return
        task.name = text
        self.ctx.store.save(self._data)
        self.task_combo.blockSignals(True)
        index = self.task_combo.findData(task.id)
        if index >= 0:
            self.task_combo.setItemText(index, text or "未命名任务")
        self.task_combo.blockSignals(False)

    def _select_target(self, target_id: str) -> None:
        if self._loading:
            return
        task = self._current_task()
        if task is None:
            return
        target = target_by_id(target_id)
        if target.cloud:
            return
        task.server = target.id
        task.package_name = target.package_name
        self.ctx.store.save(self._data)

    # ---------- 步骤 ----------
    def _fill_steps(self) -> None:
        task = self._current_task()
        selected_row = self.steps_list.currentRow()
        self.steps_list.blockSignals(True)
        self.steps_list.clear()
        if task is not None:
            for index, step in enumerate(task.steps):
                self.steps_list.addItem(
                    f"{index + 1}. {describe_step(step, self._data)}"
                )
            if task.steps:
                self.steps_list.setCurrentRow(
                    min(max(selected_row, 0), len(task.steps) - 1)
                )
            else:
                self.steps_list.setCurrentRow(-1)
        self.steps_list.blockSignals(False)
        self._update_step_properties()

    def _selected_step(self) -> tuple[int, UserStep | None]:
        task = self._current_task()
        if task is None:
            return -1, None
        row = self.steps_list.currentRow()
        if row < 0 or row >= len(task.steps):
            return -1, None
        return row, task.steps[row]

    def _on_step_row_changed(self, _row: int) -> None:
        self._update_step_properties()
        self._update_controls()

    def _update_step_properties(self) -> None:
        _, step = self._selected_step()
        self._loading = True
        threshold_visible = step is not None and step.type == STEP_CLICK_TEMPLATE
        wait_visible = step is not None and step.type == STEP_WAIT
        duration_visible = step is not None and step.type == STEP_SWIPE
        self.threshold_label.setVisible(threshold_visible)
        self.threshold_spin.setVisible(threshold_visible)
        self.wait_label.setVisible(wait_visible)
        self.wait_spin.setVisible(wait_visible)
        self.duration_label.setVisible(duration_visible)
        self.duration_spin.setVisible(duration_visible)
        if step is None:
            self.props_info.setText("选择一个步骤后可在这里修改参数。")
        elif step.type == STEP_CLICK_TEMPLATE:
            template = self._data.template_by_id(step.template_id)
            self.props_info.setText(
                f"识别并点击 · 模板：{template.name if template else '（模板丢失）'}"
            )
            self.threshold_spin.setValue(step.threshold)
        elif step.type == STEP_WAIT:
            self.props_info.setText("等待一段时间后再执行下一步。")
            self.wait_spin.setValue(step.wait_ms)
        elif step.type == STEP_SWIPE:
            self.props_info.setText(
                "滑动坐标（归一化）："
                f"({step.from_x:.2f}, {step.from_y:.2f}) → ({step.to_x:.2f}, {step.to_y:.2f})"
            )
            self.duration_spin.setValue(step.duration_ms)
        self._loading = False

    def _on_threshold_changed(self, value: float) -> None:
        if self._loading:
            return
        row, step = self._selected_step()
        if step is None:
            return
        step.threshold = float(value)
        self._save_and_refresh_step_row(row)

    def _on_wait_changed(self, value: int) -> None:
        if self._loading:
            return
        row, step = self._selected_step()
        if step is None:
            return
        step.wait_ms = int(value)
        self._save_and_refresh_step_row(row)

    def _on_duration_changed(self, value: int) -> None:
        if self._loading:
            return
        row, step = self._selected_step()
        if step is None:
            return
        step.duration_ms = int(value)
        self._save_and_refresh_step_row(row)

    def _save_and_refresh_step_row(self, row: int) -> None:
        task = self._current_task()
        if task is None:
            return
        self.ctx.store.save(self._data)
        if 0 <= row < self.steps_list.count():
            self.steps_list.blockSignals(True)
            self.steps_list.item(row).setText(
                f"{row + 1}. {describe_step(task.steps[row], self._data)}"
            )
            self.steps_list.blockSignals(False)

    def _add_wait(self) -> None:
        task = self._current_task()
        if task is None:
            return
        task.steps.append(UserStep(type=STEP_WAIT, wait_ms=1000))
        self.ctx.store.save(self._data)
        self._fill_steps()
        self.steps_list.setCurrentRow(len(task.steps) - 1)
        self._update_controls()
        self.run_status.set_status("已添加等待步骤", "muted")

    def _move_step(self, delta: int) -> None:
        task = self._current_task()
        if task is None:
            return
        row = self.steps_list.currentRow()
        target = row + delta
        if row < 0 or target < 0 or target >= len(task.steps):
            return
        task.steps[row], task.steps[target] = task.steps[target], task.steps[row]
        self.ctx.store.save(self._data)
        self._fill_steps()
        self.steps_list.setCurrentRow(target)

    def _remove_step(self) -> None:
        task = self._current_task()
        if task is None:
            return
        row = self.steps_list.currentRow()
        if row < 0 or row >= len(task.steps):
            return
        del task.steps[row]
        self.ctx.store.save(self._data)
        self._fill_steps()
        if task.steps:
            self.steps_list.setCurrentRow(min(row, len(task.steps) - 1))
        self._update_controls()

    # ---------- 预览 ----------
    def _start_preview(self) -> None:
        if not self._active or self._run_worker is not None:
            return
        if self._preview_worker is not None and self._preview_worker.isRunning():
            return
        worker = PreviewWorker(self.ctx.settings, self)
        self._preview_worker = worker
        worker.capture_result.connect(self._on_capture)
        worker.start()

    def _stop_preview(self) -> None:
        worker = self._preview_worker
        self._preview_worker = None
        if worker is not None:
            if worker.stop_and_wait(3000):
                worker.deleteLater()
            else:
                # 线程还在收尾，等它结束后再销毁对象，避免 QThread 运行中被销毁
                worker.finished.connect(worker.deleteLater)

    def _refresh_preview(self) -> None:
        self._stop_preview()
        self._last_frame = QImage()
        self.preview.set_message("正在连接游戏窗口…")
        self._start_preview()

    def _on_capture(self, window, image: QImage, error: str) -> None:
        if image is not None and not image.isNull():
            self._last_frame = image
            self.preview.set_image(image)
            if self._fullscreen is not None and self._fullscreen.isVisible():
                self._fullscreen.set_image(image)
            text = f"实时预览 · {window.title if window else '游戏窗口'}"
            if text != self._preview_status_text:
                self._preview_status_text = text
                self.preview_status.setText(text)
        else:
            self._last_frame = QImage()
            message = error or "未找到游戏窗口"
            self.preview.set_message(message)
            if self._fullscreen is not None and self._fullscreen.isVisible():
                self._fullscreen.set_message(message)
            if message != self._preview_status_text:
                self._preview_status_text = message
                self.preview_status.setText(message)
        self._update_controls()

    def _update_controls(self) -> None:
        task = self._current_task()
        has_task = task is not None
        _, step = self._selected_step()
        has_step = step is not None
        running = self._run_worker is not None
        self.crop_button.setEnabled(
            has_task and not self._last_frame.isNull() and not running
        )
        self.record_button.setEnabled(has_task and not running)
        self.up_button.setEnabled(has_step and not running)
        self.down_button.setEnabled(has_step and not running)
        self.remove_step_button.setEnabled(has_step and not running)
        self.add_wait_button.setEnabled(has_task and not running)
        self.run_button.setEnabled(
            has_task and bool(task.steps if task else False) and not running
        )
        self.stop_button.setEnabled(running)
        self.new_button.setEnabled(not running)
        self.delete_button.setEnabled(has_task and not running)
        self.rename_button.setEnabled(has_task and not running)
        self.refresh_button.setEnabled(not running)
        self.fullscreen_button.setEnabled(True)

    # ---------- 截图裁剪 ----------
    def _start_crop(self) -> None:
        task = self._current_task()
        if task is None:
            return
        if self._last_frame.isNull():
            self.run_status.set_status(
                "暂无画面，请先确认游戏窗口并刷新预览", "statusError"
            )
            return
        self._apply_recording(False)
        parent = self._fullscreen if self._fullscreen is not None else self
        dialog = CropDialog(self._last_frame, parent)
        if dialog.exec() != QDialog.DialogCode.Accepted or dialog.result_data is None:
            return
        name, png, width, height = dialog.result_data
        template = self.ctx.store.add_template(name, png, width, height)
        self._data = self.ctx.store.load()
        current = self._current_task()
        if current is None:
            return
        current.steps.append(
            UserStep(type=STEP_CLICK_TEMPLATE, template_id=template.id)
        )
        self.ctx.store.save(self._data)
        self._fill_steps()
        self.steps_list.setCurrentRow(len(current.steps) - 1)
        self._update_controls()
        self.run_status.set_status(
            f"已保存模板「{template.name}」并添加点击步骤", "muted"
        )

    # ---------- 录制滑动 ----------
    def _apply_recording(self, enabled: bool) -> None:
        if enabled and self._current_task() is None:
            enabled = False
        self._recording = enabled
        for button in (self.record_button,):
            button.blockSignals(True)
            button.setChecked(enabled)
            button.blockSignals(False)
        self.preview.set_recording(enabled)
        if self._fullscreen is not None:
            self._fullscreen.set_recording(enabled)

    def _on_swipe_recorded(
        self, from_x: float, from_y: float, to_x: float, to_y: float, duration: int
    ) -> None:
        task = self._current_task()
        if task is None:
            return
        task.steps.append(
            UserStep(
                type=STEP_SWIPE,
                from_x=min(1.0, max(0.0, from_x)),
                from_y=min(1.0, max(0.0, from_y)),
                to_x=min(1.0, max(0.0, to_x)),
                to_y=min(1.0, max(0.0, to_y)),
                duration_ms=duration,
            )
        )
        self.ctx.store.save(self._data)
        self._fill_steps()
        self.steps_list.setCurrentRow(len(task.steps) - 1)
        self._apply_recording(False)
        self._update_controls()
        self.run_status.set_status("已添加滑动步骤", "muted")

    # ---------- 全屏预览 ----------
    def _open_fullscreen(self) -> None:
        if self._fullscreen is not None and self._fullscreen.isVisible():
            self._fullscreen.raise_()
            self._fullscreen.activateWindow()
            return
        dialog = FullscreenPreview(self)
        dialog.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose, True)
        dialog.crop_requested.connect(self._start_crop)
        dialog.swipe_recorded.connect(self._on_swipe_recorded)
        dialog.recording_changed.connect(self._apply_recording)
        dialog.destroyed.connect(lambda *_: setattr(self, "_fullscreen", None))
        self._fullscreen = dialog
        if not self._last_frame.isNull():
            dialog.set_image(self._last_frame)
        else:
            dialog.set_message(self._preview_status_text or "等待游戏窗口…")
        dialog.set_recording(self._recording)
        dialog.showMaximized()

    def _close_fullscreen(self) -> None:
        dialog = self._fullscreen
        self._fullscreen = None
        if dialog is not None:
            try:
                dialog.close()
            except Exception:
                pass

    # ---------- 运行 ----------
    def _append_log(self, text: str) -> None:
        self.log_view.appendPlainText(text)
        scrollbar = self.log_view.verticalScrollBar()
        scrollbar.setValue(scrollbar.maximum())

    def _run_task(self) -> None:
        if self._run_worker is not None:
            return
        if self.ctx.task_running:
            self.run_status.error("已有任务在运行，请先等待或停止它")
            return
        task = self._current_task()
        if task is None:
            return
        if not task.steps:
            info_dialog(self, "无法运行", "任务还没有步骤，请先添加步骤。")
            return
        snapshot = copy.deepcopy(self._data)
        snapshot_task = snapshot.task_by_id(task.id)
        if snapshot_task is None:
            return
        self._apply_recording(False)
        self._stop_preview()
        worker = TaskRunWorker(
            snapshot_task, snapshot, self.ctx.settings, self.ctx.store, self
        )
        self._run_worker = worker
        worker.log.connect(self._append_log)
        worker.outcome.connect(self._on_run_outcome)
        worker.finished.connect(worker.deleteLater)
        self.log_view.clear()
        self.run_status.set_status(f"正在运行：{task.name}", "muted")
        self._update_controls()
        self.ctx.task_running = True
        worker.start()

    def _on_run_outcome(self, outcome) -> None:
        self._run_worker = None
        self.ctx.task_running = False
        self._append_log(outcome.message)
        if outcome.success:
            self.run_status.good(outcome.message)
        elif outcome.cancelled:
            self.run_status.warn(outcome.message)
        else:
            self.run_status.error(outcome.message)
        self._update_controls()
        if self._active:
            self._start_preview()

    def _stop_run(self) -> None:
        if self._run_worker is not None:
            self._run_worker.stop()
            self.run_status.set_status("正在停止…", "muted")
