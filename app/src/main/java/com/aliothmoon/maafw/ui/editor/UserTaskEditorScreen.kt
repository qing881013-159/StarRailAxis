package com.aliothmoon.maafw.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aliothmoon.maafw.constant.AppPaths
import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.editor.UserStep
import com.aliothmoon.maafw.editor.UserStepType
import com.aliothmoon.maafw.editor.UserTask
import com.aliothmoon.maafw.editor.UserTaskData
import com.aliothmoon.maafw.editor.UserTaskRunPlan
import com.aliothmoon.maafw.editor.UserTaskRunner
import com.aliothmoon.maafw.editor.UserTaskStore
import com.aliothmoon.maafw.editor.UserTemplate
import com.aliothmoon.maafw.privileged.PrivilegedServicePort
import com.aliothmoon.maafw.project.PiInstaller
import com.aliothmoon.maafw.privileged.callWithTimeout
import com.aliothmoon.maafw.runner.PreviewPort
import com.aliothmoon.maafw.runner.RunnerCommandResult
import com.aliothmoon.maafw.runner.RunnerPort
import com.aliothmoon.maafw.runner.isBusy
import com.aliothmoon.maafw.session.PreviewTouchAction
import com.aliothmoon.maafw.settings.AppSettingsGateway
import com.aliothmoon.maafw.ui.tasks.FullscreenPreview
import com.aliothmoon.maafw.ui.tasks.previewTouchInput
import com.aliothmoon.maafw.ui.tasks.rememberMovablePreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.time.Duration.Companion.seconds

private const val DEFAULT_PACKAGE = "com.miHoYo.hkrpg"
private const val EDIT_SESSION_MS = 6L * 60 * 60 * 1000

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserTaskEditorScreen(modifier: Modifier = Modifier) {
    val runnerPort = koinInject<RunnerPort>()
    val previewPort = koinInject<PreviewPort>()
    val servicePort = koinInject<PrivilegedServicePort>()
    val settings = koinInject<AppSettingsGateway>()
    val installer = koinInject<PiInstaller>()
    val userTaskRunner = koinInject<UserTaskRunner>()
    val scope = rememberCoroutineScope()
    val store = remember { UserTaskStore() }

    var data by remember { mutableStateOf(UserTaskData()) }
    var selectedTaskId by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf("") }
    var screenshot by remember { mutableStateOf<File?>(null) }
    var showCrop by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var recordingSwipe by remember { mutableStateOf(false) }
    var swipeContact by remember { mutableStateOf(-1) }
    var swipeStartNorm by remember { mutableStateOf<Offset?>(null) }
    var swipeStartAt by remember { mutableStateOf(0L) }

    val runnerState by runnerPort.state.collectAsStateWithLifecycle()
    val runMode by settings.runMode.collectAsStateWithLifecycle()
    val resolutionPreset by settings.resolutionPreset.collectAsStateWithLifecycle()
    val markers by previewPort.markers.collectAsStateWithLifecycle()
    val surfaceEpoch by previewPort.surfaceEpoch.collectAsStateWithLifecycle()
    val userTaskStatus by userTaskRunner.status.collectAsStateWithLifecycle()
    val resolution = resolutionPreset.resolution
    val busy = runnerState.phase.isBusy

    LaunchedEffect(Unit) {
        data = store.load()
        selectedTaskId = data.tasks.firstOrNull()?.id
    }

    LaunchedEffect(busy) {
        if (!busy) {
            fullscreen = false
            recordingSwipe = false
            swipeContact = -1
            swipeStartNorm = null
        }
    }

    val selected = data.tasks.firstOrNull { it.id == selectedTaskId }

    fun updateTask(transform: (UserTask) -> UserTask) {
        val task = selected ?: return
        val updated = transform(task)
        val newData = data.copy(tasks = data.tasks.map { if (it.id == task.id) updated else it })
        data = newData
        store.save(newData)
    }

    fun addSwipeStep(from: Offset, to: Offset, durationMs: Long) {
        updateTask { task ->
            task.copy(
                steps = task.steps + UserStep(
                    type = UserStepType.SWIPE,
                    fromX = from.x.coerceIn(0f, 1f),
                    fromY = from.y.coerceIn(0f, 1f),
                    toX = to.x.coerceIn(0f, 1f),
                    toY = to.y.coerceIn(0f, 1f),
                    durationMs = durationMs,
                ),
            )
        }
        message = "已添加滑动步骤"
    }

    fun handleTouch(x: Int, y: Int, action: PreviewTouchAction, contact: Int) {
        val nx = x.toFloat() / resolution.width
        val ny = y.toFloat() / resolution.height
        if (action == PreviewTouchAction.Down && recordingSwipe && swipeContact == -1) {
            swipeContact = contact
            swipeStartNorm = Offset(nx, ny)
            swipeStartAt = SystemClock.elapsedRealtime()
        }
        if (action == PreviewTouchAction.Up && recordingSwipe && contact == swipeContact) {
            val start = swipeStartNorm
            val duration = (SystemClock.elapsedRealtime() - swipeStartAt).coerceIn(80L, 2000L)
            if (start != null) {
                val distance = hypot(
                    (nx - start.x) * resolution.width,
                    (ny - start.y) * resolution.height,
                )
                if (distance >= resolution.width * 0.02f) {
                    addSwipeStep(start, Offset(nx, ny), duration)
                }
            }
            recordingSwipe = false
            swipeContact = -1
            swipeStartNorm = null
            swipeStartAt = 0L
        }
        when (action) {
            PreviewTouchAction.Down -> previewPort.touchDown(x, y, contact)
            PreviewTouchAction.Move -> previewPort.touchMove(x, y, contact)
            PreviewTouchAction.Up -> previewPort.touchUp(x, y, contact)
        }
    }

    val currentTouch = rememberUpdatedState<(Int, Int, PreviewTouchAction, Int) -> Unit>(
        newValue = { x, y, action, contact -> handleTouch(x, y, action, contact) },
    )
    val touchInput: (Int, Int, PreviewTouchAction, Int) -> Unit = { x, y, action, contact ->
        currentTouch.value(x, y, action, contact)
    }
    val previewContent = rememberMovablePreview(
        resolution = resolution,
        markers = { markers },
        fps = { null },
        surfaceEpoch = { surfaceEpoch },
        onSurfaceCreated = {},
        onSurfaceAvailable = { previewPort.attachSurface(it) },
        onSurfaceDestroyed = { previewPort.detachSurface() },
    )

    fun newTask() {
        val task = UserTask()
        val newData = data.copy(tasks = data.tasks + task)
        data = newData
        store.save(newData)
        selectedTaskId = task.id
    }

    fun addWait() {
        updateTask { it.copy(steps = it.steps + UserStep(type = UserStepType.WAIT, waitMs = 1000L)) }
    }

    fun removeStep(stepId: String) {
        updateTask { it.copy(steps = it.steps.filterNot { step -> step.id == stepId }) }
    }

    fun startEditSession() {
        val packageName = selected?.packageName?.takeIf { it.isNotBlank() } ?: DEFAULT_PACKAGE
        scope.launch {
            val installed = runCatching { withContext(Dispatchers.IO) { installer.ensureInstalled() } }.getOrNull()
            if (installed == null) {
                message = "星铁资源尚未安装"
                return@launch
            }
            if (settings.runMode.value != RunMode.BACKGROUND) {
                runCatching { settings.setRunMode(RunMode.BACKGROUND) }
            }
            val session = UserTask(
                id = "editor-${UUID.randomUUID()}",
                name = "编辑会话",
                packageName = packageName,
                steps = listOf(UserStep(type = UserStepType.WAIT, waitMs = EDIT_SESSION_MS)),
            )
            val resource = runCatching { store.materializeResource(session, store.load(), resolution) }.getOrNull()
            if (resource == null) {
                message = "无法生成编辑资源"
                return@launch
            }
            val result = runnerPort.start(UserTaskRunPlan.runPlan(resource, "编辑会话"), UUID.randomUUID().toString())
            message = if (result is RunnerCommandResult.Accepted) "虚拟屏启动请求已发送" else "启动失败"
        }
    }

    fun stopRun() {
        scope.launch {
            userTaskRunner.stopCurrent()
            message = "已请求停止"
        }
    }

    fun capture() {
        val dir = File(AppPaths.ROOT, "editor").apply { mkdirs() }
        val file = File(dir, "shot_${System.currentTimeMillis()}.png")
        scope.launch {
            val saved = try {
                servicePort.callWithTimeout(8.seconds) { it.saveDisplayFrame(file.absolutePath) } == true
            } catch (_: Throwable) {
                false
            }
            if (saved) {
                screenshot = file
                showCrop = true
            } else {
                message = "截图失败，请确认虚拟屏正在运行"
            }
        }
    }

    fun runTask(task: UserTask) {
        scope.launch {
            val installed = runCatching { withContext(Dispatchers.IO) { installer.ensureInstalled() } }.getOrNull()
            if (installed == null) {
                message = "星铁资源尚未安装"
                return@launch
            }
            val currentData = store.load()
            val resource = runCatching { store.materializeResource(task, currentData, resolution) }.getOrNull()
            if (resource == null) {
                message = "任务资源生成失败"
                return@launch
            }
            userTaskRunner.start(UserTaskRunPlan.runPlan(resource, task.name), UUID.randomUUID().toString())
            message = "任务已提交"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("任务编辑", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
        Text("在虚拟屏中打开游戏，全屏预览后截图选区生成模板，再编排识别点击、等待和滑动步骤。")
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = { startEditSession() }, enabled = !busy) { Text("启动虚拟屏") }
            OutlinedButton(onClick = { stopRun() }, enabled = busy) { Text("停止") }
            OutlinedButton(onClick = { capture() }, enabled = busy && selected != null) { Text("截图选区") }
            OutlinedButton(onClick = { fullscreen = true }, enabled = busy) { Text("全屏虚拟屏") }
        }
        if (message.isNotBlank()) Text(message, modifier = Modifier.padding(top = 6.dp))
        if (userTaskStatus.isNotBlank()) Text(userTaskStatus, modifier = Modifier.padding(top = 4.dp))

        if (busy) {
            Spacer(Modifier.height(8.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(resolution.width.toFloat() / resolution.height),
                    contentAlignment = Alignment.Center,
                ) {
                    if (fullscreen) {
                        Text("虚拟屏已全屏显示")
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .previewTouchInput(resolution, touchInput),
                        ) {
                            previewContent()
                        }
                    }
                }
            }
            if (runMode != RunMode.BACKGROUND) {
                Text("虚拟屏需要后台模式", color = Color(0xFFD32F2F), modifier = Modifier.padding(top = 4.dp))
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            data.tasks.forEach { task ->
                FilterChip(
                    selected = task.id == selectedTaskId,
                    onClick = { selectedTaskId = task.id },
                    label = { Text(task.name) },
                )
            }
            OutlinedButton(onClick = { newTask() }) { Text("新建任务") }
        }

        if (selected == null) {
            Text("先新建一个任务。", modifier = Modifier.padding(top = 12.dp))
        } else {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = selected.name,
                onValueChange = { value -> updateTask { it.copy(name = value) } },
                label = { Text("任务名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = selected.packageName,
                onValueChange = { value -> updateTask { it.copy(packageName = value) } },
                label = { Text("目标应用包名") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            Text("步骤", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
            selected.steps.forEachIndexed { index, step ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${index + 1}. ${stepLabel(step, data.templates)}", modifier = Modifier.weight(1f))
                    TextButton(onClick = { removeStep(step.id) }) { Text("删除") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { addWait() }) { Text("添加等待") }
                OutlinedButton(
                    onClick = { recordingSwipe = true; fullscreen = true },
                    enabled = busy,
                ) { Text("录制滑动") }
                OutlinedButton(onClick = { capture() }, enabled = busy) { Text("截图并添加点击") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { store.save(data) ; message = "已保存" }) { Text("保存") }
                Button(onClick = { runTask(selected) }, enabled = !busy) { Text("运行任务") }
            }
        }

        Spacer(Modifier.height(16.dp))
        Surface(color = Color(0x11000000)) {
            Text("修改会自动保存；运行任务会启动目标应用并按步骤执行识别点击、等待和滑动。", modifier = Modifier.padding(8.dp))
        }
    }

    if (fullscreen && busy) {
        Dialog(
            onDismissRequest = { fullscreen = false; recordingSwipe = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
        ) {
            FullscreenPreview(
                resolution = resolution,
                onExit = { fullscreen = false; recordingSwipe = false },
                onTouch = touchInput,
                actions = {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SmallFloatingActionButton(
                            onClick = {
                                recordingSwipe = !recordingSwipe
                                swipeContact = -1
                                swipeStartNorm = null
                            },
                        ) {
                            Icon(
                                imageVector = if (recordingSwipe) Icons.Outlined.Stop else Icons.Outlined.Swipe,
                                contentDescription = if (recordingSwipe) "停止录制滑动" else "录制滑动",
                            )
                        }
                        SmallFloatingActionButton(onClick = { capture() }) {
                            Icon(Icons.Outlined.PhotoCamera, contentDescription = "截图")
                        }
                    }
                },
            ) { previewContent() }
        }
    }

    if (showCrop && screenshot != null) {
        CropDialog(
            file = screenshot!!,
            onDismiss = { showCrop = false },
            onConfirm = { name, bytes ->
                val template: UserTemplate = store.addTemplate(name, bytes)
                val currentData = store.load()
                val task = currentData.tasks.firstOrNull { it.id == selectedTaskId }
                if (task != null) {
                    val newStep = UserStep(type = UserStepType.CLICK_TEMPLATE, templateId = template.id)
                    val updatedTask = task.copy(steps = task.steps + newStep)
                    val newData = currentData.copy(
                        tasks = currentData.tasks.map { if (it.id == task.id) updatedTask else it },
                    )
                    store.save(newData)
                    data = newData
                } else {
                    data = currentData
                }
                showCrop = false
                message = "已保存模板，可在步骤中查看"
            },
        )
    }
}

private fun stepLabel(step: UserStep, templates: List<UserTemplate>): String = when (step.type) {
    UserStepType.WAIT -> "等待 ${step.waitMs} ms"
    UserStepType.SWIPE ->
        "录制滑动 ${(step.fromX * 100).toInt()}%,${(step.fromY * 100).toInt()}% → " +
            "${(step.toX * 100).toInt()}%,${(step.toY * 100).toInt()}%（${step.durationMs}ms）"
    UserStepType.CLICK_TEMPLATE -> {
        val template = templates.firstOrNull { it.id == step.templateId }
        "识别并点击 ${template?.name ?: "模板"}（阈值 ${step.threshold}）"
    }
}

@Composable
private fun CropDialog(
    file: File,
    onDismiss: () -> Unit,
    onConfirm: (name: String, png: ByteArray) -> Unit,
) {
    val bitmap = remember(file) { BitmapFactory.decodeFile(file.absolutePath) }
    var name by remember { mutableStateOf("模板") }
    var selection by remember { mutableStateOf<Rect?>(null) }
    var dragMode by remember { mutableStateOf(CropDragMode.NONE) }
    var dragBase by remember { mutableStateOf<Rect?>(null) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(0.dp),
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "截图裁剪",
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (selection != null) {
                        TextButton(
                            onClick = {
                                selection = null
                                dragMode = CropDragMode.NONE
                                dragBase = null
                                dragStart = null
                            },
                        ) { Text("重新框选") }
                    }
                }
                Text("拖拽选区；拖动选区内部移动，拖动四角调整大小。")
                if (bitmap == null) {
                    Text("无法读取截图")
                    TextButton(onClick = onDismiss) { Text("关闭") }
                } else {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .aspectRatio(
                                    bitmap.width.toFloat() / bitmap.height,
                                    matchHeightConstraintsFirst = true,
                                )
                                .onSizeChanged { boxSize = it }
                                .pointerInput(bitmap, boxSize) {
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            if (boxSize.width <= 0 || boxSize.height <= 0) return@detectDragGestures
                                            val n = normalized(offset, boxSize)
                                            val current = selection
                                            val handle = current?.let { handleAt(it, n) }
                                            when {
                                                handle != null -> {
                                                    dragMode = handle
                                                    dragBase = current
                                                    dragStart = n
                                                }
                                                current != null &&
                                                    n.x >= current.left && n.x <= current.right &&
                                                    n.y >= current.top && n.y <= current.bottom -> {
                                                    dragMode = CropDragMode.MOVE
                                                    dragBase = current
                                                    dragStart = n
                                                }
                                                else -> {
                                                    dragMode = CropDragMode.NEW
                                                    dragBase = null
                                                    dragStart = n
                                                    selection = Rect(n.x, n.y, n.x, n.y)
                                                }
                                            }
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val n = normalized(change.position, boxSize)
                                            when (dragMode) {
                                                CropDragMode.NEW -> {
                                                    val s = dragStart ?: return@detectDragGestures
                                                    selection = Rect(
                                                        minOf(s.x, n.x),
                                                        minOf(s.y, n.y),
                                                        maxOf(s.x, n.x),
                                                        maxOf(s.y, n.y),
                                                    )
                                                }
                                                CropDragMode.MOVE -> {
                                                    val base = dragBase ?: return@detectDragGestures
                                                    val s = dragStart ?: return@detectDragGestures
                                                    val w = base.width
                                                    val h = base.height
                                                    val left = (base.left + (n.x - s.x)).coerceIn(0f, 1f - w)
                                                    val top = (base.top + (n.y - s.y)).coerceIn(0f, 1f - h)
                                                    selection = Rect(left, top, left + w, top + h)
                                                }
                                                CropDragMode.RESIZE_TL,
                                                CropDragMode.RESIZE_TR,
                                                CropDragMode.RESIZE_BL,
                                                CropDragMode.RESIZE_BR -> {
                                                    val base = dragBase ?: return@detectDragGestures
                                                    var l = base.left
                                                    var t = base.top
                                                    var r = base.right
                                                    var b = base.bottom
                                                    when (dragMode) {
                                                        CropDragMode.RESIZE_TL -> { l = n.x; t = n.y }
                                                        CropDragMode.RESIZE_TR -> { r = n.x; t = n.y }
                                                        CropDragMode.RESIZE_BL -> { l = n.x; b = n.y }
                                                        CropDragMode.RESIZE_BR -> { r = n.x; b = n.y }
                                                        else -> Unit
                                                    }
                                                    selection = Rect(
                                                        minOf(l, r),
                                                        minOf(t, b),
                                                        maxOf(l, r),
                                                        maxOf(t, b),
                                                    )
                                                }
                                                CropDragMode.NONE -> Unit
                                            }
                                        },
                                        onDragEnd = {
                                            dragMode = CropDragMode.NONE
                                            dragBase = null
                                            dragStart = null
                                            val s = selection
                                            if (s == null || s.width < 0.01f || s.height < 0.01f) {
                                                selection = null
                                            }
                                        },
                                        onDragCancel = {
                                            dragMode = CropDragMode.NONE
                                            dragBase = null
                                            dragStart = null
                                        },
                                    )
                                },
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "截图",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize(),
                            )
                            val chosen = selection
                            if (chosen != null) {
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val left = chosen.left * size.width
                                    val top = chosen.top * size.height
                                    val w = chosen.width * size.width
                                    val h = chosen.height * size.height
                                    drawRect(
                                        color = Color.Cyan.copy(alpha = 0.18f),
                                        topLeft = Offset(left, top),
                                        size = Size(w, h),
                                    )
                                    drawRect(
                                        color = Color.Cyan,
                                        topLeft = Offset(left, top),
                                        size = Size(w, h),
                                        style = Stroke(width = 2f),
                                    )
                                    listOf(
                                        Offset(left, top),
                                        Offset(left + w, top),
                                        Offset(left, top + h),
                                        Offset(left + w, top + h),
                                    ).forEach { center ->
                                        drawCircle(Color.Cyan, radius = 10f, center = center)
                                        drawCircle(Color.White, radius = 5f, center = center)
                                    }
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("模板名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) { Text("取消") }
                        Button(
                            enabled = selection != null,
                            onClick = {
                                val chosen = selection
                                if (chosen != null) {
                                    val left = (chosen.left * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                                    val top = (chosen.top * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                                    val right = (chosen.right * bitmap.width).toInt().coerceIn(left + 1, bitmap.width)
                                    val bottom = (chosen.bottom * bitmap.height).toInt().coerceIn(top + 1, bitmap.height)
                                    val cropped = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
                                    val out = ByteArrayOutputStream()
                                    cropped.compress(Bitmap.CompressFormat.PNG, 100, out)
                                    onConfirm(name.ifBlank { "模板" }, out.toByteArray())
                                }
                            },
                        ) { Text("保存模板") }
                    }
                }
            }
        }
    }
}

private enum class CropDragMode {
    NONE,
    NEW,
    MOVE,
    RESIZE_TL,
    RESIZE_TR,
    RESIZE_BL,
    RESIZE_BR,
}

private fun normalized(offset: Offset, size: IntSize): Offset =
    Offset(
        (offset.x / size.width).coerceIn(0f, 1f),
        (offset.y / size.height).coerceIn(0f, 1f),
    )

private fun handleAt(rect: Rect, point: Offset): CropDragMode? {
    val threshold = 0.06f
    val top = abs(point.y - rect.top) <= threshold
    val bottom = abs(point.y - rect.bottom) <= threshold
    val left = abs(point.x - rect.left) <= threshold
    val right = abs(point.x - rect.right) <= threshold
    return when {
        left && top -> CropDragMode.RESIZE_TL
        right && top -> CropDragMode.RESIZE_TR
        left && bottom -> CropDragMode.RESIZE_BL
        right && bottom -> CropDragMode.RESIZE_BR
        else -> null
    }
}
