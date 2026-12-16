package com.aliothmoon.maafw.ui.editor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Swipe
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aliothmoon.maafw.constant.AppPaths
import com.aliothmoon.maafw.domain.GameTarget
import com.aliothmoon.maafw.domain.RunMode
import com.aliothmoon.maafw.editor.UserStep
import com.aliothmoon.maafw.editor.UserCondition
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.compose.koinInject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.time.Duration.Companion.seconds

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
    var confirmDeleteTask by remember { mutableStateOf(false) }
    var swipeContact by remember { mutableStateOf(-1) }
    var swipeStartNorm by remember { mutableStateOf<Offset?>(null) }
    var swipeStartAt by remember { mutableStateOf(0L) }
    var editorOwner by remember { mutableStateOf<Triple<String, String?, String>?>(null) }

    val runnerState by runnerPort.state.collectAsStateWithLifecycle()
    val runMode by settings.runMode.collectAsStateWithLifecycle()
    val targetGame by settings.gameTarget.collectAsStateWithLifecycle()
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
                val distance = hypot((nx - start.x) * resolution.width, (ny - start.y) * resolution.height)
                if (distance >= resolution.width * 0.02f) {
                    addSwipeStep(start, Offset(nx, ny), duration)
                } else {
                    updateTask { it.copy(steps = it.steps + UserStep(type = UserStepType.CLICK_POINT,
                        fromX = start.x.coerceIn(0f, 1f), fromY = start.y.coerceIn(0f, 1f))) }
                    message = "已录入点击位置"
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
        val task = UserTask(packageName = targetGame.packageName)
        val newData = data.copy(tasks = data.tasks + task)
        data = newData
        store.save(newData)
        selectedTaskId = task.id
    }

    fun deleteSelectedTask() {
        val task = selected ?: return
        val newData = data.copy(tasks = data.tasks.filterNot { it.id == task.id })
        data = newData
        store.save(newData)
        selectedTaskId = newData.tasks.firstOrNull()?.id
        confirmDeleteTask = false
        message = "已删除任务：${task.name}"
    }

    fun addWait() {
        updateTask { it.copy(steps = it.steps + UserStep(type = UserStepType.WAIT, waitMs = 1000L)) }
    }

    fun removeStep(stepId: String) {
        updateTask { it.copy(steps = it.steps.filterNot { step -> step.id == stepId }) }
    }

    fun moveStep(stepId: String, delta: Int) {
        val current = selected ?: return
        val from = current.steps.indexOfFirst { it.id == stepId }
        val to = (from + delta).coerceIn(0, current.steps.lastIndex)
        if (from < 0 || to == from) return
        val reordered = current.steps.toMutableList().apply { add(to, removeAt(from)) }
        updateTask { it.copy(steps = reordered) }
    }

    fun startEditSession() {
        val packageName = selected?.packageName?.takeIf { it.isNotBlank() } ?: targetGame.packageName
        scope.launch {
            val installed = runCatching { withContext(Dispatchers.IO) { installer.ensureInstalled() } }.getOrNull()
            if (installed == null) { message = "星铁资源尚未安装"; return@launch }
            if (settings.runMode.value != RunMode.BACKGROUND) runCatching { settings.setRunMode(RunMode.BACKGROUND) }
            val session = UserTask(
                id = "editor-${UUID.randomUUID()}", name = "编辑会话", packageName = packageName,
                steps = listOf(UserStep(type = UserStepType.WAIT, waitMs = EDIT_SESSION_MS)),
            )
            val resource = runCatching { store.materializeResource(session, store.load(), resolution) }.getOrNull()
            if (resource == null) { message = "无法生成编辑资源"; return@launch }
            val executionId = UUID.randomUUID().toString()
            val result = runnerPort.start(UserTaskRunPlan.runPlan(resource, "编辑会话"), executionId)
            if (result !is RunnerCommandResult.Accepted) {
                val reason = (result as? RunnerCommandResult.Rejected)?.reason
                message = "虚拟屏启动失败：${reason ?: "运行器未接受启动请求"}"
                return@launch
            }
            editorOwner = Triple(executionId, selected?.id, packageName)
            val launched = withTimeoutOrNull(20.seconds) {
                runnerPort.state.first { state ->
                    !state.phase.isBusy || (state.activeExecution?.executionId == executionId &&
                        state.phase == com.aliothmoon.maafw.runner.RunnerPhase.Running)
                }
            }
            val label = GameTarget.fromPackage(packageName)?.label ?: packageName
            message = when {
                launched == null -> "启动超时，请检查 Shizuku/Root 服务和虚拟屏权限。"
                launched.phase == com.aliothmoon.maafw.runner.RunnerPhase.Running -> "虚拟屏已启动：$label"
                else -> "启动未完成：${launched.latestResult ?: "请查看运行日志"}"
            }
        }
    }

    fun stopRun() {
        editorOwner = null
        scope.launch { userTaskRunner.stopCurrent(); message = "已请求停止" }
    }

    fun capture() {
        val dir = File(AppPaths.ROOT, "editor").apply { mkdirs() }
        val file = File(dir, "shot_${System.currentTimeMillis()}.png")
        scope.launch {
            val saved = try { servicePort.callWithTimeout(8.seconds) { it.saveDisplayFrame(file.absolutePath) } == true }
            catch (_: Throwable) { false }
            if (saved) { screenshot = file; showCrop = true }
            else message = "截图失败，请确认虚拟屏正在运行"
        }
    }

    fun runTask(task: UserTask) {
        scope.launch {
            val installed = runCatching { withContext(Dispatchers.IO) { installer.ensureInstalled() } }.getOrNull()
            if (installed == null) { message = "星铁资源尚未安装"; return@launch }
            val currentData = store.load()
            val resource = runCatching { store.materializeResource(task, currentData, resolution) }.getOrNull()
            if (resource == null) { message = "任务资源生成失败"; return@launch }
            userTaskRunner.start(UserTaskRunPlan.runPlan(resource, task.name), UUID.randomUUID().toString())
            message = "任务已提交"
        }
    }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Text("任务编辑", style = androidx.compose.material3.MaterialTheme.typography.headlineSmall)
        Text("在虚拟屏中打开游戏，全屏预览后截图选区生成模板，再编排识别点击、等待和滑动步骤。")
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { startEditSession() }, enabled = !busy) { Text("启动虚拟屏") }
            val owner = editorOwner
            val active = owner != null && selected != null && owner.second == selected.id &&
                owner.third == selected.packageName && owner.first == runnerState.activeExecution?.executionId &&
                runnerState.phase == com.aliothmoon.maafw.runner.RunnerPhase.Running && runMode == RunMode.BACKGROUND
            androidx.compose.runtime.key(owner, selected?.id, selected?.packageName, resolution, surfaceEpoch) {
                var session by remember { mutableStateOf<EditorVisionSession?>(null) }
                VisionPanel(enabled = active, capture = {
                    val id = checkNotNull(owner)
                    val current = EditorVisionSession(id.first, id.third, resolution, runnerPort, settings, servicePort)
                    session = current
                    current.capture()
                }, onSave = { steps ->
                    updateTask { it.copy(steps = it.steps + steps) }
                    message = "已添加 ${steps.size} 个 AI 步骤，可在下方调整顺序和条件"
                }, execute = { checkNotNull(session).execute(it) })
            }
            OutlinedButton(onClick = { stopRun() }, enabled = busy) { Text("停止") }
            OutlinedButton(onClick = { capture() }, enabled = busy && selected != null) { Text("截图选区") }
            OutlinedButton(onClick = { fullscreen = true }, enabled = busy) { Text("全屏虚拟屏") }
        }
        if (message.isNotBlank()) Text(message, modifier = Modifier.padding(top = 6.dp))
        if (userTaskStatus.isNotBlank()) Text(userTaskStatus, modifier = Modifier.padding(top = 4.dp))

        if (busy) {
            Spacer(Modifier.height(8.dp))
            Card(modifier = Modifier.fillMaxWidth()) {
                Box(modifier = Modifier.fillMaxWidth().aspectRatio(resolution.width.toFloat() / resolution.height), contentAlignment = Alignment.Center) {
                    if (fullscreen) Text("虚拟屏已全屏显示") else Box(modifier = Modifier.fillMaxSize().previewTouchInput(resolution, touchInput)) { previewContent() }
                }
            }
            if (runMode != RunMode.BACKGROUND) Text("虚拟屏需要后台模式", color = Color(0xFFD32F2F), modifier = Modifier.padding(top = 4.dp))
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))
        Text("我的任务", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
        Text("点击书签切换配置；步骤卡右侧上下箭头调整顺序。", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            data.tasks.forEach { task ->
                FilterChip(selected = task.id == selectedTaskId, onClick = { selectedTaskId = task.id }, label = { Text(task.name) })
            }
            OutlinedButton(onClick = { newTask() }) { Text("＋ 新建") }
        }

        if (selected == null) {
            Text("先新建一个任务。", modifier = Modifier.padding(top = 12.dp))
        } else {
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(
                value = selected.name, onValueChange = { value -> updateTask { it.copy(name = value) } },
                label = { Text("任务名") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { confirmDeleteTask = true }, enabled = !busy) {
                    Icon(Icons.Outlined.Delete, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("删除此任务")
                }
            }
            Text("目标游戏", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GameTarget.entries.forEach { target ->
                    FilterChip(selected = selected.packageName == target.packageName, onClick = { updateTask { it.copy(packageName = target.packageName) } }, label = { Text(target.label) })
                }
            }
            if (GameTarget.fromPackage(selected.packageName) == null) {
                Text("当前自定义任务包：${selected.packageName}", style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = Color(0xFFD32F2F))
            }
            Spacer(Modifier.height(8.dp))
            Text("步骤（${selected.steps.size}）", style = androidx.compose.material3.MaterialTheme.typography.titleMedium)
            Text("点“添加执行条件”设置逻辑门；上下箭头调整顺序。", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
            selected.steps.forEachIndexed { index, step ->
                StepCard(
                    index = index,
                    step = step,
                    templates = data.templates,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    onCondition = { condition -> updateTask { task ->
                        task.copy(steps = task.steps.map { if (it.id == step.id) it.copy(condition = condition) else it })
                    } },
                    onDelete = { removeStep(step.id) },
                    onMoveUp = { moveStep(step.id, -1) },
                    onMoveDown = { moveStep(step.id, 1) },
                    canMoveDown = index < selected.steps.lastIndex,
                )
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { addWait() }) { Text("添加等待") }
                OutlinedButton(onClick = { recordingSwipe = true; fullscreen = true }, enabled = busy) { Text("录制点击或滑动") }
                OutlinedButton(onClick = { capture() }, enabled = busy) { Text("截图并添加点击") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { store.save(data); message = "已保存" }) { Text("保存") }
                Button(onClick = { runTask(selected) }, enabled = !busy) { Text("运行任务") }
            }
        }

        Spacer(Modifier.height(16.dp))
        Surface(color = Color(0x11000000)) {
            Text("修改会自动保存；运行任务会启动目标应用并按步骤执行识别点击、等待和滑动。", modifier = Modifier.padding(8.dp))
        }
    }

    if (confirmDeleteTask && selected != null) {
        AlertDialog(
            onDismissRequest = { confirmDeleteTask = false },
            title = { Text("删除自定义任务？") },
            text = { Text("确定删除“${selected.name}”及其步骤吗？此操作无法撤销。") },
            confirmButton = { TextButton(onClick = { deleteSelectedTask() }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { confirmDeleteTask = false }) { Text("取消") } },
        )
    }

    if (fullscreen && busy) {
        Dialog(
            onDismissRequest = { fullscreen = false; recordingSwipe = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnBackPress = false, dismissOnClickOutside = false),
        ) {
            FullscreenPreview(
                resolution = resolution,
                onExit = { fullscreen = false; recordingSwipe = false },
                onTouch = touchInput,
                actions = {
                    Row(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        SmallFloatingActionButton(onClick = { recordingSwipe = !recordingSwipe; swipeContact = -1; swipeStartNorm = null }) {
                            Icon(imageVector = if (recordingSwipe) Icons.Outlined.Stop else Icons.Outlined.Swipe, contentDescription = if (recordingSwipe) "停止录制点击或滑动" else "录制点击或滑动")
                        }
                        SmallFloatingActionButton(onClick = { capture() }) { Icon(Icons.Outlined.PhotoCamera, contentDescription = "截图") }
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
                    val newData = currentData.copy(tasks = currentData.tasks.map { if (it.id == task.id) updatedTask else it })
                    store.save(newData)
                    data = newData
                } else data = currentData
                showCrop = false
                message = "已保存模板，可在步骤中查看"
            },
        )
    }
}

@Composable
private fun StepCard(
    index: Int,
    step: UserStep,
    templates: List<UserTemplate>,
    modifier: Modifier = Modifier,
    onCondition: (UserCondition?) -> Unit,
    onDelete: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    canMoveDown: Boolean,
) {
    var editing by remember(step.id) { mutableStateOf(false) }
    if (editing) ConditionDialog(step.condition, templates, { editing = false }) {
        onCondition(it)
        editing = false
    }
    val (icon, accent, summary, detail) = when (step.type) {
        UserStepType.CLICK_POINT -> Quad(Icons.Outlined.TouchApp, Color(0xFF3977C4), "坐标点击",
            "${(step.fromX * 100).toInt()}%, ${(step.fromY * 100).toInt()}%")
        UserStepType.WAIT -> Quad(Icons.Outlined.HourglassEmpty, Color(0xFF8E6BC8), "等待", "${step.waitMs} ms")
        UserStepType.SWIPE -> Quad(
            Icons.Outlined.Swipe, Color(0xFF168A83), "滑动",
            "${(step.fromX * 100).toInt()}%, ${(step.fromY * 100).toInt()}% → ${(step.toX * 100).toInt()}%, ${(step.toY * 100).toInt()}% · ${step.durationMs} ms",
        )
        UserStepType.CLICK_TEMPLATE -> {
            val template = templates.firstOrNull { it.id == step.templateId }
            Quad(Icons.Outlined.TouchApp, Color(0xFF3977C4), "识别并点击", "${template?.name ?: "模板缺失"} · 阈值 ${(step.threshold * 100).toInt()}%")
        }
    }
    Card(modifier = modifier.clip(RoundedCornerShape(14.dp))) {
        Row(modifier = Modifier.fillMaxWidth().padding(start = 10.dp, top = 6.dp, bottom = 6.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("${index + 1}. $summary", style = androidx.compose.material3.MaterialTheme.typography.titleSmall)
                Text(detail, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onMoveUp, enabled = index > 0, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "上移步骤", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "下移步骤", modifier = Modifier.size(20.dp))
            }
            TextButton(onClick = onDelete) { Text("删除") }
        }
        TextButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth()) {
            val condition = step.condition
            Text(if (condition == null) "+ 添加执行条件" else condition.gate.title + "：" +
                condition.templateIds.joinToString("、") { id -> templates.find { it.id == id }?.name ?: "模板缺失" })
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private fun stepLabel(step: UserStep, templates: List<UserTemplate>): String = when (step.type) {
    UserStepType.CLICK_POINT -> "坐标点击 ${(step.fromX * 100).toInt()}%, ${(step.fromY * 100).toInt()}%"
    UserStepType.WAIT -> "等待 ${step.waitMs} ms"
    UserStepType.SWIPE -> "录制滑动 ${(step.fromX * 100).toInt()}%,${(step.fromY * 100).toInt()}% → ${(step.toX * 100).toInt()}%,${(step.toY * 100).toInt()}%（${step.durationMs}ms）"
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
    val cropState = remember(bitmap) { CropImageState() }
    var name by remember { mutableStateOf("模板") }

    fun save() {
        val source = bitmap ?: return
        val rect = cropState.sourceRect(source) ?: return
        if (rect.width < 1 || rect.height < 1) return
        val cropped = Bitmap.createBitmap(source, rect.left, rect.top, rect.width, rect.height)
        val out = ByteArrayOutputStream()
        cropped.compress(Bitmap.CompressFormat.PNG, 100, out)
        onConfirm(name.ifBlank { "模板" }, out.toByteArray())
    }

    @Composable
    fun CropHeader() {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("截图裁剪", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { cropState.selectFullImage() }) { Text("全图") }
                TextButton(onClick = { cropState.reset() }) { Text("重置") }
            }
            Text("拖动裁剪框内部移动选区，拖动边角或边线缩放；拖动裁剪框外或双指移动图片，双指缩放。", style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    @Composable
    fun CropName() {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("模板名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }

    @Composable
    fun CropButtons() {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text("取消") }
            Button(enabled = cropState.cropRect.width > 0f && cropState.cropRect.height > 0f, onClick = { save() }) { Text("保存模板") }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(modifier = Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp)) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                val landscape = maxWidth > maxHeight
                if (bitmap == null) {
                    Column(modifier = Modifier.fillMaxSize()) { Text("无法读取截图"); TextButton(onClick = onDismiss) { Text("关闭") } }
                } else if (landscape) {
                    Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        PhotoCropCanvas(bitmap, cropState, Modifier.weight(1f).fillMaxHeight())
                        Column(modifier = Modifier.width(240.dp).fillMaxHeight()) {
                            CropHeader(); Spacer(Modifier.height(8.dp)); CropName(); Spacer(Modifier.weight(1f)); CropButtons()
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        CropHeader()
                        PhotoCropCanvas(bitmap, cropState, Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp))
                        CropName(); Spacer(Modifier.height(8.dp)); CropButtons()
                    }
                }
            }
        }
    }
}
