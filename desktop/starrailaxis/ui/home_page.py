"""首页：服务器选择、游戏窗口状态与快捷入口。"""

from __future__ import annotations

import os

from PySide6.QtCore import Qt, Signal
from PySide6.QtWidgets import (
    QButtonGroup,
    QDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QListWidget,
    QListWidgetItem,
    QPushButton,
    QScrollArea,
    QVBoxLayout,
    QWidget,
)

from .. import windows
from ..paths import data_dir
from ..state import AppContext
from ..targets import TARGETS, target_by_id
from .widgets import Card, StatusLabel, hint_label, muted_label, page_header
from .workers import LaunchWorker


class HomePage(QWidget):
    navigate = Signal(str)

    def __init__(self, ctx: AppContext, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.ctx = ctx
        self._launch_worker: LaunchWorker | None = None
        self._chip_group = QButtonGroup(self)
        self._chip_group.setExclusive(True)
        self._chips: dict[str, QPushButton] = {}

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
                "首页",
                "电脑端的 StarRailAxis。选好服务器，启动游戏，再编排或运行你的点击任务。",
            )
        )

        # 服务器
        server_card = Card("服务器")
        chips_row = QHBoxLayout()
        chips_row.setSpacing(8)
        for target in TARGETS:
            button = QPushButton(target.label)
            button.setObjectName("chip")
            button.setCheckable(True)
            button.setCursor(Qt.CursorShape.PointingHandCursor)
            button.clicked.connect(
                lambda _=False, tid=target.id: self._select_target(tid)
            )
            self._chip_group.addButton(button)
            self._chips[target.id] = button
            chips_row.addWidget(button)
        chips_row.addStretch(1)
        server_card.body.addLayout(chips_row)
        self.target_desc = muted_label()
        server_card.add(self.target_desc)
        self.path_label = hint_label()
        server_card.add(self.path_label)
        button_row = QHBoxLayout()
        button_row.setSpacing(8)
        self.launch_button = QPushButton("启动游戏")
        self.launch_button.setObjectName("primary")
        self.launch_button.clicked.connect(self._launch_game)
        button_row.addWidget(self.launch_button)
        self.open_cloud_button = QPushButton("打开云游戏")
        self.open_cloud_button.clicked.connect(
            lambda: self._launch_game("cloud_star_rail")
        )
        button_row.addWidget(self.open_cloud_button)
        settings_button = QPushButton("设置游戏路径")
        settings_button.clicked.connect(lambda: self.navigate.emit("settings"))
        button_row.addWidget(settings_button)
        button_row.addStretch(1)
        server_card.body.addLayout(button_row)
        self.launch_status = StatusLabel()
        server_card.add(self.launch_status)
        layout.addWidget(server_card)

        # 游戏窗口
        window_card = Card("游戏窗口")
        self.window_status = StatusLabel()
        window_card.add(self.window_status)
        window_buttons = QHBoxLayout()
        window_buttons.setSpacing(8)
        refresh_button = QPushButton("刷新")
        refresh_button.clicked.connect(self.refresh)
        window_buttons.addWidget(refresh_button)
        choose_button = QPushButton("选择窗口…")
        choose_button.clicked.connect(self._choose_window)
        window_buttons.addWidget(choose_button)
        clear_button = QPushButton("恢复自动识别")
        clear_button.clicked.connect(self._clear_window_keyword)
        window_buttons.addWidget(clear_button)
        window_buttons.addStretch(1)
        window_card.body.addLayout(window_buttons)
        window_card.add(
            hint_label(
                "默认按 StarRail.exe 或星铁窗口标题自动匹配；识别不到时可在窗口列表里手动选。"
            )
        )
        layout.addWidget(window_card)

        # 任务
        tasks_card = Card("任务")
        self.task_summary = muted_label()
        tasks_card.add(self.task_summary)
        task_buttons = QHBoxLayout()
        task_buttons.setSpacing(8)
        new_button = QPushButton("新建任务")
        new_button.setObjectName("primary")
        new_button.clicked.connect(self._new_task)
        task_buttons.addWidget(new_button)
        my_tasks_button = QPushButton("我的任务")
        my_tasks_button.clicked.connect(lambda: self.navigate.emit("mytasks"))
        task_buttons.addWidget(my_tasks_button)
        auto_button = QPushButton("自动任务")
        auto_button.clicked.connect(lambda: self.navigate.emit("autotasks"))
        task_buttons.addWidget(auto_button)
        task_buttons.addStretch(1)
        tasks_card.body.addLayout(task_buttons)
        layout.addWidget(tasks_card)

        # 环境
        env_card = Card("运行环境")
        env_card.add(muted_label(f"数据目录：{data_dir()}"))
        self.env_label = muted_label()
        env_card.add(self.env_label)
        layout.addWidget(env_card)
        layout.addStretch(1)

    # ---- 数据刷新 ----
    def on_show(self) -> None:
        self.refresh()

    def refresh(self) -> None:
        settings = self.ctx.settings
        target = target_by_id(settings.target)
        for target_id, button in self._chips.items():
            button.blockSignals(True)
            button.setChecked(target_id == target.id)
            button.blockSignals(False)
        self.target_desc.setText(f"当前服务器：{target.label} —— {target.description}")
        if target.cloud:
            self.path_label.setText(f"云游戏地址：{settings.url_for(target.id)}")
            self.launch_button.setEnabled(False)
            self.open_cloud_button.setEnabled(True)
        else:
            path = settings.game_path(target.id)
            self.path_label.setText(
                f"游戏程序：{path}"
                if path
                else "尚未配置游戏程序路径（可在设置里选择 StarRail.exe）。"
            )
            self.launch_button.setEnabled(self._launch_worker is None)
            self.open_cloud_button.setEnabled(False)

        window = windows.find_game_window(settings.window_keyword)
        if window is not None:
            self.window_status.good(f"已检测到游戏窗口：{window.describe()}")
        else:
            self.window_status.warn(
                "未检测到游戏窗口。启动游戏后点“刷新”，或手动选择窗口。"
            )

        data = self.ctx.store.load()
        self.task_summary.setText(
            f"我的任务 {len(data.tasks)} 个，模板 {len(data.templates)} 张；自动任务 {len(TARGETS)} 个。"
        )
        version = self._framework_text()
        keyword = settings.window_keyword or "自动（StarRail.exe / 标题）"
        self.env_label.setText(f"MaaFramework：{version}    窗口匹配：{keyword}")

    def _framework_text(self) -> str:
        from ..maa_engine import framework_version

        version = framework_version()
        return version or "未检测到 maafw，请先安装依赖"

    # ---- 交互 ----
    def _select_target(self, target_id: str) -> None:
        self.ctx.settings.target = target_id
        self.ctx.save_settings()
        self.refresh()

    def _launch_game(self, target_id: str | None = None) -> None:
        if self._launch_worker is not None:
            return
        target_id = target_id or self.ctx.settings.target
        worker = LaunchWorker(target_id, self.ctx.settings, self)
        self._launch_worker = worker
        worker.log.connect(lambda text: self.launch_status.set_status(text, "muted"))
        worker.done.connect(self._on_launch_done)
        worker.finished.connect(worker.deleteLater)
        self.launch_button.setEnabled(False)
        self.launch_status.set_status("正在启动…", "muted")
        worker.start()

    def _on_launch_done(self, ok: bool, message: str) -> None:
        self._launch_worker = None
        if ok:
            self.launch_status.good(message)
        else:
            self.launch_status.error(message)
        self.refresh()

    def _choose_window(self) -> None:
        settings = self.ctx.settings
        candidates = windows.list_game_windows(settings.window_keyword)
        if not candidates:
            candidates = [
                item
                for item in windows.list_windows()
                if item.pid != os.getpid()
                and item.exe_base not in ("python.exe", "pythonw.exe")
            ]
        dialog = QDialog(self)
        dialog.setWindowTitle("选择游戏窗口")
        dialog.resize(620, 420)
        layout = QVBoxLayout(dialog)
        layout.setContentsMargins(16, 16, 16, 16)
        layout.setSpacing(10)
        info = QLabel(
            "选择正在运行的游戏窗口。把悬浮窗或启动器窗口选错时，可随后点“恢复自动识别”。"
        )
        info.setObjectName("hint")
        info.setWordWrap(True)
        layout.addWidget(info)
        list_widget = None
        if not candidates:
            layout.addWidget(QLabel("没有找到可见窗口。请先启动游戏。"))
        else:
            list_widget = QListWidget()
            for window in candidates:
                item = QListWidgetItem(window.describe())
                item.setData(Qt.ItemDataRole.UserRole, window)
                list_widget.addItem(item)
            list_widget.setCurrentRow(0)
            list_widget.itemDoubleClicked.connect(lambda _: dialog.accept())
            layout.addWidget(list_widget, 1)
        row = QHBoxLayout()
        row.addStretch(1)
        cancel = QPushButton("取消")
        cancel.clicked.connect(dialog.reject)
        row.addWidget(cancel)
        ok = QPushButton("确定")
        ok.setObjectName("primary")
        ok.clicked.connect(dialog.accept)
        row.addWidget(ok)
        layout.addLayout(row)

        if dialog.exec() != QDialog.DialogCode.Accepted:
            return
        selected = list_widget.currentItem() if list_widget is not None else None
        if selected is None:
            return
        window = selected.data(Qt.ItemDataRole.UserRole)
        if window is None:
            return
        if window.exe_base in windows.GAME_EXE_NAMES:
            settings.window_keyword = window.exe_name
        else:
            settings.window_keyword = window.title
        self.ctx.save_settings()
        self.refresh()

    def _clear_window_keyword(self) -> None:
        self.ctx.settings.window_keyword = ""
        self.ctx.save_settings()
        self.refresh()

    def _new_task(self) -> None:
        self.ctx.pending_new_task = True
        self.navigate.emit("editor")

    def shutdown(self) -> None:
        if self._launch_worker is not None:
            self._launch_worker.stop()
            self._launch_worker.wait(1500)
