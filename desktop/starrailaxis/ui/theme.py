"""深色主题与全局样式。"""

from __future__ import annotations

from PySide6.QtGui import QColor, QFont, QFontDatabase, QPalette
from PySide6.QtWidgets import QApplication

BG = "#0E111A"
SIDEBAR = "#12151F"
CARD = "#171B28"
CARD_BORDER = "#242B3D"
FIELD = "#10131D"
TEXT = "#E6EAF5"
MUTED = "#8B93A7"
ACCENT = "#8B5CF6"
ACCENT_SOFT = "#2A2350"
SUCCESS = "#34D399"
WARN = "#FBBF24"
DANGER = "#F87171"


STYLESHEET = f"""
* {{
    color: {TEXT};
    font-size: 13px;
}}
QMainWindow, QDialog {{
    background: {BG};
}}
QWidget {{
    background: transparent;
}}
QWidget#root {{
    background: {BG};
}}
QWidget#sidebar {{
    background: {SIDEBAR};
    border-right: 1px solid {CARD_BORDER};
}}
QLabel#appTitle {{ font-size: 18px; font-weight: 700; color: #FFFFFF; }}
QLabel#appSubtitle {{ font-size: 11px; color: {MUTED}; }}
QLabel#pageTitle {{ font-size: 22px; font-weight: 700; color: #FFFFFF; }}
QLabel#sectionTitle {{ font-size: 15px; font-weight: 600; color: #FFFFFF; }}
QLabel#pageSubtitle {{ font-size: 13px; color: {MUTED}; }}
QLabel#muted {{ font-size: 12px; color: {MUTED}; }}
QLabel#hint {{ font-size: 12px; color: {MUTED}; }}
QLabel#statusGood {{ font-size: 12px; color: {SUCCESS}; }}
QLabel#statusWarn {{ font-size: 12px; color: {WARN}; }}
QLabel#statusError {{ font-size: 12px; color: {DANGER}; }}
QLabel#chipLabel {{ font-size: 12px; color: {MUTED}; }}
QFrame#card {{
    background: {CARD};
    border: 1px solid {CARD_BORDER};
    border-radius: 14px;
}}
QFrame#taskCard {{
    background: {CARD};
    border: 1px solid {CARD_BORDER};
    border-radius: 12px;
}}
QFrame#taskCard:hover {{ border-color: #3A4462; }}
QFrame#divider {{ background: {CARD_BORDER}; max-height: 1px; min-height: 1px; border: none; }}

QPushButton {{
    background: #1E2434;
    border: 1px solid #2C3550;
    border-radius: 8px;
    padding: 7px 14px;
    color: {TEXT};
}}
QPushButton:hover {{ background: #262E44; border-color: #3A4568; }}
QPushButton:pressed {{ background: #1A2030; }}
QPushButton:disabled {{ color: #5C6478; background: #161A26; border-color: #20263A; }}
QPushButton#primary {{
    background: {ACCENT};
    border-color: {ACCENT};
    color: #FFFFFF;
    font-weight: 600;
}}
QPushButton#primary:hover {{ background: #9D7BFF; border-color: #9D7BFF; }}
QPushButton#primary:disabled {{ background: #3A3260; border-color: #3A3260; color: #A99BC9; }}
QPushButton#danger {{ color: #FFB4B4; border-color: #4A2B33; }}
QPushButton#danger:hover {{ background: #3A2027; border-color: #7F3A47; }}
QPushButton#link {{
    background: transparent;
    border: none;
    color: #B99CFF;
    padding: 4px 6px;
    text-align: left;
}}
QPushButton#link:hover {{ color: #D6C6FF; }}
QPushButton#chip {{
    border-radius: 15px;
    padding: 5px 16px;
    background: #1A1F2E;
    border: 1px solid #2A3148;
    color: #C3CAD9;
}}
QPushButton#chip:hover {{ border-color: #4B3E7A; }}
QPushButton#chip:checked {{
    background: {ACCENT_SOFT};
    border-color: {ACCENT};
    color: #E2D8FF;
    font-weight: 600;
}}
QPushButton#chip:disabled {{ color: #5C6478; }}
QPushButton#nav {{
    text-align: left;
    padding: 10px 14px;
    border: none;
    border-radius: 10px;
    background: transparent;
    color: #A6AFC4;
    font-size: 14px;
}}
QPushButton#nav:hover {{ background: #1A1F2E; color: #FFFFFF; }}
QPushButton#nav:checked {{
    background: #241F42;
    color: #D5C8FF;
    font-weight: 600;
}}
QPushButton#iconButton {{
    padding: 5px 9px;
    border-radius: 7px;
    font-size: 12px;
}}
QPushButton#recordButton:checked {{
    background: #3A2027;
    border-color: #A34B5D;
    color: #FFD0D0;
}}

QLineEdit, QComboBox, QSpinBox, QDoubleSpinBox, QPlainTextEdit, QTextEdit {{
    background: {FIELD};
    border: 1px solid #2A3145;
    border-radius: 8px;
    padding: 6px 9px;
    color: {TEXT};
    selection-background-color: {ACCENT};
    selection-color: #FFFFFF;
}}
QLineEdit:focus, QComboBox:focus, QSpinBox:focus, QDoubleSpinBox:focus, QPlainTextEdit:focus {{
    border-color: {ACCENT};
}}
QLineEdit:disabled, QComboBox:disabled {{ color: #6B7387; }}
QComboBox::drop-down {{ border: none; width: 22px; }}
QComboBox QAbstractItemView {{
    background: #171B28;
    border: 1px solid #2A3145;
    selection-background-color: {ACCENT_SOFT};
    outline: 0;
}}
QPlainTextEdit#log {{
    font-family: "Consolas", "Cascadia Mono", "DejaVu Sans Mono", monospace;
    font-size: 12px;
    color: #B9C2D6;
    background: #0B0E16;
}}
QListWidget {{
    background: {FIELD};
    border: 1px solid #2A3145;
    border-radius: 10px;
    padding: 4px;
    outline: 0;
}}
QListWidget::item {{ padding: 8px; border-radius: 6px; }}
QListWidget::item:hover {{ background: #1B2132; }}
QListWidget::item:selected {{ background: {ACCENT_SOFT}; color: #EEE8FF; }}
QCheckBox {{ spacing: 8px; }}
QCheckBox::indicator {{
    width: 16px;
    height: 16px;
    border-radius: 4px;
    border: 1px solid #3A4462;
    background: {FIELD};
}}
QCheckBox::indicator:checked {{
    background: {ACCENT};
    border-color: {ACCENT};
}}
QToolTip {{
    background: #1E2434;
    color: {TEXT};
    border: 1px solid #3A4462;
    padding: 5px;
}}
QScrollBar:vertical {{ background: transparent; width: 10px; margin: 2px; }}
QScrollBar::handle:vertical {{ background: #2E3750; border-radius: 5px; min-height: 30px; }}
QScrollBar::handle:vertical:hover {{ background: #3E4A6C; }}
QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {{ height: 0; }}
QScrollBar:horizontal {{ background: transparent; height: 10px; margin: 2px; }}
QScrollBar::handle:horizontal {{ background: #2E3750; border-radius: 5px; min-width: 30px; }}
QScrollBar::add-line:horizontal, QScrollBar::sub-line:horizontal {{ width: 0; }}
QScrollArea {{ border: none; background: transparent; }}
QScrollArea > QWidget > QWidget {{ background: transparent; }}
QSplitter::handle {{ background: transparent; }}
"""


def apply_theme(app: QApplication) -> None:
    app.setStyle("Fusion")
    palette = QPalette()
    palette.setColor(QPalette.ColorRole.Window, QColor(BG))
    palette.setColor(QPalette.ColorRole.WindowText, QColor(TEXT))
    palette.setColor(QPalette.ColorRole.Base, QColor(FIELD))
    palette.setColor(QPalette.ColorRole.AlternateBase, QColor(CARD))
    palette.setColor(QPalette.ColorRole.Text, QColor(TEXT))
    palette.setColor(QPalette.ColorRole.Button, QColor("#1E2434"))
    palette.setColor(QPalette.ColorRole.ButtonText, QColor(TEXT))
    palette.setColor(QPalette.ColorRole.Highlight, QColor(ACCENT))
    palette.setColor(QPalette.ColorRole.HighlightedText, QColor("#FFFFFF"))
    palette.setColor(QPalette.ColorRole.ToolTipBase, QColor("#1E2434"))
    palette.setColor(QPalette.ColorRole.ToolTipText, QColor(TEXT))
    app.setPalette(palette)
    app.setStyleSheet(STYLESHEET)

    families = set(QFontDatabase.families())
    for name in (
        "Microsoft YaHei UI",
        "Microsoft YaHei",
        "PingFang SC",
        "Noto Sans CJK SC",
        "WenQuanYi Micro Hei",
    ):
        if name in families:
            font = QFont(name)
            font.setPointSize(10)
            app.setFont(font)
            break
