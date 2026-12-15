"""我的任务：列表、运行、重命名、删除。"""

from __future__ import annotations

import copy
from datetime import datetime

from PySide6.QtCore import Qt, Signal
from PySide6.QtWidgets import (
    QFrame,
    QHBoxLayout,
    QLabel,
    QPlainTextEdit,
    QPushButton,
    QScrollArea,
    QVBoxLayout,
    QWidget,
)

from ..state import AppContext
from ..targets import target_by_id
from .widgets import (
    Card,
    StatusLabel,
    confirm_dialog,
    info_dialog,
    page_header,
    prompt_text,
)
from .workers import TaskRunWorker


class MyTasksPage(QWidget):
    edit_requested = Signal(str)
    new_task_requested = Signal()

    def __init__(self, ctx: AppContext, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.ctx = ctx
        self._worker: TaskRunWorker | None = None
        self._run_buttons: list[QPushButton] = []

        outer = QVBoxLayout(self)
        outer.setContentsMargins(0, 0, 0, 0)
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        outer.addWidget(scroll)

        content = QWidget()
        scroll.setWidget(content)
        layout = QVBoxLayout(content)
        layout.setContentsMargins(28, 24, 28, 28)
        layout.setSpacing(16)
        header = page_header(
            "我的任务",
            "在任务编辑页保存的任务。运行前会确认游戏窗口并按步骤识别点击、等待和滑动。",
        )
        layout.addWidget(header)

        top_row = QHBoxLayout()
        top_row.addStretch(1)
        new_button = QPushButton("新建任务")
        new_button.setObjectName("primary")
        new_button.clicked.connect(self.new_task_requested.emit)
        top_row.addWidget(new_button)
        refresh_button = QPushButton("刷新")
        refresh_button.clicked.connect(self.refresh)
        top_row.addWidget(refresh_button)
        layout.addLayout(top_row)

        self.list_container = QWidget()
        self.list_layout = QVBoxLayout(self.list_container)
        self.list_layout.setContentsMargins(0, 0, 0, 0)
        self.list_layout.setSpacing(10)
        layout.addWidget(self.list_container)

        log_card = Card("运行日志")
        self.status_label = StatusLabel()
        log_card.add(self.status_label)
        self.log_view = QPlainTextEdit()
        self.log_view.setObjectName("log")
        self.log_view.setReadOnly(True)
        self.log_view.setMinimumHeight(150)
        log_card.add(self.log_view)
        row = QHBoxLayout()
        row.addStretch(1)
        self.stop_button = QPushButton("停止")
        self.stop_button.setEnabled(False)
        self.stop_button.clicked.connect(self._stop)
        row.addWidget(self.stop_button)
        clear_button = QPushButton("清空日志")
        clear_button.clicked.connect(self.log_view.clear)
        row.addWidget(clear_button)
        log_card.body.addLayout(row)
        layout.addWidget(log_card)

    def on_show(self) -> None:
        self.refresh()

    def _clear_list(self) -> None:
        self._run_buttons.clear()
        while self.list_layout.count():
            item = self.list_layout.takeAt(0)
            widget = item.widget()
            if widget is not None:
                widget.deleteLater()

    def refresh(self) -> None:
        self._clear_list()
        data = self.ctx.store.load()
        if not data.tasks:
            label = QLabel("还没有任务。点右上角“新建任务”，或从首页进入任务编辑。")
            label.setObjectName("muted")
            label.setWordWrap(True)
            label.setAlignment(Qt.AlignmentFlag.AlignCenter)
            label.setMinimumHeight(120)
            self.list_layout.addWidget(label)
            return
        for task in data.tasks:
            card = QFrame()
            card.setObjectName("taskCard")
            row = QHBoxLayout(card)
            row.setContentsMargins(16, 12, 16, 12)
            row.setSpacing(10)

            left = QVBoxLayout()
            left.setSpacing(4)
            name = QLabel(task.name or "未命名任务")
            name.setObjectName("sectionTitle")
            left.addWidget(name)
            target = target_by_id(task.server)
            created = datetime.fromtimestamp(task.created_at / 1000).strftime(
                "%Y-%m-%d %H:%M"
            )
            meta = QLabel(
                f"目标：{target.label} · 步骤 {len(task.steps)} 个 · 创建于 {created}"
            )
            meta.setObjectName("muted")
            left.addWidget(meta)
            row.addLayout(left, 1)

            run_button = QPushButton("运行")
            run_button.setObjectName("primary")
            run_button.setEnabled(self._worker is None)
            run_button.clicked.connect(lambda _=False, tid=task.id: self._run(tid))
            self._run_buttons.append(run_button)
            row.addWidget(run_button)

            edit_button = QPushButton("编辑")
            edit_button.clicked.connect(
                lambda _=False, tid=task.id: self.edit_requested.emit(tid)
            )
            row.addWidget(edit_button)

            rename_button = QPushButton("重命名")
            rename_button.clicked.connect(
                lambda _=False, tid=task.id: self._rename(tid)
            )
            row.addWidget(rename_button)

            delete_button = QPushButton("删除")
            delete_button.setObjectName("danger")
            delete_button.clicked.connect(
                lambda _=False, tid=task.id: self._delete(tid)
            )
            row.addWidget(delete_button)

            self.list_layout.addWidget(card)

    def _append_log(self, text: str) -> None:
        self.log_view.appendPlainText(text)
        scrollbar = self.log_view.verticalScrollBar()
        scrollbar.setValue(scrollbar.maximum())

    def _run(self, task_id: str) -> None:
        if self._worker is not None:
            return
        if self.ctx.task_running:
            self.status_label.error("已有任务在运行，请先等待或停止它")
            return
        data = self.ctx.store.load()
        task = data.task_by_id(task_id)
        if task is None:
            self.status_label.error("任务不存在，可能已被删除")
            self.refresh()
            return
        if not task.steps:
            info_dialog(self, "无法运行", "这个任务还没有步骤，请先到任务编辑里添加。")
            return
        snapshot_data = copy.deepcopy(data)
        snapshot_task = snapshot_data.task_by_id(task_id)
        worker = TaskRunWorker(
            snapshot_task, snapshot_data, self.ctx.settings, self.ctx.store, self
        )
        self._worker = worker
        worker.log.connect(self._append_log)
        worker.outcome.connect(self._on_outcome)
        worker.finished.connect(worker.deleteLater)
        self.log_view.clear()
        self.status_label.set_status(f"正在运行：{task.name}", "muted")
        self.stop_button.setEnabled(True)
        for button in self._run_buttons:
            button.setEnabled(False)
        self.ctx.task_running = True
        worker.start()

    def _on_outcome(self, outcome) -> None:
        self._worker = None
        self.ctx.task_running = False
        self._append_log(outcome.message)
        if outcome.success:
            self.status_label.good(outcome.message)
        elif outcome.cancelled:
            self.status_label.warn(outcome.message)
        else:
            self.status_label.error(outcome.message)
        self.stop_button.setEnabled(False)
        self.refresh()

    def _stop(self) -> None:
        if self._worker is not None:
            self._worker.stop()
            self.status_label.set_status("正在停止…", "muted")

    def _rename(self, task_id: str) -> None:
        data = self.ctx.store.load()
        task = data.task_by_id(task_id)
        if task is None:
            return
        name = prompt_text(self, "重命名任务", "任务名：", task.name)
        if name is None or not name.strip():
            return
        task.name = name.strip()
        self.ctx.store.save(data)
        self.refresh()

    def _delete(self, task_id: str) -> None:
        data = self.ctx.store.load()
        task = data.task_by_id(task_id)
        if task is None:
            return
        if not confirm_dialog(
            self,
            "删除任务",
            f"确定删除任务「{task.name}」吗？\n模板不会一起删除。",
            "删除",
        ):
            return
        data.tasks = [item for item in data.tasks if item.id != task_id]
        self.ctx.store.save(data)
        self.refresh()

    def shutdown(self) -> None:
        if self._worker is not None:
            self._worker.stop()
            self._worker.wait(5000)
