package com.nikkeauto

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nikkeauto.bg.BgClient
import com.nikkeauto.bg.BgTaskService
import com.nikkeauto.bg.BgTestActivity
import com.nikkeauto.bg.GameMute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val PermGreen = Color(0xFF1F7A4D)

/** 目前的權限狀態，回到 App 時重新讀。 */
data class PermState(
    val shizuku: BgClient.Step,
    val a11y: Boolean,
    val notif: Boolean,
    val battery: Boolean,
    val exactAlarm: Boolean,
) {
    /** 目前執行方式需要的項目：已就緒數／總數。 */
    fun readyCount(bg: Boolean): Pair<Int, Int> {
        val need = if (bg) listOf(shizuku == BgClient.Step.READY, notif, battery) else listOf(a11y, notif)
        return need.count { it } to need.size
    }
}

fun readPerms(ctx: Context): PermState = PermState(
    shizuku = BgClient.step(ctx),
    a11y = AutoService.connected.value,
    notif = NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
    battery = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName),
    exactAlarm = Build.VERSION.SDK_INT < 31 || (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms(),
)

/** 回到 App 時自動更新的權限狀態。 */
@Composable
fun rememberPerms(): PermState {
    val ctx = LocalContext.current
    val connected by AutoService.connected.collectAsState()
    var st by remember { mutableStateOf(readPerms(ctx)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) st = readPerms(ctx) }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    return st.copy(a11y = connected)
}

/** 手機品牌要另外開的開發者選項；沒有就回 null。 */
private fun brandTip(): Pair<String, String>? {
    val b = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
    return when {
        listOf("xiaomi", "redmi", "poco").any { it in b } ->
            "USB 偵錯（安全設定）" to "小米／Redmi 要在開發者選項開啟這項，不然背景模式點不到遊戲。改完後到 Shizuku 停止再重新啟動。"
        listOf("oppo", "oneplus", "realme").any { it in b } ->
            "停用權限監控" to "OPPO／一加／realme 要在開發者選項接近最底部開啟「停用權限監控」（ColorOS 16.0.7 以上改名「停用系統最佳化」）。改完後到 Shizuku 停止再重新啟動。"
        listOf("vivo", "iqoo").any { it in b } ->
            "USB 模擬點擊" to "vivo／iQOO 如果開發者選項有「USB 模擬點擊」，請開啟。改完後到 Shizuku 停止再重新啟動。"
        else -> null
    }
}

private fun open(ctx: Context, intent: Intent, fallback: Intent? = null) {
    try { ctx.startActivity(intent) } catch (_: Exception) { fallback?.let { try { ctx.startActivity(it) } catch (_: Exception) {} } }
}

/** 設定 → 權限管理。 */
@Composable
fun PermissionsPage(prefs: Prefs, modifier: Modifier, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val p = rememberPerms()
    val bg = remember { prefs.bgMode }
    val bgRunning by BgTaskService.running.collectAsState()
    val scope = rememberCoroutineScope()
    var restoreMsg by remember { mutableStateOf<String?>(null) }
    val (ok, total) = p.readyCount(bg)

    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
            Spacer(Modifier.width(4.dp))
            Text("返回")
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(if (ok == total) cs.tertiaryContainer else cs.errorContainer).padding(16.dp),
        ) {
            Text("權限管理", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(
                "目前是${if (bg) "背景模式" else "無障礙模式"}：需要的 $total 項已完成 $ok 項。" +
                    if (ok == total) "可以開始執行。" else "沒打勾的請點右邊按鈕設定。",
                fontSize = 13.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 4.dp),
            )
        }

        PermGroup("背景模式" + if (bg) "（目前使用）" else "") {
            PermItem(
                Icons.Filled.Shield, "Shizuku",
                "讓瑪麗安助手建立看不見的背景螢幕、點擊遊戲、靜音遊戲。",
                ok = p.shizuku == BgClient.Step.READY,
                status = when (p.shizuku) {
                    BgClient.Step.READY -> "已就緒"
                    BgClient.Step.NOT_GRANTED -> "還沒授權給瑪麗安助手"
                    BgClient.Step.NOT_RUNNING -> "沒有在執行（手機重開機後要再啟動一次）"
                    BgClient.Step.MISSING -> "還沒安裝"
                },
                action = when (p.shizuku) {
                    BgClient.Step.READY -> null
                    BgClient.Step.NOT_GRANTED -> "授權"
                    BgClient.Step.NOT_RUNNING -> "開啟"
                    BgClient.Step.MISSING -> "下載"
                },
            ) {
                when (p.shizuku) {
                    BgClient.Step.NOT_GRANTED -> BgClient.requestPermission()
                    BgClient.Step.NOT_RUNNING -> BgClient.openShizuku(ctx)
                    else -> open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(BgClient.SHIZUKU_DOWNLOAD)))
                }
            }
            brandTip()?.let { (name, tip) ->
                PermItem(
                    Icons.Filled.DeveloperMode, name, tip, ok = null, status = "沒辦法自動檢查，請自己確認", action = "開發者選項",
                ) {
                    open(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Intent(Settings.ACTION_SETTINGS))
                }
            }
            PermItem(
                Icons.Filled.Science, "背景測試", "建立背景螢幕、開遊戲、讓助手自己點一次，確認這台手機能用背景模式。",
                ok = null, status = if (bgRunning) "執行中不能測試" else "需要時再做", action = if (bgRunning) null else "測試",
            ) { ctx.startActivity(Intent(ctx, BgTestActivity::class.java)) }
            if (prefs.muteRestore.isNotEmpty()) {
                PermItem(
                    Icons.Filled.VolumeOff, "遊戲聲音還沒恢復",
                    "上次執行被中斷，遊戲還在靜音。下次背景執行會自動恢復，也可以現在恢復。",
                    ok = false, status = restoreMsg ?: "需要 Shizuku",
                    action = if (bgRunning || p.shizuku != BgClient.Step.READY) null else "恢復聲音",
                ) {
                    scope.launch {
                        restoreMsg = "恢復中…"
                        val s = BgClient.connect()
                        restoreMsg = if (s == null) "連不上 Shizuku" else
                            withContext(Dispatchers.IO) { GameMute.end(prefs, s) } ?: "已恢復遊戲聲音"
                        BgClient.disconnect()
                    }
                }
            }
        }

        PermGroup("兩種模式都需要") {
            PermItem(
                Icons.Filled.Notifications, "通知", "顯示執行進度、停止鈕、跑完和失敗的提醒。",
                ok = p.notif, status = if (p.notif) "已允許" else "沒有允許", action = if (p.notif) null else "開啟",
            ) {
                open(ctx, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            }
            PermItem(
                Icons.Filled.BatteryChargingFull, "電池使用不受限制", "避免跑到一半被系統省電關掉（背景模式一定要開）。",
                ok = p.battery, status = if (p.battery) "已設定" else "沒設定", action = if (p.battery) null else "設定",
            ) {
                open(
                    ctx, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")),
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                )
            }
        }

        PermGroup("無障礙模式" + if (!bg) "（目前使用）" else "") {
            PermItem(
                Icons.Filled.Accessibility, "無障礙服務", "遊戲開在前景時用來截圖和點擊；自動推圖、HUD 圓鈕都需要它。",
                ok = p.a11y, status = if (p.a11y) "已開啟" else "未開啟", action = if (p.a11y) null else "開啟",
            ) { open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }

        PermGroup("定時執行") {
            PermItem(
                Icons.Filled.Alarm, "鬧鐘與提醒", "讓「定時自動執行一鍵日常」準時開始。沒開時間可能會延後。",
                ok = p.exactAlarm, status = if (p.exactAlarm) "已允許" else "沒有允許",
                action = if (p.exactAlarm || Build.VERSION.SDK_INT < 31) null else "開啟",
            ) {
                open(ctx, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${ctx.packageName}")))
            }
        }

        Text(
            "瑪麗安助手不需要讀取聯絡人、相機、定位等個人資料。上面每一項都可以隨時到系統設定關掉。",
            fontSize = 12.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PermGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)) {
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp))
        content()
        Spacer(Modifier.height(6.dp))
    }
}

/** ok：true = 已完成、false = 未完成、null = 無法自動檢查。 */
@Composable
private fun PermItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, desc: String,
    ok: Boolean?, status: String, action: String?, onAction: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(desc, fontSize = 12.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                val (ic, tint) = when (ok) {
                    true -> Icons.Filled.CheckCircle to PermGreen
                    false -> Icons.Filled.ErrorOutline to cs.error
                    null -> Icons.Filled.HelpOutline to cs.outline
                }
                Icon(ic, null, tint = tint, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(status, fontSize = 12.sp, color = tint)
            }
        }
        if (action != null) {
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(action) }
        }
    }
}
