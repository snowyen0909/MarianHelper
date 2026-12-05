package com.nikkeauto.bg

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nikkeauto.IBgService
import com.nikkeauto.ScreenReader
import com.nikkeauto.appColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * 背景模式可行性測試（實驗）。
 * 介面參考三月七小助手安卓版：權限沒好時顯示引導，好了只留一行狀態；
 * 主體是虛擬螢幕的遊戲畫面，加上「讓瑪麗安助手自己點」的自動測試。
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

private val GOOD = Color(0xFF2E7D32)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BgTestScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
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
    val basic = remember {
        listOf("連上背景服務", "建立虛擬螢幕", "在虛擬螢幕啟動遊戲", "收到遊戲畫面").map { CheckItem(it) }
    }
    val auto = remember {
        listOf("看得到遊戲裡的文字", "自己點擊後畫面有反應", "自己一路點到大廳").map { CheckItem(it) }
    }
    var running by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var autoRunning by remember { mutableStateOf(false) }
    var autoNow by remember { mutableStateOf("") }
    var displayId by remember { mutableIntStateOf(-1) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var frames by remember { mutableLongStateOf(0L) }
    var luma by remember { mutableIntStateOf(-1) }
    var manualTaps by remember { mutableIntStateOf(0) }
    val logs = remember { mutableStateListOf<String>() }
    var svc by remember { mutableStateOf<IBgService?>(null) }
    val time = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
    fun log(s: String) {
        s.trimEnd().lines().forEach { logs += "${time.format(Date())}  $it" }
        while (logs.size > 300) logs.removeAt(0)
    }

    fun stop() {
        val s = svc
        running = false
        autoRunning = false
        scope.launch {
            withContext(Dispatchers.IO) {
                try { s?.release()?.let { log("$it，遊戲應該回到手機螢幕") } } catch (t: Throwable) { log("釋放失敗：$t") }
            }
            displayId = -1
        }
    }

    fun start() {
        val pkg = game ?: return
        (basic + auto).forEach { it.set(Check.IDLE) }
        preview = null; frames = 0; luma = -1; manualTaps = 0
        busy = true
        scope.launch {
            val (cService, cDisplay, cStart, cFrame) = basic
            try {
                cService.set(Check.RUN)
                log("連線到背景服務（Shizuku uid=${BgClient.serverUid()}）")
                val s = BgClient.connect()
                if (s == null) { cService.set(Check.FAIL, "15 秒內沒連上，請確認 Shizuku 正在執行"); return@launch }
                svc = s
                log(withContext(Dispatchers.IO) { s.init() })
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
                cStart.set(if (bad) Check.FAIL else Check.OK, if (bad) "看診斷紀錄" else pkg)
                if (bad) return@launch
                cFrame.set(Check.RUN, "等待遊戲畫面…")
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
                luma = stats.getOrNull(1)?.toIntOrNull() ?: -1
                if (bytes.isNotEmpty()) {
                    withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
                        ?.let { preview = it.asImageBitmap() }
                }
                if (frames > 0) basic[3].set(Check.OK, "已收到 $frames 張，平均亮度 $luma")
            } catch (t: Throwable) {
                log("背景服務中斷：$t")
                basic[0].set(Check.FAIL, "服務中斷")
                running = false
            }
            delay(700)
        }
    }

    // ---------- 自動點擊測試：瑪麗安助手自己看畫面、自己點 ----------
    suspend fun grab(s: IBgService): Bitmap? {
        val bytes = withContext(Dispatchers.IO) { s.frame(720, 85) }
        if (bytes.isEmpty()) return null
        return withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
    }

    /** 兩張畫面的差異（0～255），取 40×40 個點的平均亮度差。 */
    fun diff(a: Bitmap, b: Bitmap): Int {
        if (a.width != b.width || a.height != b.height) return 255
        var sum = 0L
        var n = 0
        for (j in 1..40) for (i in 1..40) {
            val x = a.width * i / 41; val y = a.height * j / 41
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            val la = ((p shr 16 and 0xff) * 299 + (p shr 8 and 0xff) * 587 + (p and 0xff) * 114) / 1000
            val lb = ((q shr 16 and 0xff) * 299 + (q shr 8 and 0xff) * 587 + (q and 0xff) * 114) / 1000
            sum += abs(la - lb); n++
        }
        return (sum / n).toInt()
    }

    fun autoTest() {
        val s = svc ?: return
        val (aSee, aTap, aLobby) = auto
        auto.forEach { it.set(Check.IDLE) }
        autoRunning = true
        scope.launch {
            val reader = ScreenReader()
            log("自動點擊測試開始")
            try {
                aSee.set(Check.RUN)
                val end = System.currentTimeMillis() + 150_000
                var lastTap = 0L
                var touchTaps = 0
                while (autoRunning && running && System.currentTimeMillis() < end) {
                    autoNow = "讀取虛擬螢幕畫面…"
                    val bmp = grab(s)
                    if (bmp == null) { delay(1000); continue }
                    val lines = reader.read(bmp)
                    val texts = lines.filter { !it.isWord }
                    val k = size.w / bmp.width.toFloat()
                    if (texts.isNotEmpty() && aSee.state != Check.OK) {
                        aSee.set(Check.OK, "讀到 ${texts.size} 行字，例如「${texts.first().text.take(16)}」")
                        log("看得到文字：" + texts.take(6).joinToString("／") { it.text })
                    }

                    // 已經在大廳
                    val lobby = ScreenReader.find(lines, "方舟", "前哨基地", "作戰出擊", "作战出击")
                        ?.takeIf { it.box.exactCenterY() > bmp.height * 0.5f }
                    if (lobby != null) {
                        if (aTap.state != Check.OK) {
                            // 沒經過 TOUCH TO CONTINUE（遊戲本來就登入了）：點「方舟」測試，再按返回
                            autoNow = "點大廳的「${lobby.text}」測試點擊"
                            val x = lobby.box.exactCenterX() * k; val y = lobby.box.exactCenterY() * k
                            withContext(Dispatchers.IO) { s.tap(displayId, x, y) }
                            log("自己點了「${lobby.text}」(${x.toInt()}, ${y.toInt()})")
                            delay(3000)
                            val after = grab(s)
                            val d = if (after != null) diff(bmp, after) else 0
                            aTap.set(if (d >= 10) Check.OK else Check.FAIL,
                                if (d >= 10) "點「${lobby.text}」後畫面改變（差異 $d）" else "點了但畫面沒變（差異 $d）")
                            log("點擊後畫面差異 $d")
                            withContext(Dispatchers.IO) { s.back(displayId) }
                            log("按返回鍵回大廳")
                        }
                        aLobby.set(Check.OK, "看到大廳的「${lobby.text}」")
                        break
                    }

                    // 標題畫面：TOUCH TO CONTINUE
                    val touch = ScreenReader.find(lines, "TOUCHTOCONTINUE", "TOUCHTO", "TOCONTINU")
                    if (touch != null && System.currentTimeMillis() - lastTap > 5000) {
                        aTap.set(Check.RUN, "點 TOUCH TO CONTINUE…")
                        aLobby.set(Check.RUN, "進入遊戲中")
                        val x = touch.box.exactCenterX() * k; val y = touch.box.exactCenterY() * k
                        autoNow = "點 TOUCH TO CONTINUE"
                        val sent = withContext(Dispatchers.IO) { s.tap(displayId, x, y) }
                        touchTaps++
                        lastTap = System.currentTimeMillis()
                        log("自己點了 TOUCH TO CONTINUE (${x.toInt()}, ${y.toInt()})，系統回報${if (sent) "已送達" else "沒送達"}")
                        if (!sent) {
                            val err = withContext(Dispatchers.IO) { s.lastError() }
                            aTap.set(Check.FAIL, err.ifEmpty { "系統沒有把點擊送到遊戲" })
                            break
                        }
                        delay(3000)
                        val after = grab(s)
                        val d = if (after != null) diff(bmp, after) else 0
                        log("點擊後畫面差異 $d")
                        if (d >= 10) aTap.set(Check.OK, "點擊後畫面改變（差異 $d）")
                        else if (touchTaps >= 3) aTap.set(Check.FAIL, "點了 $touchTaps 次畫面都沒變")
                        continue
                    }

                    autoNow = if (texts.isEmpty()) "還沒看到文字，等遊戲載入…" else "等待標題畫面或大廳…"
                    delay(1500)
                }
                if (aSee.state != Check.OK) aSee.set(Check.FAIL,
                    if (luma in 0..20) "虛擬螢幕幾乎全黑：遊戲可能跑到手機螢幕上了" else "2 分半內都讀不到字")
                if (aLobby.state != Check.OK && autoRunning) aLobby.set(Check.FAIL, "2 分半內沒看到大廳（可能有公告視窗擋住）")
                if (aTap.state == Check.IDLE) aTap.set(Check.FAIL, "沒有找到可以點的目標")
            } catch (t: Throwable) {
                log("自動測試錯誤：$t")
            } finally {
                reader.close()
                autoRunning = false
                autoNow = ""
                log("自動點擊測試結束")
            }
        }
    }

    fun inject(desc: String, block: (IBgService) -> Boolean) {
        val s = svc ?: return
        if (displayId < 0) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) { try { block(s) } catch (_: Throwable) { false } }
            if (ok) manualTaps++
            val err = if (ok) "" else withContext(Dispatchers.IO) { try { s.lastError() } catch (_: Throwable) { "" } }
            log("$desc：${if (ok) "已送達" else "失敗 $err"}")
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
        appendLine("Shizuku：$step，uid=${BgClient.serverUid()}；手動點預覽 $manualTaps 次送達")
        (basic + auto).forEach { appendLine("${mark(it.state)} ${it.title}  ${it.detail}") }
        appendLine("---- 診斷紀錄 ----")
        logs.forEach { appendLine(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("背景模式測試")
                        Text("實驗功能・不影響推圖與一鍵日常", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ================= 1. 權限 =================
            if (step == BgClient.Step.READY) {
                ReadyBar(if (BgClient.serverUid() == 0) "Root 模式" else "ADB 模式")
            } else {
                PermissionGuide(step)
            }

            // ================= 2. 開始 / 停止 =================
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    var showSettings by remember { mutableStateOf(false) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("測試設定", style = MaterialTheme.typography.titleSmall)
                            Text(
                                (games.firstOrNull { it.first == game }?.second ?: "找不到妮姬") +
                                    "・${size.label}" + if (forceStop) "・先關閉遊戲" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        TextButton(onClick = { showSettings = !showSettings }, enabled = !running && !busy) {
                            Text(if (showSettings) "收起" else "修改")
                        }
                    }
                    AnimatedVisibility(showSettings && !running) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("遊戲", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                games.forEach { (pkg, label) ->
                                    FilterChip(selected = game == pkg, onClick = { game = pkg }, label = { Text(label) })
                                }
                            }
                            Text("虛擬螢幕大小", style = MaterialTheme.typography.labelLarge)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                sizes.forEach { s ->
                                    FilterChip(selected = size == s, onClick = { size = s }, label = { Text(s.label) })
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("先關閉遊戲再啟動", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = forceStop, onCheckedChange = { forceStop = it })
                            }
                        }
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
                    CheckList(basic)
                }
            }

            // ================= 3. 遊戲畫面 =================
            if (running || preview != null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("虛擬螢幕畫面", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                            Text("$frames 張・亮度 $luma", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (running && luma in 0..20 && frames > 30) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Warning, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("畫面幾乎全黑。遊戲如果出現在手機螢幕上，代表它跑出虛擬螢幕了。",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                        }
                        Box(
                            Modifier.fillMaxWidth(0.8f).align(Alignment.CenterHorizontally)
                                .aspectRatio(size.w / size.h.toFloat())
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                                .pointerInput(displayId, size) {
                                    detectTapGestures { o ->
                                        val x = o.x / this.size.width * size.w
                                        val y = o.y / this.size.height * size.h
                                        inject("手動點擊 (${x.toInt()}, ${y.toInt()})") { it.tap(displayId, x, y) }
                                    }
                                }
                                .pointerInput(displayId, size) {
                                    var sx = 0f; var sy = 0f; var ex = 0f; var ey = 0f
                                    detectDragGestures(
                                        onDragStart = { o -> sx = o.x; sy = o.y; ex = o.x; ey = o.y },
                                        onDrag = { ch, d -> ch.consume(); ex += d.x; ey += d.y },
                                        onDragEnd = {
                                            val kx = size.w / this.size.width.toFloat()
                                            val ky = size.h / this.size.height.toFloat()
                                            inject("手動滑動") { it.swipe(displayId, sx * kx, sy * ky, ex * kx, ey * ky, 300) }
                                        },
                                    )
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            val p = preview
                            if (p != null) Image(p, "遊戲畫面", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                            else Text("等待畫面…", color = Color.White.copy(alpha = 0.7f))
                        }
                        Text("點畫面＝在遊戲裡點那個位置，拖曳＝滑動", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterHorizontally))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { inject("返回鍵") { it.back(displayId) } }, enabled = running,
                                modifier = Modifier.weight(1f)) {
                                Icon(Icons.AutoMirrored.Filled.Undo, null); Spacer(Modifier.width(6.dp)); Text("返回鍵")
                            }
                            OutlinedButton(onClick = { saveShot() }, enabled = running, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Filled.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text("存截圖")
                            }
                        }
                    }
                }
            }

            // ================= 4. 自動點擊測試 =================
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("讓瑪麗安助手自己點", style = MaterialTheme.typography.titleSmall)
                    Text("瑪麗安助手讀虛擬螢幕的畫面，自己點 TOUCH TO CONTINUE 一路進到大廳；已經在大廳的話就點一下「方舟」再按返回。這一步才是真正的自動化測試。",
                        style = MaterialTheme.typography.bodySmall)
                    Button(
                        onClick = { if (autoRunning) autoRunning = false else autoTest() },
                        enabled = running,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        if (autoRunning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary)
                        else Icon(Icons.Filled.AutoMode, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (autoRunning) "停止自動測試" else if (running) "開始自動點擊測試" else "先按上方的開始測試")
                    }
                    if (autoNow.isNotEmpty()) Text(autoNow, style = MaterialTheme.typography.labelMedium)
                    CheckList(auto)
                }
            }

            // ================= 5. 回報 =================
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("回報結果", style = MaterialTheme.typography.titleSmall)
                    Text("測完按下面的按鈕，把報告貼給我。也請告訴我：遊戲有沒有出現在手機螢幕上、手機燙不燙、有沒有防外掛警告。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilledTonalButton(onClick = {
                        val cm = ctx.getSystemService(ClipboardManager::class.java)
                        cm.setPrimaryClip(ClipData.newPlainText("背景模式測試報告", report()))
                        Toast.makeText(ctx, "已複製測試報告", Toast.LENGTH_SHORT).show()
                    }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("複製測試報告")
                    }
                    Expandable("診斷紀錄（${logs.size} 行）") {
                        Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth()) {
                            Text(
                                if (logs.isEmpty()) "（還沒有紀錄）" else logs.takeLast(80).joinToString("\n"),
                                Modifier.padding(10.dp), fontFamily = FontFamily.Monospace, fontSize = 11.sp,
                                lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Expandable("點擊沒反應？") {
                        Text(
                            "• 小米、Redmi：開發者選項開啟「USB 偵錯（安全設定）」。\n" +
                                "• OPPO、一加、realme：開發者選項最下面開啟「停用權限監控」，再重新啟動 Shizuku。\n" +
                                "• 測試期間不要在其他裝置登入同一個帳號。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun mark(s: Check) = when (s) {
    Check.OK -> "✓"; Check.FAIL -> "✗"; Check.RUN -> "…"; Check.IDLE -> "－"
}

/** 權限好了：只留一行。 */
@Composable
private fun ReadyBar(mode: String) {
    Surface(shape = RoundedCornerShape(50), color = GOOD.copy(alpha = 0.12f), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, null, tint = GOOD, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Shizuku 權限已就緒・$mode", color = GOOD, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 權限沒好：三步驟引導，只展開目前這一步。 */
@Composable
private fun PermissionGuide(step: BgClient.Step) {
    val ctx = LocalContext.current
    val now = step.ordinal   // MISSING=0、NOT_RUNNING=1、NOT_GRANTED=2
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("先完成授權（只要一次）", style = MaterialTheme.typography.titleSmall)
            Text("背景模式要靠 Shizuku 才能建立看不見的螢幕、替你點遊戲。不需要 Root，也不會修改系統。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            GuideStep(1, "安裝 Shizuku", now) {
                FilledTonalButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BgClient.SHIZUKU_DOWNLOAD)))
                }) { Text("前往下載") }
            }
            GuideStep(2, "啟動 Shizuku（無線偵錯）", now) {
                Text(
                    "1. 設定 → 關於手機，連點「版本號」7 次開啟開發者選項。\n" +
                        "2. 連上 Wi‑Fi，在開發者選項開啟「無線偵錯」。\n" +
                        "3. 打開 Shizuku 點「配對」，允許它的通知。\n" +
                        "4. 在「無線偵錯」點「使用配對碼配對裝置」，把 6 位數配對碼輸入到 Shizuku 的通知裡。\n" +
                        "5. 回到 Shizuku 點「啟動」，看到「正在執行」就好。\n" +
                        "重開機後要再打開 Shizuku 按一次「啟動」。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FilledTonalButton(onClick = {
                    if (!BgClient.openShizuku(ctx)) Toast.makeText(ctx, "打不開 Shizuku", Toast.LENGTH_SHORT).show()
                }) { Text("打開 Shizuku") }
            }
            GuideStep(3, "允許瑪麗安助手使用", now) {
                Text("在跳出的視窗選「始終允許」。", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                FilledTonalButton(onClick = { BgClient.requestPermission() }) { Text("授權") }
            }
        }
    }
}

@Composable
private fun GuideStep(n: Int, title: String, now: Int, content: @Composable () -> Unit) {
    val done = now >= n
    val current = now == n - 1
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(
                when {
                    done -> GOOD
                    current -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
            ),
            contentAlignment = Alignment.Center,
        ) {
            if (done) Icon(Icons.Filled.CheckCircle, null, tint = Color.White, modifier = Modifier.size(16.dp))
            else Text("$n", fontWeight = FontWeight.Bold,
                color = if (current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                color = if (done || current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            if (current) content()
        }
    }
}

@Composable
private fun CheckList(items: List<CheckItem>) {
    Column {
        items.forEachIndexed { i, c ->
            if (i > 0) HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
                    when (c.state) {
                        Check.OK -> Icon(Icons.Filled.CheckCircle, null, tint = GOOD)
                        Check.FAIL -> Icon(Icons.Filled.Error, null, tint = MaterialTheme.colorScheme.error)
                        Check.RUN -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Check.IDLE -> Icon(Icons.Filled.RadioButtonUnchecked, null, tint = MaterialTheme.colorScheme.outline)
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.title, style = MaterialTheme.typography.bodyMedium)
                    if (c.detail.isNotEmpty()) Text(c.detail, style = MaterialTheme.typography.bodySmall,
                        color = if (c.state == Check.FAIL) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Expandable(title: String, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { open = !open }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
        }
        AnimatedVisibility(open) { content() }
    }
}
