package com.aliothmoon.maafw.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_CROP_ZOOM = 8f
private const val DEFAULT_CROP_INSET = 0.10f

internal enum class CropHandle {
    TOP_LEFT,
    TOP,
    TOP_RIGHT,
    RIGHT,
    BOTTOM_RIGHT,
    BOTTOM,
    BOTTOM_LEFT,
    LEFT,
}

/**
 * 裁剪画布的几何与手势状态。
 *
 * 坐标系以画布（Canvas）像素为准：
 * - [baseRect] 是整张图片按比例适应画布后的矩形；
 * - [cropRect] 是裁剪框（始终在 [baseRect] 内）；
 * - [scale] / [translation] 表示图片在裁剪框下的平移/缩放，图片不能被移出裁剪框。
 */
internal class CropImageState {
    var canvasSize by mutableStateOf(IntSize.Zero)
        private set
    var imageSize by mutableStateOf(IntSize.Zero)
        private set
    var baseRect by mutableStateOf(Rect.Zero)
        private set
    var cropRect by mutableStateOf(Rect.Zero)
        private set
    var scale by mutableStateOf(1f)
        private set
    var translation by mutableStateOf(Offset.Zero)
        private set

    val imageRect: Rect
        get() = Rect(
            left = baseRect.left + translation.x,
            top = baseRect.top + translation.y,
            right = baseRect.left + translation.x + baseRect.width * scale,
            bottom = baseRect.top + translation.y + baseRect.height * scale,
        )

    fun updateCanvasSize(size: IntSize, bitmapSize: IntSize) {
        if (size.width <= 0 || size.height <= 0 || bitmapSize.width <= 0 || bitmapSize.height <= 0) {
            return
        }
        if (size == canvasSize && bitmapSize == imageSize) return

        val oldBase = baseRect
        val oldCrop = cropRect
        canvasSize = size
        imageSize = bitmapSize

        val fit = min(
            size.width.toFloat() / bitmapSize.width,
            size.height.toFloat() / bitmapSize.height,
        )
        val width = bitmapSize.width * fit
        val height = bitmapSize.height * fit
        val left = (size.width - width) / 2f
        val top = (size.height - height) / 2f
        baseRect = Rect(left, top, left + width, top + height)

        if (oldBase.width > 0f && oldBase.height > 0f && oldCrop.width > 0f && oldCrop.height > 0f) {
            // 布局尺寸变化（例如键盘弹出）时保留用户选区的相对位置，避免裁剪框跳回默认。
            val l = (oldCrop.left - oldBase.left) / oldBase.width
            val t = (oldCrop.top - oldBase.top) / oldBase.height
            val r = (oldCrop.right - oldBase.left) / oldBase.width
            val b = (oldCrop.bottom - oldBase.top) / oldBase.height
            val normalized = Rect(
                baseRect.left + l.coerceIn(0f, 1f) * baseRect.width,
                baseRect.top + t.coerceIn(0f, 1f) * baseRect.height,
                baseRect.left + r.coerceIn(0f, 1f) * baseRect.width,
                baseRect.top + b.coerceIn(0f, 1f) * baseRect.height,
            )
            cropRect = if (normalized.width < 1f || normalized.height < 1f) defaultCrop() else normalized
        } else {
            cropRect = defaultCrop()
        }
        // 画布比例变化后图片的旧变换没有意义，回到完整显示。
        scale = 1f
        translation = Offset.Zero
    }

    private fun defaultCrop(): Rect = Rect(
        baseRect.left + baseRect.width * DEFAULT_CROP_INSET,
        baseRect.top + baseRect.height * DEFAULT_CROP_INSET,
        baseRect.right - baseRect.width * DEFAULT_CROP_INSET,
        baseRect.bottom - baseRect.height * DEFAULT_CROP_INSET,
    )

    /** 重置裁剪框与图片缩放到打开对话框时的状态。 */
    fun reset() {
        scale = 1f
        translation = Offset.Zero
        cropRect = defaultCrop()
    }

    /** 选中整张图片。 */
    fun selectFullImage() {
        scale = 1f
        translation = Offset.Zero
        cropRect = baseRect
    }

    fun hitHandle(position: Offset, radius: Float): CropHandle? {
        val crop = cropRect
        if (crop.width <= 0f) return null
        val centerX = crop.center.x
        val centerY = crop.center.y
        val candidates = listOf(
            CropHandle.TOP_LEFT to crop.topLeft,
            CropHandle.TOP to Offset(centerX, crop.top),
            CropHandle.TOP_RIGHT to crop.topRight,
            CropHandle.RIGHT to Offset(crop.right, centerY),
            CropHandle.BOTTOM_RIGHT to crop.bottomRight,
            CropHandle.BOTTOM to Offset(centerX, crop.bottom),
            CropHandle.BOTTOM_LEFT to crop.bottomLeft,
            CropHandle.LEFT to Offset(crop.left, centerY),
        )
        // 角落优先于边中点，避免在小裁剪框上误判。
        for ((handle, point) in candidates.filter { it.first == CropHandle.TOP_LEFT || it.first == CropHandle.TOP_RIGHT || it.first == CropHandle.BOTTOM_LEFT || it.first == CropHandle.BOTTOM_RIGHT } + candidates.filter { it.first == CropHandle.TOP || it.first == CropHandle.BOTTOM || it.first == CropHandle.LEFT || it.first == CropHandle.RIGHT }) {
            if (hypot(position.x - point.x, position.y - point.y) <= radius) return handle
        }
        return null
    }

    fun moveCrop(startCrop: Rect, delta: Offset) {
        if (startCrop.width <= 0f) return
        val maxLeft = (baseRect.right - startCrop.width).coerceAtLeast(baseRect.left)
        val maxTop = (baseRect.bottom - startCrop.height).coerceAtLeast(baseRect.top)
        val left = (startCrop.left + delta.x).coerceIn(baseRect.left, maxLeft)
        val top = (startCrop.top + delta.y).coerceIn(baseRect.top, maxTop)
        cropRect = Rect(left, top, left + startCrop.width, top + startCrop.height)
        constrainTranslation()
    }

    fun resize(handle: CropHandle, startCrop: Rect, delta: Offset, minSize: Float) {
        if (startCrop.width <= 0f) return
        var left = startCrop.left
        var top = startCrop.top
        var right = startCrop.right
        var bottom = startCrop.bottom

        when (handle) {
            CropHandle.TOP_LEFT -> {
                left += delta.x
                top += delta.y
            }
            CropHandle.TOP -> top += delta.y
            CropHandle.TOP_RIGHT -> {
                right += delta.x
                top += delta.y
            }
            CropHandle.RIGHT -> right += delta.x
            CropHandle.BOTTOM_RIGHT -> {
                right += delta.x
                bottom += delta.y
            }
            CropHandle.BOTTOM -> bottom += delta.y
            CropHandle.BOTTOM_LEFT -> {
                left += delta.x
                bottom += delta.y
            }
            CropHandle.LEFT -> left += delta.x
        }

        when (handle) {
            CropHandle.TOP_LEFT, CropHandle.BOTTOM_LEFT, CropHandle.LEFT ->
                left = left.coerceIn(baseRect.left, (right - minSize).coerceAtLeast(baseRect.left))
            CropHandle.TOP_RIGHT, CropHandle.BOTTOM_RIGHT, CropHandle.RIGHT ->
                right = right.coerceIn((left + minSize).coerceAtMost(baseRect.right), baseRect.right)
            else -> Unit
        }
        when (handle) {
            CropHandle.TOP_LEFT, CropHandle.TOP_RIGHT, CropHandle.TOP ->
                top = top.coerceIn(baseRect.top, (bottom - minSize).coerceAtLeast(baseRect.top))
            CropHandle.BOTTOM_LEFT, CropHandle.BOTTOM_RIGHT, CropHandle.BOTTOM ->
                bottom = bottom.coerceIn((top + minSize).coerceAtMost(baseRect.bottom), baseRect.bottom)
            else -> Unit
        }
        cropRect = Rect(left, top, right, bottom)
        constrainTranslation()
    }

    /**
     * 处理图片的平移/缩放。centroid 用当前/上一帧的相对位置，保证双指缩放时
     * 指下的图片内容不漂移；单指拖动时 zoom=1，退化为平移。
     */
    fun transform(zoom: Float, previousCentroid: Offset, currentCentroid: Offset) {
        if (baseRect.width <= 0f || scale <= 0f) return
        val newScale = (scale * zoom).coerceIn(1f, MAX_CROP_ZOOM)
        val imageLeft = baseRect.left + translation.x
        val imageTop = baseRect.top + translation.y
        val contentX = (previousCentroid.x - imageLeft) / scale
        val contentY = (previousCentroid.y - imageTop) / scale
        val newImageLeft = currentCentroid.x - contentX * newScale
        val newImageTop = currentCentroid.y - contentY * newScale
        scale = newScale
        translation = Offset(newImageLeft - baseRect.left, newImageTop - baseRect.top)
        constrainTranslation()
    }

    private fun constrainTranslation() {
        if (cropRect.width <= 0f || baseRect.width <= 0f) return
        val imageWidth = baseRect.width * scale
        val imageHeight = baseRect.height * scale
        val minX = cropRect.right - baseRect.left - imageWidth
        val maxX = cropRect.left - baseRect.left
        val minY = cropRect.bottom - baseRect.top - imageHeight
        val maxY = cropRect.top - baseRect.top
        translation = Offset(
            translation.x.coerceIn(minOf(minX, maxX), maxOf(minX, maxX)),
            translation.y.coerceIn(minOf(minY, maxY), maxOf(minY, maxY)),
        )
    }

    /** 视图坐标中的裁剪框 → 原图像素坐标。 */
    fun sourceRect(bitmap: Bitmap): IntRect? {
        if (baseRect.width <= 0f || scale <= 0f || cropRect.width <= 0f) return null
        val totalScale = baseRect.width / bitmap.width * scale
        if (totalScale <= 0f) return null
        val imageLeft = baseRect.left + translation.x
        val imageTop = baseRect.top + translation.y
        val left = ((cropRect.left - imageLeft) / totalScale).roundToInt()
            .coerceIn(0, bitmap.width - 1)
        val top = ((cropRect.top - imageTop) / totalScale).roundToInt()
            .coerceIn(0, bitmap.height - 1)
        val right = ((cropRect.right - imageLeft) / totalScale).roundToInt()
            .coerceIn(left + 1, bitmap.width)
        val bottom = ((cropRect.bottom - imageTop) / totalScale).roundToInt()
            .coerceIn(top + 1, bitmap.height)
        return IntRect(left, top, right, bottom)
    }
}

@Composable
internal fun PhotoCropCanvas(
    bitmap: Bitmap,
    state: CropImageState,
    modifier: Modifier = Modifier,
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val density = LocalDensity.current
    val handleRadius = with(density) { 28.dp.toPx() }
    val minCrop = with(density) { 24.dp.toPx() }

    Box(
        modifier = modifier
            .onSizeChanged { state.updateCanvasSize(it, IntSize(bitmap.width, bitmap.height)) }
            .pointerInput(bitmap, handleRadius, minCrop) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startCrop = state.cropRect
                    val handle = state.hitHandle(down.position, handleRadius)
                    var resizeHandle: CropHandle? = handle
                    var movingCrop = handle == null && startCrop.contains(down.position)
                    var transforming = handle == null && !movingCrop

                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        if (event.changes.count { it.pressed } > 1) {
                            // 第二根手指按下后切换到图片缩放/平移。
                            resizeHandle = null
                            movingCrop = false
                            transforming = true
                        }

                        val activeHandle = resizeHandle
                        when {
                            activeHandle != null -> {
                                val change = event.changes.firstOrNull { it.id == down.id && it.pressed }
                                if (change != null) {
                                    state.resize(
                                        handle = activeHandle,
                                        startCrop = startCrop,
                                        delta = change.position - down.position,
                                        minSize = minCrop,
                                    )
                                }
                            }
                            movingCrop -> {
                                val change = event.changes.firstOrNull { it.id == down.id && it.pressed }
                                if (change != null) {
                                    state.moveCrop(startCrop, change.position - down.position)
                                }
                            }
                            transforming -> {
                                val zoom = event.calculateZoom()
                                val previousCentroid = event.calculateCentroid(useCurrent = false)
                                val currentCentroid = event.calculateCentroid(useCurrent = true)
                                state.transform(zoom, previousCentroid, currentCentroid)
                            }
                        }
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(Color(0xFF0B0D14))
            if (state.baseRect.width <= 0f || state.imageSize.width <= 0) return@Canvas

            val imageRect = state.imageRect
            drawImage(
                image = imageBitmap,
                dstOffset = IntOffset(
                    imageRect.left.roundToInt(),
                    imageRect.top.roundToInt(),
                ),
                dstSize = IntSize(
                    imageRect.width.roundToInt().coerceAtLeast(1),
                    imageRect.height.roundToInt().coerceAtLeast(1),
                ),
                filterQuality = FilterQuality.High,
            )

            val crop = state.cropRect
            if (crop.width <= 0f || crop.height <= 0f) return@Canvas

            // 裁剪框外的遮罩
            val scrim = Color.Black.copy(alpha = 0.58f)
            drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, crop.top.coerceAtLeast(0f)))
            drawRect(
                scrim,
                topLeft = Offset(0f, crop.bottom),
                size = Size(size.width, (size.height - crop.bottom).coerceAtLeast(0f)),
            )
            drawRect(
                scrim,
                topLeft = Offset(0f, crop.top),
                size = Size(crop.left.coerceAtLeast(0f), crop.height),
            )
            drawRect(
                scrim,
                topLeft = Offset(crop.right, crop.top),
                size = Size((size.width - crop.right).coerceAtLeast(0f), crop.height),
            )

            // 图片裁剪常见的 3×3 构图网格
            val gridColor = Color.White.copy(alpha = 0.38f)
            val gridStroke = 1.dp.toPx()
            for (i in 1..2) {
                val x = crop.left + crop.width * i / 3f
                val y = crop.top + crop.height * i / 3f
                drawLine(gridColor, Offset(x, crop.top), Offset(x, crop.bottom), gridStroke)
                drawLine(gridColor, Offset(crop.left, y), Offset(crop.right, y), gridStroke)
            }

            drawRect(
                color = Color.White,
                topLeft = crop.topLeft,
                size = crop.size,
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCropHandles(crop)
        }
    }
}

private fun DrawScope.drawCropHandles(crop: Rect) {
    val radius = 5.dp.toPx()
    val halo = Color.Black.copy(alpha = 0.55f)
    val centers = listOf(
        crop.topLeft,
        Offset(crop.center.x, crop.top),
        crop.topRight,
        Offset(crop.right, crop.center.y),
        crop.bottomRight,
        Offset(crop.center.x, crop.bottom),
        crop.bottomLeft,
        Offset(crop.left, crop.center.y),
    )
    centers.forEach { center ->
        drawCircle(halo, radius = radius + 2.dp.toPx(), center = center)
        drawCircle(Color.White, radius = radius, center = center)
    }
    // 四角加一圈略长的抓手，方便识别当前可以缩放
    val arm = 14.dp.toPx()
    val stroke = 2.dp.toPx()
    val white = Color.White
    fun corner(point: Offset, dx: Float, dy: Float) {
        drawLine(white, point, point + Offset(dx * arm, 0f), stroke, cap = StrokeCap.Round)
        drawLine(white, point, point + Offset(0f, dy * arm), stroke, cap = StrokeCap.Round)
    }
    corner(crop.topLeft, 1f, 1f)
    corner(crop.topRight, -1f, 1f)
    corner(crop.bottomLeft, 1f, -1f)
    corner(crop.bottomRight, -1f, -1f)
}
