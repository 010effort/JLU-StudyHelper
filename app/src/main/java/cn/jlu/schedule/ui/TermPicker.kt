package cn.jlu.schedule.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.jlu.schedule.data.JwNativeClient
import java.time.LocalDate

/**
 * 通用学年学期选择弹窗：通过“上一学年 / 下一学年”和“第 1 / 2 学期”选择目标学期。
 * 两个学年按钮使用相同的权重、内边距和单行文本，避免在窄屏上换行或样式不一致。
 */
@Composable
fun TermPickerDialog(
    title: String,
    currentTerm: String,
    busy: Boolean = false,
    confirmText: String = "确定",
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val parts = currentTerm.split("-")
    val defaultYear = parts.getOrNull(0)?.toIntOrNull() ?: LocalDate.now().year
    val defaultTerm = parts.getOrNull(2)?.toIntOrNull()?.coerceIn(1, 2) ?: 1
    var yearStart by remember(currentTerm) { mutableIntStateOf(defaultYear) }
    var termPart by remember(currentTerm) { mutableIntStateOf(defaultTerm) }
    val targetTerm = "$yearStart-${yearStart + 1}-$termPart"
    val compactPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "选择学年和学期：",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { yearStart -= 1 },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = compactPadding
                    ) { Text("上一学年", fontSize = 13.sp, maxLines = 1, softWrap = false) }
                    Text(
                        "$yearStart-${yearStart + 1}学年",
                        modifier = Modifier.weight(1.35f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 13.sp,
                        maxLines = 1
                    )
                    OutlinedButton(
                        onClick = { yearStart += 1 },
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = compactPadding
                    ) { Text("下一学年", fontSize = 13.sp, maxLines = 1, softWrap = false) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = termPart == 1,
                        onClick = { termPart = 1 },
                        enabled = !busy,
                        label = { Text("第1学期") }
                    )
                    FilterChip(
                        selected = termPart == 2,
                        onClick = { termPart = 2 },
                        enabled = !busy,
                        label = { Text("第2学期") }
                    )
                }
                Text(
                    "目标：${JwNativeClient.formatTermName(targetTerm)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                if (busy) {
                    Text("正在处理…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy && targetTerm != currentTerm,
                onClick = { onConfirm(targetTerm) }
            ) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("取消") }
        }
    )
}
