"""主窗口：左侧导航 + 页面栈。"""

from __future__ import annotations

from PySide6.QtCore import Qt
from PySide6.QtGui import QIcon, QPixmap
from PySide6.QtWidgets import (
    QButtonGroup,
    QHBoxLayout,
    QLabel,
    QMainWindow,
    QPushButton,
    QStackedWidget,
    QVBoxLayout,
    QWidget,
)

from ..paths import APP_VERSION, assets_dir
from ..state import AppContext
from .auto_tasks_page import AutoTasksPage
from .editor_page import EditorPage
from .home_page import HomePage
from .my_tasks_page import MyTasksPage
from .settings_page import SettingsPage
from .widgets import confirm_dialog


class MainWindow(QMainWindow):
    def __init__(self, ctx: AppContext, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.ctx = ctx
        self.setWindowTitle("StarRailAxis 桌面端")
        self.resize(1340, 860)
        self.setMinimumSize(1080, 700)
        icon_path = assets_dir() / "icon.png"
        if icon_path.is_file():
            self.setWindowIcon(QIcon(str(icon_path)))

        root = QWidget()
        root.setObjectName("root")
        self.setCentralWidget(root)
        layout = QHBoxLayout(root)
        layout.setContentsMargins(0, 0, 0, 0)
        layout.setSpacing(0)

        # 侧边栏
        sidebar = QWidget()
        sidebar.setObjectName("sidebar")
        sidebar.setFixedWidth(212)
        side_layout = QVBoxLayout(sidebar)
        side_layout.setContentsMargins(16, 22, 16, 16)
        side_layout.setSpacing(6)

        brand_row = QHBoxLayout()
        brand_row.setSpacing(10)
        logo = QLabel()
        if icon_path.is_file():
            logo.setPixmap(
                QPixmap(str(icon_path)).scaled(
                    44,
                    44,
                    Qt.AspectRatioMode.KeepAspectRatio,
                    Qt.TransformationMode.SmoothTransformation,
                )
            )
        brand_row.addWidget(logo)
        brand_text = QVBoxLayout()
        brand_text.setSpacing(0)
        title = QLabel("StarRailAxis")
        title.setObjectName("appTitle")
        brand_text.addWidget(title)
        subtitle = QLabel("桌面端")
        subtitle.setObjectName("appSubtitle")
        brand_text.addWidget(subtitle)
        brand_row.addLayout(brand_text)
        brand_row.addStretch(1)
        side_layout.addLayout(brand_row)
        side_layout.addSpacing(18)

        self.nav_group = QButtonGroup(self)
        self.nav_group.setExclusive(True)
        self.nav_buttons: dict[str, QPushButton] = {}
        for key, text in (
            ("home", "首页"),
            ("autotasks", "自动任务"),
            ("mytasks", "我的任务"),
            ("editor", "任务编辑"),
            ("settings", "设置"),
        ):
            button = QPushButton(text)
            button.setObjectName("nav")
            button.setCheckable(True)
            button.setCursor(Qt.CursorShape.PointingHandCursor)
            button.clicked.connect(
                lambda _=False, page_key=key: self.show_page(page_key)
            )
            self.nav_group.addButton(button)
            self.nav_buttons[key] = button
            side_layout.addWidget(button)
        side_layout.addStretch(1)

        version = QLabel(f"版本 {APP_VERSION}")
        version.setObjectName("appSubtitle")
        side_layout.addWidget(version)
        self.framework_label = QLabel()
        self.framework_label.setObjectName("appSubtitle")
        self.framework_label.setWordWrap(True)
        side_layout.addWidget(self.framework_label)
        layout.addWidget(sidebar)

        # 页面
        self.stack = QStackedWidget()
        layout.addWidget(self.stack, 1)
        self.pages: dict[str, QWidget] = {
            "home": HomePage(ctx),
            "autotasks": AutoTasksPage(ctx),
            "mytasks": MyTasksPage(ctx),
            "editor": EditorPage(ctx),
            "settings": SettingsPage(ctx),
        }
        for page in self.pages.values():
            self.stack.addWidget(page)
        self.current_page_key: str | None = None

        self.home = self.pages["home"]
        self.auto_tasks = self.pages["autotasks"]
        self.my_tasks = self.pages["mytasks"]
        self.editor = self.pages["editor"]
        self.settings_page = self.pages["settings"]

        self.home.navigate.connect(lambda key: self.show_page(key))
        self.my_tasks.edit_requested.connect(self._edit_task)
        self.my_tasks.new_task_requested.connect(self._new_task)

        self._update_framework_label()

    def start(self) -> None:
        self.show_page("home")

    def _update_framework_label(self) -> None:
        from ..maa_engine import framework_version

        version = framework_version()
        self.framework_label.setText(
            f"MaaFramework {version}" if version else "MaaFramework 未检测到"
        )

    def show_page(self, key: str, task_id: str | None = None) -> None:
        if key not in self.pages:
            return
        if self.current_page_key == "editor" and key != "editor":
            self.editor.on_hide()
        page = self.pages[key]
        self.stack.setCurrentWidget(page)
        if key in self.nav_buttons:
            self.nav_buttons[key].blockSignals(True)
            self.nav_buttons[key].setChecked(True)
            self.nav_buttons[key].blockSignals(False)
        self.current_page_key = key
        if key == "editor":
            self.editor.on_show(task_id)
        else:
            page.on_show()  # type: ignore[attr-defined]

    def _edit_task(self, task_id: str) -> None:
        self.show_page("editor", task_id)

    def _new_task(self) -> None:
        self.show_page("editor")
        self.editor.create_task()

    def _active_jobs(self) -> list[str]:
        jobs: list[str] = []
        for name, page, attr in (
            ("任务编辑", self.editor, "_run_worker"),
            ("我的任务", self.my_tasks, "_worker"),
            ("自动任务", self.auto_tasks, "_worker"),
            ("首页", self.home, "_launch_worker"),
        ):
            worker = getattr(page, attr, None)
            if worker is not None and worker.isRunning():
                jobs.append(name)
        return jobs

    def closeEvent(self, event) -> None:  # noqa: N802
        jobs = self._active_jobs()
        if jobs:
            text = "以下页面还有后台任务在运行：\n" + "\n".join(
                f"· {name}" for name in jobs
            )
            if not confirm_dialog(
                self, "退出", text + "\n\n确定停止并退出吗？", "停止并退出"
            ):
                event.ignore()
                return
        self.editor.shutdown()
        self.my_tasks.shutdown()
        self.auto_tasks.shutdown()
        self.home.shutdown()
        event.accept()
