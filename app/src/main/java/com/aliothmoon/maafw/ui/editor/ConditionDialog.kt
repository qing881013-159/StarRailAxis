package com.aliothmoon.maafw.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aliothmoon.maafw.editor.UserCondition
import com.aliothmoon.maafw.editor.UserGate
import com.aliothmoon.maafw.editor.UserTemplate
import com.aliothmoon.maafw.ui.components.MaaButton

@Composable
internal fun ConditionDialog(initial: UserCondition?, templates: List<UserTemplate>, close: () -> Unit, save: (UserCondition?) -> Unit) {
    var gate by remember { mutableStateOf(initial?.gate ?: UserGate.AND) }
    var ids by remember { mutableStateOf(initial?.templateIds.orEmpty().filter { id -> templates.any { it.id == id } }) }
    var threshold by remember { mutableFloatStateOf(initial?.threshold ?: .8f) }
    AlertDialog(onDismissRequest = close, title = { Text("执行条件") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("条件成立才执行这一步，否则跳过并继续。")
            UserGate.entries.forEach { item ->
                FilterChip(selected = item == gate, onClick = {
                    gate = item
                    if (item == UserGate.NOT) ids = ids.take(1)
                }, label = { Text(item.title) }, modifier = Modifier.fillMaxWidth())
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text(if (gate == UserGate.NOT) "选择 1 张模板" else "选择 2–8 张模板 · 已选 ${ids.size}")
            if (templates.isEmpty()) Text("先用截图选区保存模板。删除点击步骤不会删除模板。")
            templates.forEachIndexed { index, template ->
                val selected = template.id in ids
                FilterChip(selected, onClick = {
                    ids = when {
                        selected -> ids - template.id
                        gate == UserGate.NOT -> listOf(template.id)
                        else -> ids + template.id
                    }
                }, enabled = selected || gate == UserGate.NOT || ids.size < 8,
                    label = { Text("${index + 1}. ${template.name}") })
            }
            Text("识别阈值 ${(threshold * 100).toInt()}%")
            Slider(threshold, { threshold = it }, valueRange = .5f..1f)
            if (initial != null) TextButton(onClick = { save(null) }) { Text("移除条件，始终执行") }
        }
    }, confirmButton = {
        MaaButton(onClick = { save(UserCondition(gate, ids, threshold)) }, enabled = gate.accepts(ids.size)) { Text("应用条件") }
    }, dismissButton = { TextButton(onClick = close) { Text("取消") } })
}
