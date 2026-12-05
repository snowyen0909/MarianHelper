package com.nikkeauto

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nikkeauto.bg.BgClient
import com.nikkeauto.bg.BgTestActivity

private val OK_GREEN = Color(0xFF2E7D32)

private fun ignoringBattery(ctx: Context) =
    (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)

/** 設定頁最上面：一鍵日常用哪種方式執行，選背景模式時列出需要的權限。 */
@Composable
fun RunModeCard(prefs: Prefs, running: Boolean) {
    val ctx = LocalContext.current
    var bg by remember { mutableStateOf(prefs.bgMode) }
    var shizuku by remember { mutableStateOf(BgClient.step(ctx)) }
    var notif by remember { mutableStateOf(NotificationManagerCompat.from(ctx).areNotificationsEnabled()) }
    var battery by remember { mutableStateOf(ignoringBattery(ctx)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                shizuku = BgClient.step(ctx)
                notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled()
                battery = ignoringBattery(ctx)
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Card(
        Modifier.fillMaxWidth(), shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("執行方式", style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            ModeRow(!bg, "無障礙模式", "遊戲開在前景，用無障礙服務操作。設定最簡單。", enabled = !running) {
                bg = false; prefs.bgMode = false
            }
            ModeRow(bg, "背景模式（實驗）", "遊戲在看不見的背景螢幕裡跑，手機可以照常使用。需要 Shizuku。", enabled = !running) {
                bg = true; prefs.bgMode = true
            }
            if (bg) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text("背景模式需要的權限", style = MaterialTheme.typography.labelLarge)
                PermRow(
                    "Shizuku", shizuku == BgClient.Step.READY,
                    when (shizuku) {
                        BgClient.Step.READY -> "已就緒"
                        BgClient.Step.NOT_GRANTED -> "還沒授權給瑪麗安助手"
                        BgClient.Step.NOT_RUNNING -> "沒有在執行（重開機後要再按一次啟動）"
                        BgClient.Step.MISSING -> "還沒安裝"
                    },
                    "設定",
                ) { ctx.startActivity(Intent(ctx, BgTestActivity::class.java)) }
                PermRow("通知", notif, if (notif) "已允許：執行中在通知欄顯示進度和停止鈕" else "沒有允許，看不到進度和停止鈕", "開啟") {
                    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
                }
                PermRow("電池使用不受限制", battery, if (battery) "已設定" else "沒設定，跑到一半可能被系統省電關掉", "設定") {
                    try {
                        ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:${ctx.packageName}")))
                    } catch (_: Exception) {
                        ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                    }
                }
                Text(
                    "執行中請保持螢幕亮著、不要鎖定。跑完會自動關掉遊戲；中途停止的話遊戲會回到手機螢幕。自動推圖目前只能用無障礙模式。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
                TextButton(onClick = { ctx.startActivity(Intent(ctx, BgTestActivity::class.java)) }) {
                    Text("權限引導與背景測試")
                }
            }
        }
    }
}

@Composable
private fun ModeRow(selected: Boolean, title: String, desc: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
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

@Composable
private fun PermRow(title: String, ok: Boolean, detail: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline, null,
            tint = if (ok) OK_GREEN else MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall,
                color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        }
        if (!ok) FilledTonalButton(onClick = onAction) { Text(action) }
    }
}
