package com.nikkeauto

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

private val OK_GREEN = Color(0xFF1F7A4D)

/** 設定頁最上面：一鍵日常用哪種方式執行、背景靜音、權限管理入口。 */
@Composable
fun RunModeCard(prefs: Prefs, running: Boolean, openPerms: () -> Unit) {
    var bg by remember { mutableStateOf(prefs.bgMode) }
    var mute by remember { mutableStateOf(prefs.muteGame) }
    val perms = rememberPerms()
    val (ok, total) = perms.readyCount(bg)

    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Text("執行方式", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp))
            ModeRow(!bg, "無障礙模式", "遊戲開在前景，用無障礙服務操作。設定最簡單。", enabled = !running) {
                bg = false; prefs.bgMode = false
            }
            ModeRow(bg, "背景模式（實驗）", "遊戲在看不見的背景螢幕裡跑，手機可以照常使用。需要 Shizuku。", enabled = !running) {
                bg = true; prefs.bgMode = true
            }
            if (bg) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("執行時靜音遊戲") },
                    supportingContent = { Text("只把遊戲靜音，不影響音樂和其他 App；跑完或停止後自動恢復。") },
                    trailingContent = { Switch(checked = mute, onCheckedChange = { mute = it; prefs.muteGame = it }) },
                )
            }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = openPerms).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (ok == total) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
                    tint = if (ok == total) OK_GREEN else MaterialTheme.colorScheme.error, modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("權限管理", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        if (ok == total) "${if (bg) "背景模式" else "無障礙模式"}需要的權限都已就緒"
                        else "還有 ${total - ok} 項沒設定，點這裡處理",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok == total) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
            }
            if (bg) Text(
                "執行中請保持螢幕亮著、不要鎖定。自動推圖也能用背景模式（橫屏困難模式除外）。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun ModeRow(selected: Boolean, title: String, desc: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
