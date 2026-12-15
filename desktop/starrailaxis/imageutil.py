"""OpenCV/numpy 图像与 Qt 图像之间的转换。"""

from __future__ import annotations

import numpy as np
from PySide6.QtCore import QBuffer, QIODevice
from PySide6.QtGui import QImage


def bgr_to_qimage(array: np.ndarray) -> QImage:
    if array is None:
        return QImage()
    if array.ndim == 2:
        array = np.stack([array, array, array], axis=-1)
    if array.shape[2] == 4:
        array = array[:, :, :3]
    rgb = np.ascontiguousarray(array[:, :, ::-1])
    height, width = rgb.shape[:2]
    image = QImage(
        rgb.data, width, height, int(rgb.strides[0]), QImage.Format.Format_RGB888
    )
    return image.copy()


def qimage_to_png_bytes(image: QImage) -> bytes:
    buffer = QBuffer()
    buffer.open(QIODevice.OpenModeFlag.WriteOnly)
    image.save(buffer, "PNG")
    return bytes(buffer.data())


def crop_qimage(image: QImage, x: int, y: int, width: int, height: int) -> QImage:
    x = max(0, min(image.width() - 1, int(x)))
    y = max(0, min(image.height() - 1, int(y)))
    width = max(1, min(image.width() - x, int(width)))
    height = max(1, min(image.height() - y, int(height)))
    return image.copy(x, y, width, height)
