package com.nikkeauto.bg

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nikkeauto.IBgService
import com.nikkeauto.appColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 背景模式可行性測試（實驗）。
 * 介面參考三月七小助手安卓版：上面是「權限引導」三步驟，下面是測試、檢查結果與遊戲畫面預覽。
 */
class BgTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = appColorScheme(this, isSystemInDarkTheme())) {
                BgTestScreen(onBack = { finish() })
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) BgClient.disconnect()
    }
}

private enum class Check { IDLE, RUN, OK, FAIL }

private class CheckItem(val title: String) {
    var state by mutableStateOf(Check.IDLE)
    var detail by mutableStateOf("")
    fun set(s: Check, d: String = "") { state = s; detail = d }
}

private data class Size(val label: String, val w: Int, val h: Int, val dpi: Int)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BgTestScreen(onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()

    // ---------- 權限狀態 ----------
    var step by remember { mutableStateOf(BgClient.step(ctx)) }
    val refresh = { step = BgClient.step(ctx) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) refresh() }
        val onPerm = Shizuku.OnRequestPermissionResultListener { _, _ -> refresh() }
        val onBinder = Shizuku.OnBinderReceivedListener { refresh() }
        val onDead = Shizuku.OnBinderDeadListener { refresh() }
        lifecycle.addObserver(obs)
        Shizuku.addRequestPermissionResultListener(onPerm)
        Shizuku.addBinderReceivedListenerSticky(onBinder)
        Shizuku.addBinderDeadListener(onDead)
        onDispose {
            lifecycle.removeObserver(obs)
            Shizuku.removeRequestPermissionResultListener(onPerm)
            Shizuku.removeBinderReceivedListener(onBinder)
            Shizuku.removeBinderDeadListener(onDead)
        }
    }

    // ---------- 測試設定 ----------
    val games = remember { BgClient.nikkePackages(ctx) }
    var game by remember { mutableStateOf(games.firstOrNull()?.first) }
    val metrics = ctx.resources.displayMetrics
    val sizes = remember {
        val sw = minOf(metrics.widthPixels, metrics.heightPixels)
        val sh = maxOf(metrics.widthPixels, metrics.heightPixels)
        listOf(
            Size("1080×2400", 1080, 2400, 440),
            Size("720×1600", 720, 1600, 320),
            Size("本機 ${sw}×${sh}", sw, sh, metrics.densityDpi),
        )
    }
    var size by remember { mutableStateOf(sizes[0]) }
    var forceStop by remember { mutableStateOf(true) }

    // ---------- 測試狀態 ----------
    val checks = remember {
        listOf("連上背景服務", "建立虛擬螢幕", "在虛擬螢幕啟動遊戲", "收到遊戲畫面", "畫面不是全黑", "點擊送達遊戲")
            .map { CheckItem(it) }
    }
    val cService = checks[0]; val cDisplay = checks[1]; val cStart = checks[2]
    val cFrame = checks[3]; val cBright = checks[4]; val cTap = checks[5]
    var running by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var displayId by remember { mutableIntStateOf(-1) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var frames by remember { mutableLongStateOf(0L) }
    val logs = remember { mutableStateListOf<String>() }
    var svc by remember { mutableStateOf<IBgService?>(null) }
    val time = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    fun log(s: String) {
        s.trimEnd().lines().forEach { logs += "${time.format(Date())}  $it" }
        while (logs.size > 200) logs.removeAt(0)
    }

    fun stop() {
        val s = svc
        running = false
        scope.launch {
            withContext(Dispatchers.IO) {
                try { s?.release()?.let { log(it + "，遊戲應該回到手機螢幕") } } catch (t: Throwable) { log("釋放失敗：$t") }
            }
            displayId = -1
        }
    }

    fun start() {
        val pkg = game ?: return
        checks.forEach { it.set(Check.IDLE) }
        preview = null; frames = 0
        busy = true
        scope.launch {
            try {
                cService.set(Check.RUN)
                log("連線到背景服務（Shizuku uid=${BgClient.serverUid()}）")
                val s = BgClient.connect()
                if (s == null) { cService.set(Check.FAIL, "15 秒內沒連上，請確認 Shizuku 正在執行"); return@launch }
                svc = s
                val info = withContext(Dispatchers.IO) { s.init() }
                log(info)
                cService.set(Check.OK, if (BgClient.serverUid() == 0) "Root 模式" else "ADB 模式")

                cDisplay.set(Check.RUN)
                val id = withContext(Dispatchers.IO) { s.createDisplay(size.w, size.h, size.dpi) }
                if (id < 0) {
                    val err = withContext(Dispatchers.IO) { s.lastError() }
                    log(err); cDisplay.set(Check.FAIL, err); return@launch
                }
                displayId = id
                cDisplay.set(Check.OK, "編號 $id，${size.w}×${size.h}")
                log("虛擬螢幕 $id 建立完成")

                cStart.set(Check.RUN)
                val out = withContext(Dispatchers.IO) { s.startGame(pkg, id, forceStop) }
                log(out)
                val bad = out.contains("Error", true) || out.contains("Exception") || out.contains("找不到")
                cStart.set(if (bad) Check.FAIL else Check.OK, if (bad) "看下方診斷紀錄" else pkg)
                if (bad) return@launch
                cFrame.set(Check.RUN, "等待遊戲畫面…")
                cBright.set(Check.RUN, "遊戲載入可能要一兩分鐘")
                running = true
            } catch (t: Throwable) {
                log("發生錯誤：$t")
            } finally {
                busy = false
            }
        }
    }

    // 預覽：每 0.7 秒取一張
    LaunchedEffect(running) {
        while (running) {
            val s = svc ?: break
            try {
                val bytes = withContext(Dispatchers.IO) { s.frame(540, 70) }
                val stats = withContext(Dispatchers.IO) { s.frameStats() }.split(",")
                frames = stats.getOrNull(0)?.toLongOrNull() ?: 0
                val luma = stats.getOrNull(1)?.toIntOrNull() ?: -1
                if (bytes.isNotEmpty()) {
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { preview = it.asImageBitmap() }
                }
                if (frames > 0) cFrame.set(Check.OK, "已收到 $frames 張")
                if (luma > 15 && cBright.state != Check.OK) { cBright.set(Check.OK, "平均亮度 $luma"); log("畫面有內容（平均亮度 $luma）") }
            } catch (t: Throwable) {
                log("背景服務中斷：$t")
                cService.set(Check.FAIL, "服務中斷")
                running = false
            }
            delay(700)
        }
    }

    fun inject(desc: String, block: (IBgService) -> Boolean) {
        val s = svc ?: return
        if (displayId < 0) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) { try { block(s) } catch (t: Throwable) { false } }
            if (ok) {
                if (cTap.state != Check.OK) cTap.set(Check.OK, "系統回報已送到遊戲視窗")
                log("$desc：已送達")
            } else {
                val err = withContext(Dispatchers.IO) { try { s.lastError() } catch (_: Throwable) { "" } }
                cTap.set(Check.FAIL, err.ifEmpty { "沒有送到任何視窗" })
                log("$desc：失敗 $err")
            }
        }
    }

    fun saveShot() {
        val s = svc ?: return
        scope.launch {
            val bytes = withContext(Dispatchers.IO) { try { s.frame(0, 85) } catch (_: Throwable) { ByteArray(0) } }
            if (bytes.isEmpty()) { Toast.makeText(ctx, "還沒有畫面", Toast.LENGTH_SHORT).show(); return@launch }
            val ok = withContext(Dispatchers.IO) {
                try {
                    val name = "bg_" + SimpleDateFormat("MMdd_HHmmss", Locale.US).format(Date()) + ".jpg"
                    val v = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MarianHelper")
                    }
                    val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
                    uri?.let { ctx.contentResolver.openOutputStream(it)?.use { o -> o.write(bytes) } } != null
                } catch (_: Throwable) { false }
            }
            Toast.makeText(ctx, if (ok) "已存到相簿 Pictures/MarianHelper" else "存檔失敗", Toast.LENGTH_SHORT).show()
        }
    }

    fun report(): String = buildString {
        appendLine("瑪麗安助手 背景模式測試報告")
        appendLine("App ${com.nikkeauto.BuildConfig.VERSION_NAME}，Android ${Build.VERSION.RELEASE}（SDK ${Build.VERSION.SDK_INT}），${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("遊戲：${game ?: "未選"}，虛擬螢幕 ${size.w}×${size.h} dpi ${size.dpi}")
        appendLine("Shizuku：${step}，uid=${BgClient.serverUid()}")
        checks.forEach { appendLine("${mark(it.state)} ${it.title}  ${it.detail}") }
        appendLine("---- 診斷紀錄 ----")
        logs.forEach { appendLine(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("背景模式測試")
                        Text("實驗功能", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Filled.ArrowBack, "返回") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Text(
                    "背景模式讓妮姬在一塊看不見的虛擬螢幕裡執行，手機可以照常使用。這一頁只測試妮姬能不能這樣跑，" +
                        "不會影響推圖和一鍵日常。需要 Shizuku（不用 Root）。",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }

            // ================= 權限引導 =================
            SectionTitle("權限引導")
            val stepIndex = step.ordinal   // MISSING=0 … READY=3
            StepCard(
                1, "安裝 Shizuku",
                status = if (stepIndex >= 1) "已安裝" else "未安裝", done = stepIndex >= 1,
                detail = "Shizuku 是免費開源的工具，借用手機內建的偵錯功能，讓 App 取得建立虛擬螢幕和模擬點擊的權限，不需要 Root，也不會修改系統。",
            ) {
                if (stepIndex < 1) FilledTonalButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BgClient.SHIZUKU_DOWNLOAD)))
                }) { Text("前往下載") }
            }
            StepCard(
                2, "啟動 Shizuku 服務",
                status = when { stepIndex >= 2 -> "正在執行"; stepIndex == 1 -> "未執行"; else -> "安裝後再啟動" },
                done = stepIndex >= 2,
                detail = "本機是 Android ${Build.VERSION.RELEASE}，用「無線偵錯」啟動，全程只用手機，需要連著 Wi‑Fi。",
            ) {
                var open by remember { mutableStateOf(stepIndex == 1) }
                TextButton(onClick = { open = !open }) {
                    Text(if (open) "收起步驟" else "怎麼啟動")
                    Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                }
                if (open) {
                    Text(
                        "1. 設定 → 關於手機，連點「版本號」7 次，開啟開發者選項。\n" +
                            "2. 連上 Wi‑Fi，到開發者選項開啟「無線偵錯」。\n" +
                            "3. 打開 Shizuku，在「透過無線偵錯啟動」點「配對」，允許它的通知。\n" +
                            "4. 回到「無線偵錯」，點「使用配對碼配對裝置」，記下 6 位數配對碼。\n" +
                            "5. 下拉通知欄，在 Shizuku 的通知裡輸入配對碼。\n" +
                            "6. 回到 Shizuku 點「啟動」，看到「正在執行」就完成了。\n\n" +
                            "配對只要做一次；手機重開機後 Shizuku 會停止，要再打開它按一次「啟動」。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (stepIndex == 1) FilledTonalButton(onClick = {
                    if (!BgClient.openShizuku(ctx)) Toast.makeText(ctx, "打不開 Shizuku", Toast.LENGTH_SHORT).show()
                }) { Text("打開 Shizuku") }
            }
            StepCard(
                3, "允許瑪麗安助手使用",
                status = when { stepIndex >= 3 -> "已授權"; stepIndex == 2 -> "未授權"; else -> "服務執行後再授權" },
                done = stepIndex >= 3,
                detail = "點下面的按鈕，在跳出的視窗選「始終允許」。沒有跳出視窗的話，到 Shizuku 的「已授權的應用」手動開啟瑪麗安助手。",
            ) {
                if (stepIndex == 2) FilledTonalButton(onClick = { BgClient.requestPermission() }) { Text("授權") }
            }
            if (step == BgClient.Step.READY) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CheckCircle, null, tint = GOOD)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("權限已就緒", fontWeight = FontWeight.SemiBold)
                            Text(
                                if (BgClient.serverUid() == 0) "Shizuku 以 Root 模式執行" else "Shizuku 以 ADB 模式執行",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }

            // ================= 測試 =================
            SectionTitle("開始測試")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("遊戲", style = MaterialTheme.typography.labelLarge)
                    if (games.isEmpty()) {
                        Text("手機上找不到妮姬", color = MaterialTheme.colorScheme.error)
                    } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        games.forEach { (pkg, label) ->
                            FilterChip(selected = game == pkg, onClick = { game = pkg }, enabled = !running && !busy,
                                label = { Text(label) })
                        }
                    }
                    Text("虛擬螢幕大小", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        sizes.forEach { s ->
                            FilterChip(selected = size == s, onClick = { size = s }, enabled = !running && !busy,
                                label = { Text(s.label) })
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("先關閉遊戲再啟動", style = MaterialTheme.typography.bodyMedium)
                            Text("遊戲已經開著時，要先關掉才能開到虛擬螢幕上",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = forceStop, onCheckedChange = { forceStop = it }, enabled = !running && !busy)
                    }
                    if (!running) {
                        Button(
                            onClick = { start() },
                            enabled = step == BgClient.Step.READY && game != null && !busy,
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else Icon(Icons.Filled.PlayArrow, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (busy) "準備中…" else "開始測試")
                        }
                    } else {
                        OutlinedButton(onClick = { stop() }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                            Icon(Icons.Filled.Stop, null)
                            Spacer(Modifier.width(8.dp))
                            Text("停止（遊戲回到手機螢幕）")
                        }
                    }
                }
            }

            // ================= 檢查結果 =================
            SectionTitle("檢查結果")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(vertical = 8.dp)) {
                    checks.forEachIndexed { i, c ->
                        CheckRow(c)
                        if (i < checks.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    }
                }
            }

            // ================= 遊戲畫面 =================
            SectionTitle("遊戲畫面")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "這是虛擬螢幕裡的畫面。點一下畫面＝在遊戲裡點那個位置，按住拖曳＝滑動，可以用來登入和測試點擊準不準。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Box(
                        Modifier.fillMaxWidth(0.62f).align(Alignment.CenterHorizontally)
                            .aspectRatio(size.w / size.h.toFloat())
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.Black)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            .pointerInput(displayId, size) {
                                detectTapGestures { o ->
                                    val x = o.x / this.size.width * size.w
                                    val y = o.y / this.size.height * size.h
                                    inject("點擊 (${x.toInt()}, ${y.toInt()})") { it.tap(displayId, x, y) }
                                }
                            }
                            .pointerInput(displayId, size) {
                                var sx = 0f; var sy = 0f; var ex = 0f; var ey = 0f
                                detectDragGestures(
                                    onDragStart = { o -> sx = o.x; sy = o.y; ex = o.x; ey = o.y },
                                    onDrag = { ch, d -> ch.consume(); ex += d.x; ey += d.y },
                                    onDragEnd = {
                                        val k = size.w / this.size.width.toFloat()
                                        val k2 = size.h / this.size.height.toFloat()
                                        inject("滑動") { it.swipe(displayId, sx * k, sy * k2, ex * k, ey * k2, 300) }
                                    },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val p = preview
                        if (p != null) Image(p, "遊戲畫面", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        else Text(if (running) "等待畫面…" else "尚未開始", color = Color.White.copy(alpha = 0.7f))
                    }
                    if (running) Text("已收到 $frames 張畫面", style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.align(Alignment.CenterHorizontally))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { inject("返回鍵") { it.back(displayId) } }, enabled = running,
                            modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Undo, null); Spacer(Modifier.width(6.dp)); Text("返回鍵")
                        }
                        OutlinedButton(onClick = { saveShot() }, enabled = running, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("存截圖")
                        }
                    }
                }
            }

            // ================= 回報 =================
            SectionTitle("請幫忙確認")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "1. 遊戲能不能在虛擬螢幕裡登入、進到大廳？\n" +
                            "2. 預覽畫面正常嗎？有沒有黑屏、花屏、畫面比例怪？\n" +
                            "3. 點預覽畫面，遊戲有沒有在同一個位置反應？\n" +
                            "4. 執行時手機能不能照常用其他 App？會不會很燙？\n" +
                            "5. 按停止後，遊戲有沒有回到手機螢幕？\n" +
                            "6. 有沒有跳出防外掛、偵錯模式之類的警告？",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FilledTonalButton(onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(ClipData.newPlainText("背景模式測試報告", report()))
                        Toast.makeText(ctx, "已複製測試報告", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("複製測試報告")
                    }
                }
            }

            // ================= 診斷紀錄 =================
            SectionTitle("診斷紀錄")
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    if (logs.isEmpty()) "（還沒有紀錄）" else logs.takeLast(80).joinToString("\n"),
                    Modifier.padding(12.dp), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            SectionTitle("讓測試跑得順")
            Text(
                "• 小米、Redmi：開發者選項要開啟「USB 偵錯（安全設定）」，否則系統會擋模擬點擊。\n" +
                    "• OPPO、一加、realme：點擊沒反應時，在開發者選項最下面開啟「停用權限監控」，再重新啟動 Shizuku。\n" +
                    "• 遊戲登入畫面可能會短暫跳到手機螢幕上，先不要碰螢幕。\n" +
                    "• 測試期間不要在其他裝置登入同一個帳號。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

private val GOOD = Color(0xFF2E7D32)

private fun mark(s: Check) = when (s) {
    Check.OK -> "✓"; Check.FAIL -> "✗"; Check.RUN -> "…"; Check.IDLE -> "－"
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun StepCard(
    n: Int, title: String, status: String, done: Boolean, detail: String,
    actions: @Composable () -> Unit,
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
                        .background(if (done) GOOD else MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    if (done) Icon(Icons.Filled.CheckCircle, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    else Text("$n", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (done) GOOD.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(status, Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (done) GOOD else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (!done) {
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                actions()
            }
        }
    }
}

@Composable
private fun CheckRow(c: CheckItem) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            when (c.state) {
                Check.OK -> Icon(Icons.Filled.CheckCircle, null, tint = GOOD)
                Check.FAIL -> Icon(Icons.Filled.Error, null, tint = MaterialTheme.colorScheme.error)
                Check.RUN -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Check.IDLE -> Icon(Icons.Filled.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, style = MaterialTheme.typography.bodyLarge)
            if (c.detail.isNotEmpty()) Text(c.detail, style = MaterialTheme.typography.bodySmall,
                color = if (c.state == Check.FAIL) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
