"""应用入口。"""

from __future__ import annotations

import sys

from PySide6.QtCore import Qt, QTimer
from PySide6.QtGui import QIcon, QPixmap
from PySide6.QtWidgets import QApplication, QSplashScreen

from . import paths
from .settings import AppSettings
from .state import AppContext
from .store import UserTaskStore
from .ui.main_window import MainWindow
from .ui.theme import apply_theme


def main() -> int:
    app = QApplication(sys.argv)
    app.setApplicationName("StarRailAxis")
    app.setApplicationDisplayName("StarRailAxis 桌面端")
    app.setOrganizationName("StarRailAxis")
    paths.ensure_dirs()

    icon_path = paths.assets_dir() / "icon.png"
    if icon_path.is_file():
        app.setWindowIcon(QIcon(str(icon_path)))
    apply_theme(app)

    settings = AppSettings.load()
    store = UserTaskStore()
    ctx = AppContext(settings=settings, store=store)

    splash = None
    splash_path = paths.assets_dir() / "splash.jpg"
    if splash_path.is_file():
        pixmap = QPixmap(str(splash_path))
        if not pixmap.isNull():
            scaled = pixmap.scaledToHeight(
                640, Qt.TransformationMode.SmoothTransformation
            )
            splash = QSplashScreen(scaled)
            splash.show()
            splash.showMessage(
                "StarRailAxis 桌面端 · 正在启动",
                Qt.AlignmentFlag.AlignBottom | Qt.AlignmentFlag.AlignHCenter,
                Qt.GlobalColor.white,
            )
            app.processEvents()

    window = MainWindow(ctx)

    def reveal() -> None:
        if splash is not None:
            splash.finish(window)
        window.show()
        window.start()

    if splash is not None:
        QTimer.singleShot(1200, reveal)
    else:
        reveal()

    return app.exec()
