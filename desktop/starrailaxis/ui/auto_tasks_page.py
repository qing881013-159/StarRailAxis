"""自动任务：内置的启动类任务。"""

from __future__ import annotations

from PySide6.QtCore import Qt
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
from ..targets import TARGETS
from .widgets import Card, StatusLabel, hint_label, page_header
from .workers import LaunchWorker


class AutoTasksPage(QWidget):
    def __init__(self, ctx: AppContext, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.ctx = ctx
        self._worker: LaunchWorker | None = None
        self._buttons: dict[str, QPushButton] = {}
        self._path_labels: dict[str, QLabel] = {}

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
        layout.addWidget(
            page_header(
                "自动任务",
                "内置 4 个启动任务。桌面端不再使用虚拟屏，启动目标改为本机的 StarRail.exe 或云游戏网页。",
            )
        )

        for target in TARGETS:
            card = Card(f"启动星铁（{target.label}）")
            card.add(hint_label(target.description))
            path_label = QLabel()
            path_label.setObjectName("muted")
            path_label.setWordWrap(True)
            path_label.setTextInteractionFlags(
                Qt.TextInteractionFlag.TextSelectableByMouse
            )
            card.add(path_label)
            self._path_labels[target.id] = path_label
            row = QHBoxLayout()
            row.addStretch(1)
            button = QPushButton("打开云游戏" if target.cloud else "运行")
            button.setObjectName("primary")
            button.setCursor(Qt.CursorShape.PointingHandCursor)
            button.clicked.connect(lambda _=False, tid=target.id: self._run(tid))
            self._buttons[target.id] = button
            row.addWidget(button)
            card.body.addLayout(row)
            layout.addWidget(card)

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
        layout.addStretch(1)

    def on_show(self) -> None:
        self.refresh()

    def refresh(self) -> None:
        settings = self.ctx.settings
        for target in TARGETS:
            label = self._path_labels[target.id]
            if target.cloud:
                label.setText(f"打开地址：{settings.url_for(target.id)}")
            else:
                path = settings.game_path(target.id)
                label.setText(
                    f"游戏程序：{path}"
                    if path
                    else "尚未配置游戏程序路径，请先在设置里选择 StarRail.exe。"
                )
            self._buttons[target.id].setEnabled(self._worker is None)

    def _append_log(self, text: str) -> None:
        self.log_view.appendPlainText(text)
        scrollbar = self.log_view.verticalScrollBar()
        scrollbar.setValue(scrollbar.maximum())

    def _run(self, target_id: str) -> None:
        if self._worker is not None:
            return
        worker = LaunchWorker(target_id, self.ctx.settings, self)
        self._worker = worker
        worker.log.connect(self._append_log)
        worker.done.connect(self._on_done)
        worker.finished.connect(worker.deleteLater)
        self._buttons[target_id].setEnabled(False)
        self.stop_button.setEnabled(True)
        self.status_label.set_status("正在执行启动任务…", "muted")
        self._append_log("—— 开始启动任务 ——")
        worker.start()

    def _on_done(self, ok: bool, message: str) -> None:
        self._worker = None
        self._append_log(message)
        if ok:
            self.status_label.good(message)
        else:
            self.status_label.error(message)
        self.stop_button.setEnabled(False)
        self.refresh()

    def _stop(self) -> None:
        if self._worker is not None:
            self._worker.stop()
            self.status_label.set_status("正在停止…", "muted")

    def shutdown(self) -> None:
        if self._worker is not None:
            self._worker.stop()
            self._worker.wait(1500)
