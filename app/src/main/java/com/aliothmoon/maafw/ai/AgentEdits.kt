package com.aliothmoon.maafw.ai

import com.aliothmoon.maafw.domain.RunConfigurationId
import com.aliothmoon.maafw.domain.UserConfiguration
import com.aliothmoon.maafw.domain.duplicate
import com.aliothmoon.maafw.editor.UserTask
import com.aliothmoon.maafw.editor.UserTaskData

/** Revalidate the live data before applying a decoded operation. Never authorize by name. */
internal object AgentEdits {
    fun tasks(action: AgentAction, grant: AgentGrant, current: UserTaskData, snapshot: UserTaskData): UserTaskData =
        when (action.kind) {
            AgentAction.Kind.CREATE_TASK -> {
                require(grant.mayCreateTask)
                require(current.tasks.none { it.packageName == grant.targetPackage && it.name == action.name })
                current.copy(tasks = current.tasks + UserTask(name = checkNotNull(action.name),
                    packageName = grant.targetPackage, steps = checkNotNull(action.steps).steps))
            }
            AgentAction.Kind.REPLACE_STEPS -> {
                require(grant.mayEditTask)
                val task = current.tasks.single { it.id == grant.taskId }
                require(task.packageName == grant.targetPackage && task == snapshot.tasks.singleOrNull { it.id == task.id })
                current.copy(tasks = current.tasks.map { if (it.id == task.id) it.copy(steps = checkNotNull(action.steps).steps) else it })
            }
            else -> error("Not a task edit")
        }

    fun copyConfiguration(action: AgentAction, grant: AgentGrant, current: UserConfiguration,
                          snapshot: UserConfiguration, newId: RunConfigurationId): UserConfiguration {
        require(action.kind == AgentAction.Kind.COPY_CONFIGURATION && grant.mayCopyConfiguration)
        val sourceId = RunConfigurationId(checkNotNull(grant.configurationId))
        val source = requireNotNull(current.configuration(sourceId))
        require(source == snapshot.configuration(source.id))
        val name = checkNotNull(action.name)
        require(current.configuration(newId) == null && current.configurations.none { it.name == name })
        return current.copy(configurations = current.configurations + source.duplicate(newId, name))
    }
}
