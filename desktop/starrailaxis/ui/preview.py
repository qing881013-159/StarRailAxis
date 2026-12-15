"""预览、裁剪与全屏预览组件。"""

from __future__ import annotations

import math
import time

from PySide6.QtCore import QPointF, QRect, QRectF, Qt, Signal
from PySide6.QtGui import QColor, QImage, QPainter, QPainterPath, QPen
from PySide6.QtWidgets import (
    QDialog,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QPushButton,
    QSizePolicy,
    QVBoxLayout,
    QWidget,
)

from ..imageutil import crop_qimage, qimage_to_png_bytes


def _aspect_rect(image: QImage, widget: QWidget) -> QRectF:
    if image.isNull() or widget.width() <= 0 or widget.height() <= 0:
        return QRectF()
    scaled = image.size().scaled(widget.size(), Qt.AspectRatioMode.KeepAspectRatio)
    x = (widget.width() - scaled.width()) / 2.0
    y = (widget.height() - scaled.height()) / 2.0
    return QRectF(x, y, scaled.width(), scaled.height())


class PreviewWidget(QWidget):
    """显示游戏画面；开启录制滑动后，鼠标拖拽可录成滑动步骤。"""

    swipe_recorded = Signal(float, float, float, float, int)

    def __init__(self, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setMinimumSize(420, 240)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)
        self._image = QImage()
        self._message = (
            "未找到游戏窗口\n请先在设置里配置游戏路径并启动游戏，或点击“刷新”"
        )
        self._recording = False
        self._drag_start: QPointF | None = None
        self._drag_current: QPointF | None = None
        self._drag_started_at = 0.0

    def set_image(self, image: QImage) -> None:
        self._image = image
        self._message = ""
        self.update()

    def set_message(self, text: str) -> None:
        self._image = QImage()
        self._message = text
        self.update()

    def set_recording(self, enabled: bool) -> None:
        self._recording = enabled
        self._drag_start = None
        self._drag_current = None
        self.setCursor(
            Qt.CursorShape.CrossCursor if enabled else Qt.CursorShape.ArrowCursor
        )
        self.update()

    def _image_rect(self) -> QRectF:
        return _aspect_rect(self._image, self)

    def _normalized(self, pos: QPointF) -> QPointF | None:
        rect = self._image_rect()
        if rect.isEmpty() or not rect.contains(pos):
            return None
        return QPointF(
            (pos.x() - rect.x()) / rect.width(),
            (pos.y() - rect.y()) / rect.height(),
        )

    def mousePressEvent(self, event) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton and self._recording:
            norm = self._normalized(event.position())
            if norm is not None:
                self._drag_start = norm
                self._drag_current = norm
                self._drag_started_at = time.monotonic()
                self.update()
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event) -> None:  # noqa: N802
        if self._drag_start is not None and self._recording:
            norm = self._normalized(event.position())
            if norm is None:
                rect = self._image_rect()
                norm = QPointF(
                    min(
                        1.0,
                        max(
                            0.0,
                            (event.position().x() - rect.x()) / max(1.0, rect.width()),
                        ),
                    ),
                    min(
                        1.0,
                        max(
                            0.0,
                            (event.position().y() - rect.y()) / max(1.0, rect.height()),
                        ),
                    ),
                )
            self._drag_current = norm
            self.update()
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton and self._drag_start is not None:
            start = self._drag_start
            norm = self._normalized(event.position())
            if norm is None:
                rect = self._image_rect()
                norm = QPointF(
                    min(
                        1.0,
                        max(
                            0.0,
                            (event.position().x() - rect.x()) / max(1.0, rect.width()),
                        ),
                    ),
                    min(
                        1.0,
                        max(
                            0.0,
                            (event.position().y() - rect.y()) / max(1.0, rect.height()),
                        ),
                    ),
                )
            duration = int((time.monotonic() - self._drag_started_at) * 1000)
            duration = min(2000, max(80, duration))
            self._drag_start = None
            self._drag_current = None
            self.update()
            if self._recording and not self._image.isNull():
                dx = (norm.x() - start.x()) * self._image.width()
                dy = (norm.y() - start.y()) * self._image.height()
                if math.hypot(dx, dy) >= max(4.0, self._image.width() * 0.02):
                    self.swipe_recorded.emit(
                        start.x(), start.y(), norm.x(), norm.y(), duration
                    )
        super().mouseReleaseEvent(event)

    def paintEvent(self, event) -> None:  # noqa: N802
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        frame = QRectF(0.5, 0.5, self.width() - 1, self.height() - 1)
        painter.fillRect(frame, QColor("#0B0E16"))
        if self._image.isNull():
            painter.setPen(QColor("#2A3145"))
            painter.drawRoundedRect(frame, 10, 10)
            painter.setPen(QColor("#8B93A7"))
            painter.drawText(
                self.rect().adjusted(28, 28, -28, -28),
                Qt.AlignmentFlag.AlignCenter | Qt.TextFlag.TextWordWrap,
                self._message,
            )
            painter.end()
            return

        rect = self._image_rect()
        painter.drawImage(rect, self._image)
        painter.setPen(QPen(QColor("#2A3145"), 1))
        painter.drawRect(rect)
        if self._recording:
            painter.setPen(
                QPen(QColor(self._drag_start is not None and "#F87171" or "#8B5CF6"), 1)
            )
            painter.drawRect(rect)
        if self._drag_start is not None and self._drag_current is not None:
            start = QPointF(
                rect.x() + self._drag_start.x() * rect.width(),
                rect.y() + self._drag_start.y() * rect.height(),
            )
            end = QPointF(
                rect.x() + self._drag_current.x() * rect.width(),
                rect.y() + self._drag_current.y() * rect.height(),
            )
            pen = QPen(QColor("#F87171"), 3)
            painter.setPen(pen)
            painter.drawLine(start, end)
            painter.setBrush(QColor("#F87171"))
            painter.drawEllipse(start, 6, 6)
            painter.setBrush(QColor("#FFFFFF"))
            painter.drawEllipse(end, 4, 4)
        painter.end()


class CropWidget(QWidget):
    """显示截图并允许框选裁剪区域。

    选区以原始图像像素保存。空白处拖拽新建选区，选区内部拖拽移动，
    四角拖拽缩放；点“重选”可清空后重新框选。
    """

    selection_changed = Signal()

    _HANDLE_RADIUS = 10.0

    def __init__(self, image: QImage, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self._image = image
        self._selection: QRect | None = None
        self._drag_mode: str | None = None
        self._drag_start: QPointF | None = None
        self._drag_corner: int | None = None
        self._drag_base: QRect | None = None
        self._move_offset = QPointF()
        self._resize_anchor = QPointF()
        self.setMinimumSize(560, 300)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)
        self.setMouseTracking(True)
        self.setCursor(Qt.CursorShape.CrossCursor)

    def selection(self) -> QRect:
        return QRect(self._selection) if self._selection is not None else QRect()

    def reset_selection(self) -> None:
        self._selection = None
        self._drag_mode = None
        self.update()
        self.selection_changed.emit()

    def _image_rect(self) -> QRectF:
        return _aspect_rect(self._image, self)

    def _to_image(self, pos: QPointF) -> QPointF | None:
        rect = self._image_rect()
        if rect.isEmpty():
            return None
        x = min(1.0, max(0.0, (pos.x() - rect.x()) / rect.width()))
        y = min(1.0, max(0.0, (pos.y() - rect.y()) / rect.height()))
        return QPointF(x * self._image.width(), y * self._image.height())

    def _image_to_widget(self, x: float, y: float) -> QPointF:
        rect = self._image_rect()
        return QPointF(
            rect.x() + x / self._image.width() * rect.width(),
            rect.y() + y / self._image.height() * rect.height(),
        )

    def _selection_widget_rect(self) -> QRectF:
        if self._selection is None:
            return QRectF()
        top_left = self._image_to_widget(self._selection.x(), self._selection.y())
        bottom_right = self._image_to_widget(
            self._selection.x() + self._selection.width(),
            self._selection.y() + self._selection.height(),
        )
        return QRectF(top_left, bottom_right)

    def _hit_test(self, pos: QPointF) -> tuple[str, int | None]:
        sel_rect = self._selection_widget_rect()
        if sel_rect.isEmpty():
            return "new", None
        corners = [
            sel_rect.topLeft(),
            sel_rect.topRight(),
            sel_rect.bottomLeft(),
            sel_rect.bottomRight(),
        ]
        for index, corner in enumerate(corners):
            if (
                abs(pos.x() - corner.x()) <= self._HANDLE_RADIUS
                and abs(pos.y() - corner.y()) <= self._HANDLE_RADIUS
            ):
                return "resize", index
        if sel_rect.contains(pos):
            return "move", None
        return "new", None

    def mousePressEvent(self, event) -> None:  # noqa: N802
        if event.button() != Qt.MouseButton.LeftButton:
            super().mousePressEvent(event)
            return
        point = self._to_image(event.position())
        if point is None:
            super().mousePressEvent(event)
            return
        mode, corner = self._hit_test(event.position())
        self._drag_mode = mode
        self._drag_start = point
        self._drag_corner = corner
        self._drag_base = (
            QRect(self._selection) if self._selection is not None else None
        )
        if mode == "new":
            self._selection = QRect(int(point.x()), int(point.y()), 0, 0)
        elif mode == "move" and self._selection is not None:
            self._move_offset = QPointF(
                point.x() - self._selection.x(), point.y() - self._selection.y()
            )
        elif mode == "resize" and self._selection is not None and corner is not None:
            sel = self._selection
            anchors = {
                0: QPointF(sel.x() + sel.width(), sel.y() + sel.height()),
                1: QPointF(sel.x(), sel.y() + sel.height()),
                2: QPointF(sel.x() + sel.width(), sel.y()),
                3: QPointF(sel.x(), sel.y()),
            }
            self._resize_anchor = anchors[corner]
        self.update()
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event) -> None:  # noqa: N802
        if self._drag_start is None:
            mode, corner = self._hit_test(event.position())
            if mode == "resize":
                cursor = (
                    Qt.CursorShape.SizeFDiagCursor
                    if corner in (0, 3)
                    else Qt.CursorShape.SizeBDiagCursor
                )
            elif mode == "move":
                cursor = Qt.CursorShape.SizeAllCursor
            else:
                cursor = Qt.CursorShape.CrossCursor
            self.setCursor(cursor)
            super().mouseMoveEvent(event)
            return

        point = self._to_image(event.position())
        if point is not None and self._drag_mode is not None:
            if self._drag_mode == "new" and self._drag_start is not None:
                self._selection = QRect(
                    int(min(self._drag_start.x(), point.x())),
                    int(min(self._drag_start.y(), point.y())),
                    max(1, int(abs(point.x() - self._drag_start.x()))),
                    max(1, int(abs(point.y() - self._drag_start.y()))),
                )
            elif self._drag_mode == "move" and self._drag_base is not None:
                new_x = point.x() - self._move_offset.x()
                new_y = point.y() - self._move_offset.y()
                new_x = min(
                    max(0.0, new_x),
                    max(0.0, self._image.width() - self._drag_base.width()),
                )
                new_y = min(
                    max(0.0, new_y),
                    max(0.0, self._image.height() - self._drag_base.height()),
                )
                self._selection = QRect(
                    int(new_x),
                    int(new_y),
                    self._drag_base.width(),
                    self._drag_base.height(),
                )
            elif self._drag_mode == "resize":
                left = int(min(point.x(), self._resize_anchor.x()))
                top = int(min(point.y(), self._resize_anchor.y()))
                right = int(max(point.x(), self._resize_anchor.x()))
                bottom = int(max(point.y(), self._resize_anchor.y()))
                self._selection = QRect(
                    left, top, max(1, right - left), max(1, bottom - top)
                )
            self.update()
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event) -> None:  # noqa: N802
        if event.button() == Qt.MouseButton.LeftButton and self._drag_mode is not None:
            if self._selection is not None and (
                self._selection.width() < 6 or self._selection.height() < 6
            ):
                self._selection = None
            self._drag_mode = None
            self._drag_start = None
            self._drag_corner = None
            self._drag_base = None
            self.selection_changed.emit()
            self.update()
        super().mouseReleaseEvent(event)

    def paintEvent(self, event) -> None:  # noqa: N802
        painter = QPainter(self)
        painter.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        painter.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        painter.fillRect(self.rect(), QColor("#0B0E16"))
        rect = self._image_rect()
        if rect.isEmpty():
            painter.end()
            return
        painter.drawImage(rect, self._image)

        sel_rect = self._selection_widget_rect()
        if not sel_rect.isEmpty():
            mask = QPainterPath()
            mask.addRect(rect)
            inner = QPainterPath()
            inner.addRect(sel_rect)
            painter.fillPath(mask.subtracted(inner), QColor(0, 0, 0, 150))
            painter.setPen(QPen(QColor("#8B5CF6"), 2))
            painter.drawRect(sel_rect)

            painter.setBrush(QColor("#8B5CF6"))
            painter.setPen(Qt.PenStyle.NoPen)
            for corner in (
                sel_rect.topLeft(),
                sel_rect.topRight(),
                sel_rect.bottomLeft(),
                sel_rect.bottomRight(),
            ):
                painter.drawRect(QRectF(corner.x() - 4, corner.y() - 4, 8, 8))
        painter.end()


class CropDialog(QDialog):
    """截图裁剪对话框，确认后返回模板名与 PNG 数据。"""

    def __init__(self, image: QImage, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setWindowTitle("截图裁剪")
        self.setModal(True)
        self.resize(980, 720)
        self._image = image
        self.result_data: tuple[str, bytes, int, int] | None = None

        layout = QVBoxLayout(self)
        layout.setContentsMargins(16, 16, 16, 16)
        layout.setSpacing(10)

        title = QLabel("截图裁剪")
        title.setObjectName("sectionTitle")
        layout.addWidget(title)
        hint = QLabel(
            "在画面上按住鼠标拖拽出裁剪区域；拖动选区内部可移动，拖动四角可缩放。"
        )
        hint.setObjectName("hint")
        layout.addWidget(hint)

        self.crop_widget = CropWidget(image)
        self.crop_widget.selection_changed.connect(self._update_info)
        layout.addWidget(self.crop_widget, 1)

        bottom = QHBoxLayout()
        bottom.setSpacing(8)
        bottom.addWidget(QLabel("模板名"))
        self.name_edit = QLineEdit("模板")
        self.name_edit.setMaximumWidth(220)
        bottom.addWidget(self.name_edit)
        self.info_label = QLabel()
        self.info_label.setObjectName("muted")
        bottom.addWidget(self.info_label, 1)
        reset_button = QPushButton("重选")
        reset_button.clicked.connect(self.crop_widget.reset_selection)
        bottom.addWidget(reset_button)
        cancel_button = QPushButton("取消")
        cancel_button.clicked.connect(self.reject)
        bottom.addWidget(cancel_button)
        self.save_button = QPushButton("保存并添加步骤")
        self.save_button.setObjectName("primary")
        self.save_button.setDefault(True)
        self.save_button.clicked.connect(self._save)
        bottom.addWidget(self.save_button)
        layout.addLayout(bottom)
        self._update_info()

    def _update_info(self) -> None:
        selection = self.crop_widget.selection()
        if selection.isNull() or selection.width() < 2 or selection.height() < 2:
            self.info_label.setText(
                f"尚未框选：在画面上拖拽出裁剪区域（原图 {self._image.width()} × {self._image.height()}）"
            )
            self.save_button.setEnabled(False)
            return
        self.save_button.setEnabled(True)
        self.info_label.setText(
            f"选区 {selection.x()},{selection.y()} · {selection.width()} × {selection.height()} 像素"
            f"（原图 {self._image.width()} × {self._image.height()}）"
        )

    def _save(self) -> None:
        selection = self.crop_widget.selection()
        if selection.isNull() or selection.width() < 2 or selection.height() < 2:
            self.info_label.setText("请先在画面上拖拽框选区域")
            return
        cropped = crop_qimage(
            self._image,
            selection.x(),
            selection.y(),
            selection.width(),
            selection.height(),
        )
        name = self.name_edit.text().strip() or "模板"
        self.result_data = (
            name,
            qimage_to_png_bytes(cropped),
            cropped.width(),
            cropped.height(),
        )
        self.accept()


class FullscreenPreview(QDialog):
    """全屏预览窗口，支持截图裁剪与录制滑动。"""

    crop_requested = Signal()
    swipe_recorded = Signal(float, float, float, float, int)
    recording_changed = Signal(bool)

    def __init__(self, parent: QWidget | None = None) -> None:
        super().__init__(parent)
        self.setWindowTitle("StarRailAxis · 全屏预览")
        self.setModal(False)
        self.resize(1280, 760)
        layout = QVBoxLayout(self)
        layout.setContentsMargins(12, 12, 12, 12)
        layout.setSpacing(8)

        bar = QHBoxLayout()
        bar.setSpacing(8)
        title = QLabel("实时预览")
        title.setObjectName("sectionTitle")
        bar.addWidget(title)
        self.status_label = QLabel()
        self.status_label.setObjectName("muted")
        bar.addWidget(self.status_label, 1)
        self.crop_button = QPushButton("截图裁剪")
        self.crop_button.setObjectName("iconButton")
        self.crop_button.clicked.connect(self.crop_requested.emit)
        bar.addWidget(self.crop_button)
        self.record_button = QPushButton("录制滑动")
        self.record_button.setObjectName("recordButton")
        self.record_button.setCheckable(True)
        self.record_button.setObjectName("recordButton")
        self.record_button.toggled.connect(self.recording_changed.emit)
        bar.addWidget(self.record_button)
        exit_button = QPushButton("退出全屏")
        exit_button.setObjectName("iconButton")
        exit_button.clicked.connect(self.close)
        bar.addWidget(exit_button)
        layout.addLayout(bar)

        self.preview = PreviewWidget()
        self.preview.swipe_recorded.connect(self.swipe_recorded.emit)
        layout.addWidget(self.preview, 1)

    def set_image(self, image: QImage) -> None:
        self.preview.set_image(image)

    def set_message(self, text: str) -> None:
        self.preview.set_message(text)

    def set_recording(self, enabled: bool) -> None:
        self.record_button.blockSignals(True)
        self.record_button.setChecked(enabled)
        self.record_button.blockSignals(False)
        self.preview.set_recording(enabled)

    def keyPressEvent(self, event) -> None:  # noqa: N802
        if event.key() == Qt.Key.Key_Escape:
            self.close()
            return
        super().keyPressEvent(event)
