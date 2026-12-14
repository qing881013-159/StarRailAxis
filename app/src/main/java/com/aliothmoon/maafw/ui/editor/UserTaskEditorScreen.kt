package com.aliothmoon.maafw.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.aliothmoon.maafw.ui.components.MaaPreviewSurface
import com.aliothmoon.maafw.ui.components.MaaTouchOverlay
import com.aliothmoon.maafw.ui.tasks.previewTouchInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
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

    val selected = data.tasks.firstOrNull { it.id == selectedTaskId }

    fun updateTask(transform: (UserTask) -> UserTask) {
        val task = selected ?: return
        val updated = transform(task)
        val newData = data.copy(tasks = data.tasks.map { if (it.id == task.id) updated else it })
        data = newData
        store.save(newData)
    }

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
            val resource = runCatching { store.materializeResource(session, store.load()) }.getOrNull()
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
            val resource = runCatching { store.materializeResource(task, currentData) }.getOrNull()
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
        Text("在虚拟屏中打开游戏，截图选区生成模板，再编排识别点击和等待步骤。")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { startEditSession() }, enabled = !busy) { Text("启动虚拟屏") }
            OutlinedButton(onClick = { stopRun() }, enabled = busy) { Text("停止") }
            OutlinedButton(onClick = { capture() }, enabled = busy && selected != null) { Text("截图选区") }
        }
        if (message.isNotBlank()) Text(message, modifier = Modifier.padding(top = 6.dp))
        if (userTaskStatus.isNotBlank()) Text(userTaskStatus, modifier = Modifier.padding(top = 4.dp))

        if (busy) {
            Spacer(Modifier.height(8.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                MaaPreviewSurface(
                    resolution = resolution,
                    surfaceEpoch = surfaceEpoch,
                    onSurfaceCreated = {},
                    onSurfaceAvailable = { previewPort.attachSurface(it) },
                    onSurfaceDestroyed = { previewPort.detachSurface() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(resolution.width.toFloat() / resolution.height),
                ) {
                    MaaTouchOverlay(markers = markers, resolution = resolution, modifier = Modifier.fillMaxSize())
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .previewTouchInput(resolution) { x, y, action, contact ->
                                when (action) {
                                    PreviewTouchAction.Down -> previewPort.touchDown(x, y, contact)
                                    PreviewTouchAction.Move -> previewPort.touchMove(x, y, contact)
                                    PreviewTouchAction.Up -> previewPort.touchUp(x, y, contact)
                                }
                            },
                    )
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
            Text("修改会自动保存；运行任务会启动目标应用并按步骤识别点击。", modifier = Modifier.padding(8.dp))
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
    var start by remember { mutableStateOf<Offset?>(null) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("拖拽框选模板区域")
                if (bitmap == null) {
                    Text("无法读取截图")
                    TextButton(onClick = onDismiss) { Text("关闭") }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                            .onSizeChanged { boxSize = it }
                            .pointerInput(bitmap, boxSize) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        if (boxSize.width > 0 && boxSize.height > 0) {
                                            start = Offset(offset.x / boxSize.width, offset.y / boxSize.height)
                                            selection = start?.let { it ->
                                                Rect(it.x, it.y, it.x, it.y)
                                            }
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val begin = start
                                        if (begin != null && boxSize.width > 0 && boxSize.height > 0) {
                                            val current = Offset(
                                                change.position.x / boxSize.width,
                                                change.position.y / boxSize.height,
                                            )
                                            selection = Rect(
                                                minOf(begin.x, current.x),
                                                minOf(begin.y, current.y),
                                                maxOf(begin.x, current.x),
                                                maxOf(begin.y, current.y),
                                            )
                                        }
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
                                drawRect(
                                    color = Color.Cyan.copy(alpha = 0.18f),
                                    topLeft = Offset(chosen.left * size.width, chosen.top * size.height),
                                    size = Size(chosen.width * size.width, chosen.height * size.height),
                                )
                                drawRect(
                                    color = Color.Cyan,
                                    topLeft = Offset(chosen.left * size.width, chosen.top * size.height),
                                    size = Size(chosen.width * size.width, chosen.height * size.height),
                                    style = Stroke(width = 2f),
                                )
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
