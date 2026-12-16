package com.aliothmoon.maafw.editor

import com.aliothmoon.maafw.constant.AppPaths
import com.aliothmoon.maafw.runner.DisplayResolution
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.UUID

class UserTaskStore(
    private val root: File = File(AppPaths.ROOT, "user_task"),
) {
    val templatesDir: File = File(root, "templates")
    val resourcesDir: File = File(root, "resources")
    private val dataFile: File = File(root, "data.json")

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    fun load(): UserTaskData {
        if (!dataFile.isFile) return UserTaskData()
        return runCatching {
            json.decodeFromString<UserTaskData>(dataFile.readText())
        }.getOrElse { UserTaskData() }
    }

    fun save(data: UserTaskData) {
        root.mkdirs()
        dataFile.writeText(json.encodeToString(data))
    }

    fun addTemplate(name: String, png: ByteArray): UserTemplate {
        val fileName = UUID.randomUUID().toString() + ".png"
        templatesDir.mkdirs()
        File(templatesDir, fileName).writeBytes(png)
        val template = UserTemplate(name = name.ifBlank { "模板" }, fileName = fileName)
        val data = load()
        save(data.copy(templates = data.templates + template))
        return template
    }

    fun templateFile(template: UserTemplate): File = File(templatesDir, template.fileName)

    /** 生成 MaaFramework 可直接加载的 resource 目录，返回其根路径。 */
    fun materializeResource(
        task: UserTask,
        data: UserTaskData,
        resolution: DisplayResolution = DisplayResolution(1280, 720),
    ): File {
        val resourceDir = File(resourcesDir, task.id)
        resourceDir.deleteRecursively()
        val pipelineDir = File(resourceDir, "pipeline").apply { mkdirs() }
        val imageDir = File(resourceDir, "image").apply { mkdirs() }

        val usedTemplates = task.steps
            .flatMap { listOfNotNull(it.templateId) + it.condition?.templateIds.orEmpty() }
            .distinct()
            .mapNotNull { id -> data.templates.firstOrNull { it.id == id } }
        usedTemplates.forEach { template ->
            val source = templateFile(template)
            require(source.isFile) { "模板文件缺失：${template.name}" }
            source.copyTo(File(imageDir, template.fileName), overwrite = true)
        }

        val pipeline: JsonObject = UserTaskPipeline.build(task, data.templates, resolution)
        File(pipelineDir, "task.json").writeText(
            json.encodeToString(JsonObject.serializer(), pipeline),
        )
        return resourceDir
    }
}
