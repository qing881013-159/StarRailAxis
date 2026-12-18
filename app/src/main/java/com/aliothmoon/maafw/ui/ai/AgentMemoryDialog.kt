package com.aliothmoon.maafw.ui.ai

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aliothmoon.maafw.ai.AiMemory
import com.aliothmoon.maafw.ai.AiMemoryStore
import com.aliothmoon.maafw.ui.components.MaaButton

@Composable
internal fun AgentMemoryDialog(store: AiMemoryStore, close: () -> Unit) {
    var memories by remember { mutableStateOf(store.list()) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Agent 记忆（内置默认）") },
        text = { Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("只会记住你在此处明确保存的内容；每次聊天会作为提示上下文附加。最多 100 条，每条 240 字。")
            OutlinedTextField(draft, { if (it.length <= 240) draft = it }, label = { Text("写入一条记忆") }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MaaButton(onClick = {
                    if (store.remember(draft)) { draft = ""; memories = store.list(); status = "已保存" }
                    else status = "内容为空、过长或看起来像凭据，未保存。"
                }) { Text("记住") }
            }
            if (status.isNotBlank()) Text(status)
            LazyColumn { items(memories, key = AiMemory::id) { item ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(item.text, Modifier.weight(1f))
                    TextButton(onClick = { store.forget(item.id); memories = store.list() }) { Text("删除") }
                }
            } }
        } }, confirmButton = { TextButton(onClick = close) { Text("完成") } })
}
