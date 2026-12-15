"""设置：游戏路径、控制器行为、数据与关于。"""

from __future__ import annotations

from PySide6.QtCore import QTimer, QUrl, Qt
from PySide6.QtGui import QDesktopServices
from PySide6.QtWidgets import (
    QCheckBox,
    QComboBox,
    QFileDialog,
    QFrame,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QPushButton,
    QScrollArea,
    QSpinBox,
    QVBoxLayout,
    QWidget,
)

from ..paths import APP_VERSION, data_dir
from ..settings import MOUSE_METHODS, SCREENSHOT_METHODS
from ..state import AppContext
from ..targets import TARGETS, detect_exe_path
from .widgets import Card, StatusLabel, hint_label, page_header


class SettingsPage(QWidget):
    def __init__(self, ctx: AppContext, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.ctx = ctx
        self._loading = False
        self._path_edits: dict[str, QLineEdit] = {}
        self._save_timer = QTimer(self)
        self._save_timer.setSingleShot(True)
        self._save_timer.setInterval(500)
        self._save_timer.timeout.connect(self._apply_paths)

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
                "设置", "配置游戏程序路径、窗口与控制器的行为。修改会立即生效并保存。"
            )
        )

        # 游戏路径
        path_card = Card("游戏路径")
        grid = QGridLayout()
        grid.setHorizontalSpacing(8)
        grid.setVerticalSpacing(10)
        row = 0
        for target in TARGETS:
            if target.cloud:
                continue
            label = QLabel(target.label)
            label.setMinimumWidth(64)
            grid.addWidget(label, row, 0)
            edit = QLineEdit()
            edit.setPlaceholderText("选择本机 StarRail.exe")
            edit.editingFinished.connect(self._apply_paths)
            edit.textEdited.connect(lambda _text: self._save_timer.start())
            self._path_edits[target.id] = edit
            grid.addWidget(edit, row, 1)
            browse = QPushButton("浏览…")
            browse.clicked.connect(lambda _=False, tid=target.id: self._browse(tid))
            grid.addWidget(browse, row, 2)
            detect = QPushButton("自动检测")
            detect.clicked.connect(lambda _=False, tid=target.id: self._detect(tid))
            grid.addWidget(detect, row, 3)
            row += 1
        grid.addWidget(QLabel("云游戏地址"), row, 0)
        self.cloud_edit = QLineEdit()
        self.cloud_edit.setPlaceholderText("https://sr.mihoyo.com/cloud/")
        self.cloud_edit.editingFinished.connect(self._apply_paths)
        self.cloud_edit.textEdited.connect(lambda _text: self._save_timer.start())
        grid.addWidget(self.cloud_edit, row, 1, 1, 3)
        grid.setColumnStretch(1, 1)
        path_card.body.addLayout(grid)
        path_card.add(
            hint_label(
                "自动检测会优先读取正在运行的星铁窗口，再扫描常见安装目录。官服 / 国际服 / B 服通常都是 StarRail.exe，但安装路径可能不同。"
            )
        )
        layout.addWidget(path_card)

        # 控制器
        controller_card = Card("控制器与运行")
        grid = QGridLayout()
        grid.setHorizontalSpacing(8)
        grid.setVerticalSpacing(10)
        grid.addWidget(QLabel("截图方式"), 0, 0)
        self.screenshot_combo = QComboBox()
        for key, label in SCREENSHOT_METHODS.items():
            self.screenshot_combo.addItem(label, key)
        self.screenshot_combo.currentIndexChanged.connect(self._apply_behavior)
        grid.addWidget(self.screenshot_combo, 0, 1)
        grid.addWidget(QLabel("鼠标方式"), 1, 0)
        self.mouse_combo = QComboBox()
        for key, label in MOUSE_METHODS.items():
            self.mouse_combo.addItem(label, key)
        self.mouse_combo.currentIndexChanged.connect(self._apply_behavior)
        grid.addWidget(self.mouse_combo, 1, 1)

        grid.addWidget(QLabel("窗口匹配"), 2, 0)
        self.keyword_edit = QLineEdit()
        self.keyword_edit.setPlaceholderText("留空 = 自动识别 StarRail.exe 或星铁标题")
        self.keyword_edit.editingFinished.connect(self._apply_behavior)
        grid.addWidget(self.keyword_edit, 2, 1)

        grid.addWidget(QLabel("启动等待"), 3, 0)
        self.timeout_spin = QSpinBox()
        self.timeout_spin.setRange(5, 300)
        self.timeout_spin.setSuffix(" 秒")
        self.timeout_spin.valueChanged.connect(self._apply_behavior)
        grid.addWidget(self.timeout_spin, 3, 1, Qt.AlignmentFlag.AlignLeft)

        self.auto_launch_check = QCheckBox("运行任务前，如果游戏未启动则自动启动")
        self.auto_launch_check.toggled.connect(self._apply_behavior)
        grid.addWidget(self.auto_launch_check, 4, 0, 1, 2)
        self.front_check = QCheckBox("运行任务前把游戏窗口置于前台")
        self.front_check.toggled.connect(self._apply_behavior)
        grid.addWidget(self.front_check, 5, 0, 1, 2)
        grid.setColumnStretch(1, 1)
        controller_card.body.addLayout(grid)
        controller_card.add(
            hint_label(
                "截图默认使用后台方式（FramePool / PrintWindow），不需要游戏遮住其他窗口。鼠标默认使用 Seize，兼容性最好，但运行时程序会移动鼠标；如果游戏以管理员权限运行，本程序也需要管理员权限。"
            )
        )
        layout.addWidget(controller_card)

        # 数据
        data_card = Card("数据")
        data_card.add(hint_label(f"数据目录：{data_dir()}"))
        data_row = QHBoxLayout()
        open_data = QPushButton("打开数据目录")
        open_data.clicked.connect(self._open_data_dir)
        data_row.addWidget(open_data)
        data_row.addStretch(1)
        data_card.body.addLayout(data_row)
        data_card.add(
            hint_label(
                "任务保存在 user_task/data.json，模板在 user_task/templates/。可以把 Android 版应用里的 user_task 目录复制到这里来复用任务和模板（云星铁任务需改为桌面服才能运行）。"
            )
        )
        layout.addWidget(data_card)

        # 关于
        about_card = Card("关于")
        from ..maa_engine import framework_version

        maa_version = framework_version() or "未检测到 maafw"
        about_card.add(
            hint_label(
                f"StarRailAxis 桌面端 {APP_VERSION}\n"
                f"MaaFramework：{maa_version}\n"
                "原 Android 版：StarRailAxis / MaaFwApp（任务编辑、识别点击、滑动录制）\n"
                "许可：AGPL-3.0。本项目使用 MaaFramework 桌面端 Win32 控制器，不包含原 Android 版的虚拟屏、Shizuku 与定时功能。"
            )
        )
        layout.addWidget(about_card)

        self.status_label = StatusLabel()
        layout.addWidget(self.status_label)
        layout.addStretch(1)

    def on_show(self) -> None:
        self._load_into_widgets()

    def _load_into_widgets(self) -> None:
        self._loading = True
        settings = self.ctx.settings
        for target_id, edit in self._path_edits.items():
            edit.setText(settings.game_path(target_id))
        self.cloud_edit.setText(settings.cloud_url)
        self.screenshot_combo.setCurrentIndex(
            max(0, self.screenshot_combo.findData(settings.screenshot_method))
        )
        self.mouse_combo.setCurrentIndex(
            max(0, self.mouse_combo.findData(settings.mouse_method))
        )
        self.keyword_edit.setText(settings.window_keyword)
        self.timeout_spin.setValue(settings.launch_timeout)
        self.auto_launch_check.setChecked(settings.auto_launch)
        self.front_check.setChecked(settings.bring_to_front)
        self._loading = False

    def _saved(self, message: str = "已保存") -> None:
        self.ctx.save_settings()
        self.status_label.good(message)

    def _apply_paths(self) -> None:
        if self._loading:
            return
        settings = self.ctx.settings
        for target_id, edit in self._path_edits.items():
            settings.set_game_path(target_id, edit.text().strip())
        settings.cloud_url = self.cloud_edit.text().strip() or settings.cloud_url
        self._saved()

    def _apply_behavior(self, *_args) -> None:
        if self._loading:
            return
        settings = self.ctx.settings
        settings.screenshot_method = str(self.screenshot_combo.currentData())
        settings.mouse_method = str(self.mouse_combo.currentData())
        settings.window_keyword = self.keyword_edit.text().strip()
        settings.launch_timeout = int(self.timeout_spin.value())
        settings.auto_launch = bool(self.auto_launch_check.isChecked())
        settings.bring_to_front = bool(self.front_check.isChecked())
        self._saved()

    def _browse(self, target_id: str) -> None:
        current = self.ctx.settings.game_path(target_id)
        initial = current or ""
        path, _ = QFileDialog.getOpenFileName(
            self,
            "选择 StarRail.exe",
            initial,
            "游戏程序 (*.exe);;所有文件 (*)",
        )
        if not path:
            return
        self.ctx.settings.set_game_path(target_id, path)
        self._saved("已选择游戏程序")
        self._load_into_widgets()

    def _detect(self, target_id: str) -> None:
        path = detect_exe_path()
        if not path:
            self.status_label.warn(
                "没有找到正在运行的星铁窗口或常见安装路径，请手动选择 StarRail.exe。"
            )
            return
        self.ctx.settings.set_game_path(target_id, path)
        self._saved(f"已检测到游戏程序：{path}")
        self._load_into_widgets()

    def _open_data_dir(self) -> None:
        directory = data_dir()
        directory.mkdir(parents=True, exist_ok=True)
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(directory)))
