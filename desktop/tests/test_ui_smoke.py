import os

import pytest

pytest.importorskip("PySide6")

os.environ.setdefault("QT_QPA_PLATFORM", "offscreen")


@pytest.fixture
def app_state(tmp_path, monkeypatch):
    monkeypatch.setenv("STARRAILAXIS_HOME", str(tmp_path / "home"))
    from starrailaxis import paths
    from starrailaxis.settings import AppSettings
    from starrailaxis.state import AppContext
    from starrailaxis.store import UserTaskStore

    paths.ensure_dirs()
    return AppContext(settings=AppSettings.load(), store=UserTaskStore())


def test_main_window_pages(app_state):
    from PySide6.QtWidgets import QApplication

    from starrailaxis.ui.main_window import MainWindow
    from starrailaxis.ui.theme import apply_theme

    app = QApplication.instance() or QApplication([])
    apply_theme(app)
    window = MainWindow(app_state)
    window.start()
    for key in ("home", "autotasks", "mytasks", "editor", "settings", "home"):
        window.show_page(key)
        app.processEvents()
    window.close()
    app.processEvents()
