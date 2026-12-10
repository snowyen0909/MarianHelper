package com.nikkeauto

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.nikkeauto.bg.BgClient
import com.nikkeauto.bg.BgTaskService
import com.nikkeauto.bg.BgTestActivity
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        val prefs = Prefs(this)
        Schedule.apply(this)
        setContent {
            MarianTheme {
                MainScreen(prefs) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
        }
    }
}

// ======================= 配色 =======================

private val LightScheme = lightColorScheme(
    primary = Color(0xFF4B32B8), onPrimary = Color.White,
    primaryContainer = Color(0xFFE4DCFA), onPrimaryContainer = Color(0xFF22175E),
    secondary = Color(0xFF5E5872), onSecondary = Color.White,
    secondaryContainer = Color(0xFFECE7F6), onSecondaryContainer = Color(0xFF1E1A2B),
    tertiary = Color(0xFF1F7A4D), tertiaryContainer = Color(0xFFDDF0E5), onTertiaryContainer = Color(0xFF0E3D25),
    background = Color(0xFFF5F2FA), onBackground = Color(0xFF1E1A2B),
    surface = Color(0xFFF5F2FA), onSurface = Color(0xFF1E1A2B),
    surfaceVariant = Color(0xFFECE7F6), onSurfaceVariant = Color(0xFF5E5872),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEFEAF8),
    surfaceContainerHighest = Color(0xFFECE7F6),
    outline = Color(0xFF8A8499), outlineVariant = Color(0xFFDDD6EA),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFF9DEDC), onErrorContainer = Color(0xFF410E0B),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFCBBEFF), onPrimary = Color(0xFF2A1A6E),
    primaryContainer = Color(0xFF3B2A8F), onPrimaryContainer = Color(0xFFE4DCFA),
    secondaryContainer = Color(0xFF2E2840), onSecondaryContainer = Color(0xFFE6E0F0),
    tertiary = Color(0xFF8BD5AE), tertiaryContainer = Color(0xFF1E4D35), onTertiaryContainer = Color(0xFFDDF0E5),
    background = Color(0xFF15121D), onBackground = Color(0xFFE8E2F0),
    surface = Color(0xFF15121D), onSurface = Color(0xFFE8E2F0),
    surfaceVariant = Color(0xFF2E2840), onSurfaceVariant = Color(0xFFCAC3D6),
    surfaceContainerLowest = Color(0xFF1D1926), surfaceContainerLow = Color(0xFF1D1926),
    surfaceContainer = Color(0xFF221E2C), surfaceContainerHigh = Color(0xFF2A2536),
    surfaceContainerHighest = Color(0xFF332D40),
)

@Composable
fun MarianTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme, content = content)
}

@Composable
private fun heroColor() = if (isSystemInDarkTheme()) Color(0xFF2B2445) else Color(0xFFEAE3FA)

private val Green = Color(0xFF1F7A4D)

// ======================= 主畫面 =======================

@Composable
private fun MainScreen(prefs: Prefs, openA11y: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var logSettings by rememberSaveable { mutableStateOf(false) }
    var permPage by rememberSaveable { mutableStateOf(false) }
    // 回到 App 時重新讀設定（權限、模式可能在別的畫面改過）
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) resumeTick++ }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { Header() },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                listOf(
                    Triple("首頁", Icons.Filled.Home, 0),
                    Triple("任務", Icons.AutoMirrored.Filled.ListAlt, 1),
                    Triple("日誌", Icons.Filled.Description, 2),
                    Triple("設定", Icons.Filled.Settings, 3),
                ).forEach { (label, icon, i) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i; logSettings = false; permPage = false },
                        icon = { Icon(icon, null) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        val page = Modifier.fillMaxSize().padding(pad)
        when (tab) {
            // goTab(4) = 設定 → 權限管理
            0 -> HomeTab(prefs, resumeTick, page, openA11y) { if (it == 4) { tab = 3; permPage = true } else tab = it }
            1 -> TasksTab(prefs, page)
            2 -> if (logSettings) LogSettings(prefs, page.padding(horizontal = 16.dp)) { logSettings = false }
                 else LogsTab(prefs, page) { logSettings = true }
            else -> when {
                permPage -> PermissionsPage(prefs, page.padding(horizontal = 16.dp)) { permPage = false }
                logSettings -> LogSettings(prefs, page.padding(horizontal = 16.dp)) { logSettings = false }
                else -> SettingsTab(prefs, page, openA11y, openPerms = { permPage = true }) { logSettings = true }
            }
        }
    }
}

@Composable
private fun Header() {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(32)
        Spacer(Modifier.width(10.dp))
        Text("瑪麗安助手", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(BuildConfig.VERSION_NAME, style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
        }
    }
}

@Composable
private fun Avatar(size: Int, modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.marian_cover), null,
        contentScale = ContentScale.Crop,
        modifier = modifier.size(size.dp).clip(CircleShape),
    )
}

/** 白底圓角卡。 */
@Composable
private fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val m = modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerLowest)
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    Column(m, content = content)
}

@Composable
private fun StatusChip(text: String, color: Color) {
    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = color)
        }
    }
}

@Composable
private fun IconBubble(icon: ImageVector, bg: Color, fg: Color, size: Int = 36) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = fg, modifier = Modifier.size((size / 2).dp))
    }
}

@Composable
private fun BigButton(text: String, icon: ImageVector, dark: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick, enabled = enabled,
        shape = RoundedCornerShape(28.dp),
        colors = if (dark) ButtonDefaults.buttonColors(containerColor = Color(0xFF2A2438), contentColor = Color.White)
                 else ButtonDefaults.buttonColors(),
        modifier = Modifier.fillMaxWidth().height(56.dp),
    ) {
        Icon(icon, null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

// ======================= 首頁 =======================

@Composable
private fun HomeTab(prefs: Prefs, resumeTick: Int, modifier: Modifier, openA11y: () -> Unit, goTab: (Int) -> Unit) {
    val ctx = LocalContext.current
    val connected by AutoService.connected.collectAsState()
    val a11yRunning by AutoService.running.collectAsState()
    val bgRunning by BgTaskService.running.collectAsState()
    val running = a11yRunning || bgRunning
    val prog by RunState.daily.collectAsState()
    val bgMode = remember(resumeTick) { prefs.bgMode }
    val shizuku = remember(resumeTick) { BgClient.step(ctx) }

    val p = prog
    val dailyRunning = running && p != null && p.endedAt == 0L
    val pushRunning = running && !dailyRunning
    val done = !running && p != null && p.endedAt != 0L

    Column(modifier) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when {
                dailyRunning -> DailyRunningView(p!!)
                pushRunning -> PushRunningView()
                done -> DoneView(p!!, onClose = { RunState.daily.value = null }) { goTab(2) }
                else -> IdleView(prefs, resumeTick, bgMode, connected, shizuku, goTab)
            }
        }
        Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp)) {
            when {
                running -> BigButton("停止", Icons.Filled.Stop, dark = true) { TaskControl.stop(ctx) }
                bgMode && shizuku != BgClient.Step.READY ->
                    BigButton("完成背景模式設定", Icons.Filled.Shield) { goTab(4) }
                !bgMode && !connected -> BigButton("開啟無障礙服務", Icons.Filled.Accessibility, onClick = openA11y)
                else -> {
                    val doneToday = remember(resumeTick, p?.endedAt) { prefs.dailyDoneToday() }
                    BigButton(if (doneToday.isEmpty()) "開始一鍵日常" else "繼續一鍵日常", Icons.Filled.PlayArrow) {
                        TaskControl.startDaily(ctx)
                    }
                }
            }
        }
    }
}

@Composable
private fun IdleView(
    prefs: Prefs, resumeTick: Int, bgMode: Boolean, connected: Boolean, shizuku: BgClient.Step, goTab: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val ready = if (bgMode) shizuku == BgClient.Step.READY else connected
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(heroColor()).heightIn(min = 150.dp)) {
        Avatar(150, Modifier.align(Alignment.BottomEnd).offset(x = 18.dp, y = 24.dp))
        Column(Modifier.padding(20.dp)) {
            if (ready) StatusChip("就緒", Green) else StatusChip("需要設定", cs.error)
            Text(if (ready) "準備就緒" else "還差一步", fontSize = 24.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
            Text(
                when {
                    !ready && bgMode -> when (shizuku) {
                        BgClient.Step.MISSING -> "背景模式需要 Shizuku，還沒安裝。"
                        BgClient.Step.NOT_RUNNING -> "Shizuku 沒有在執行（重開機後要再啟動一次）。"
                        else -> "還沒授權 Shizuku 給瑪麗安助手。"
                    }
                    !ready -> "無障礙服務還沒開啟。"
                    bgMode -> "遊戲會在看不見的背景螢幕裡跑，手機可以照常使用。"
                    else -> "遊戲會開在前景，由無障礙服務幫你操作。"
                },
                fontSize = 13.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant, modifier = Modifier.widthIn(max = 210.dp),
            )
        }
    }
    val enabledCount = remember(resumeTick) { DailyTask.entries.count { prefs.dailyEnabled(it) } }
    val doneCount = remember(resumeTick) { prefs.dailyDoneToday().size }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile(
            Modifier.weight(1f), Icons.Filled.Shield,
            if (ready) cs.tertiaryContainer else cs.errorContainer, if (ready) Green else cs.error,
            "執行方式", if (bgMode) "背景模式" else "無障礙模式",
            if (ready) "權限已就緒" else "需要設定", if (ready) Green else cs.error,
        ) { goTab(if (ready) 3 else 4) }
        Tile(
            Modifier.weight(1f), Icons.AutoMirrored.Filled.ListAlt, cs.primaryContainer, cs.primary,
            "目前任務", "一鍵日常",
            if (doneCount > 0) "$enabledCount 項・今天完成 $doneCount 項" else "$enabledCount 項・點按調整", cs.onSurfaceVariant,
        ) { goTab(1) }
    }
    val schedOn = remember(resumeTick) { prefs.scheduleOn }
    Panel(onClick = { goTab(3) }) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconBubble(Icons.Filled.Schedule, cs.secondaryContainer, cs.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("定時執行", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(if (schedOn) "每天 ${Schedule.nextText(prefs)} 自動跑一鍵日常" else "關閉",
                    fontSize = 12.sp, color = cs.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = cs.outline)
        }
    }
    Tip(
        if (bgMode) "啟動遊戲約要一兩分鐘。執行中首頁會顯示遊戲畫面和進度，隨時可以從這裡或通知欄停止。"
        else "按開始後會切到妮姬。自動推圖在「任務 → 自動推圖」。"
    )
}

@Composable
private fun Tile(
    modifier: Modifier, icon: ImageVector, bubbleBg: Color, bubbleFg: Color,
    label: String, title: String, sub: String, subColor: Color, onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Panel(modifier.heightIn(min = 110.dp), onClick = onClick) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(icon, bubbleBg, bubbleFg)
                Spacer(Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = cs.outline, modifier = Modifier.size(18.dp))
            }
            Text(label, fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(sub, fontSize = 12.sp, color = subColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Tip(text: String) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Icon(Icons.Filled.Info, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 12.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant)
    }
}

/** 每 15 秒更新一次的「現在時間」，算已執行幾分鐘用。 */
@Composable
private fun nowTicker(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    return now
}

private fun minutes(ms: Long) = (ms / 60_000).coerceAtLeast(0).let { if (it < 1) "不到 1 分鐘" else "$it 分鐘" }

@Composable
private fun DailyRunningView(p: DailyProgress) {
    val cs = MaterialTheme.colorScheme
    val status by AutoService.lastStatus.collectAsState()
    val cur = p.plan.getOrNull(p.current)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(heroColor())) {
        Avatar(110, Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = (-10).dp))
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 18.dp)) {
            StatusChip(if (p.background) "執行中・背景模式" else "執行中・無障礙模式", cs.primary)
            Text(if (p.single && cur != null) "正在測試：${cur.label}" else "正在跑一鍵日常",
                fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            Text(
                (if (cur == null) "正在進入遊戲大廳…" else "正在做「${cur.label}」（第 ${p.current + 1} 項，共 ${p.plan.size} 項）。") +
                    (if (p.background) "手機可以照常使用，請保持解鎖。" else ""),
                fontSize = 13.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant, modifier = Modifier.widthIn(max = 230.dp),
            )
            if (p.plan.size > 1) {
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    p.plan.forEachIndexed { i, _ ->
                        val c = when {
                            i < p.results.size -> cs.primary
                            i == p.current -> Color(0xFF9A86E8)
                            else -> Color(0xFFD5CBF2)
                        }
                        Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(c))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text(p.plan.first().label, fontSize = 11.sp, color = cs.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(p.plan.last().label, fontSize = 11.sp, color = cs.onSurfaceVariant)
                }
            }
        }
    }
    if (p.background) GamePreviewCard(status) else RecentActions(status)
    val now = nowTicker()
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        StatBox(Modifier.weight(1f), "已完成", "${p.results.size} 項")
        StatBox(Modifier.weight(1f), "已執行", minutes(now - p.startedAt))
    }
}

@Composable
private fun StatBox(modifier: Modifier, label: String, value: String) {
    Panel(modifier) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun recentLogs(n: Int): List<LogEntry> {
    val logs by AutoService.logs.collectAsState()
    return logs.takeLast(n).reversed()
}

@Composable
private fun RecentActions(status: String) {
    val cs = MaterialTheme.colorScheme
    val recent = recentLogs(5)
    Panel {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("最新動作", fontSize = 12.sp, color = cs.onSurfaceVariant)
            Text(status, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            recent.forEach { Text(it.text, fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}

/** 背景模式：顯示虛擬螢幕的即時畫面，點一下放大。 */
@Composable
private fun GamePreviewCard(status: String) {
    val cs = MaterialTheme.colorScheme
    var open by rememberSaveable { mutableStateOf(true) }
    var big by remember { mutableStateOf(false) }
    val shot by RunState.preview.collectAsState()
    if (open || big) {
        DisposableEffect(Unit) {
            RunState.watchers.value += 1
            onDispose { RunState.watchers.value -= 1 }
        }
    }
    if (big) PreviewDialog { big = false }
    Panel {
        Column(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = if (open) 14.dp else 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBubble(Icons.Filled.Smartphone, cs.primaryContainer, cs.primary, 32)
                Spacer(Modifier.width(10.dp))
                Text("遊戲畫面", fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                IconButton(onClick = { open = !open }) {
                    Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (open) "收起遊戲畫面" else "展開遊戲畫面",
                        tint = cs.onSurfaceVariant)
                }
            }
            if (open) {
                Row(Modifier.padding(end = 10.dp, top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val b = shot
                    Box(
                        Modifier.width(110.dp).aspectRatio(if (b != null) b.width / b.height.toFloat() else 9f / 20f)
                            .clip(RoundedCornerShape(12.dp)).background(Color(0xFF231C3A))
                            .clickable { big = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (b != null) Image(b.asImageBitmap(), "遊戲畫面，點一下放大", contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize())
                        else Text("等待畫面…", fontSize = 11.sp, color = Color(0xFFCFC6EE))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("最新動作", fontSize = 11.sp, color = cs.onSurfaceVariant)
                        Text(status, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        recentLogs(4).forEach {
                            Text(it.text, fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text("點預覽可以放大，看遊戲正在做什麼；放大後也能手動點。",
                            fontSize = 11.sp, lineHeight = 16.sp, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

/** 放大的遊戲畫面：點畫面會送點擊到虛擬螢幕。 */
@Composable
private fun PreviewDialog(onClose: () -> Unit) {
    val shot by RunState.preview.collectAsState()
    var hint by remember { mutableStateOf("點畫面＝在遊戲裡點一下") }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier.fillMaxSize().background(Color(0xF0100C18)).systemBarsPadding().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(hint, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { RunState.manualBack?.invoke(); hint = "已送出返回鍵" }) { Text("返回鍵", color = Color(0xFFCBBEFF)) }
                TextButton(onClick = onClose) { Text("關閉", color = Color.White) }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val b = shot
                if (b == null) Text("等待畫面…", color = Color.White)
                else Image(
                    b.asImageBitmap(), "遊戲畫面", contentScale = ContentScale.Fit,
                    modifier = Modifier.aspectRatio(b.width / b.height.toFloat()).clip(RoundedCornerShape(8.dp))
                        .pointerInput(b.width, b.height) {
                            detectTapGestures { o ->
                                val fw = 720f
                                val fh = 720f * b.height / b.width
                                val x = o.x / size.width * fw
                                val y = o.y / size.height * fh
                                val tap = RunState.manualTap
                                if (tap != null) { tap(x, y); hint = "已點 (${x.toInt()}, ${y.toInt()})" }
                                else hint = "目前不能點（背景螢幕還沒準備好）"
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun PushRunningView() {
    val cs = MaterialTheme.colorScheme
    val status by AutoService.lastStatus.collectAsState()
    val isBond by AutoService.bondRunning.collectAsState()
    val bg by BgTaskService.pushing.collectAsState()
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(heroColor())) {
        Avatar(110, Modifier.align(Alignment.TopEnd).offset(x = 14.dp, y = (-10).dp))
        Column(Modifier.padding(20.dp)) {
            StatusChip(if (bg) "執行中・背景模式" else "執行中・無障礙模式", cs.primary)
            Text(if (isBond) "正在自動連跳花絮" else "正在自動推圖", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            Text(
                when {
                    isBond -> "自動跳劇情、領 50 鑽並連播下一話，全部看完自動停止。"
                    bg -> "遊戲在背景螢幕裡推圖，手機可以照常使用，請保持解鎖。停止後遊戲會回到手機螢幕。"
                    else -> "遊戲開在前景。戰鬥失敗或離開遊戲時會自動停止。"
                },
                fontSize = 13.sp, lineHeight = 20.sp,
                color = cs.onSurfaceVariant, modifier = Modifier.widthIn(max = 230.dp),
            )
        }
    }
    if (bg) GamePreviewCard(status) else RecentActions(status)
}

@Composable
private fun DoneView(p: DailyProgress, onClose: () -> Unit, openLogs: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val ok = p.results.count { it.second.startsWith("✓") }
    val skip = p.results.count { it.second.startsWith("－") }
    val fail = p.results.count { it.second.startsWith("✗") }
    val mins = minutes(p.endedAt - p.startedAt)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(heroColor())) {
        Avatar(110, Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 20.dp))
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (p.stopped) StatusChip("已停止", cs.error) else StatusChip("已完成", Green)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) { Icon(Icons.Filled.Close, "關閉結果", tint = cs.onSurfaceVariant) }
            }
            Text(
                when { p.single && p.stopped -> "單項測試已停止"; p.single -> "單項測試完成"; p.stopped -> "一鍵日常已停止"; else -> "一鍵日常已完成" },
                fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
            )
            Text(
                buildString {
                    if (p.results.isNotEmpty()) {
                        append("$ok 項完成")
                        if (skip > 0) append("、$skip 項跳過")
                        if (fail > 0) append("、$fail 項失敗")
                        append("，")
                    }
                    append("用了 $mins。")
                    if (p.background) append(if (p.stopped) "遊戲已回到手機螢幕。" else "遊戲已關閉，背景螢幕已釋放。")
                },
                fontSize = 13.sp, lineHeight = 20.sp, color = cs.onSurfaceVariant, modifier = Modifier.widthIn(max = 230.dp),
            )
        }
    }
    Panel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("本輪結果", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            if (p.results.isEmpty()) {
                Text(p.summary.ifBlank { "沒有完成任何項目。" }, fontSize = 13.sp, color = cs.onSurfaceVariant)
            }
            p.results.forEach { (t, line) ->
                val (icon, tint) = when {
                    line.startsWith("✓") -> Icons.Filled.CheckCircle to Green
                    line.startsWith("✗") -> Icons.Filled.Cancel to cs.error
                    else -> Icons.Filled.RemoveCircleOutline to cs.outline
                }
                val detail = line.substringAfter("：", "").ifBlank { if (line.startsWith("✓")) "完成" else "" }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(t.label, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(detail, fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 180.dp))
                }
            }
            TextButton(onClick = openLogs, contentPadding = PaddingValues(0.dp)) { Text("查看完整日誌 ›") }
        }
    }
}

// ======================= 任務 =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TasksTab(prefs: Prefs, modifier: Modifier) {
    val connected by AutoService.connected.collectAsState()
    val running by AutoService.running.collectAsState()
    var sub by rememberSaveable { mutableIntStateOf(0) }
    Column(modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("一鍵日常", "自動推圖").forEachIndexed { i, l ->
                SegmentedButton(selected = sub == i, onClick = { sub = i }, shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
            }
        }
        if (sub == 0) DailyCard(prefs, connected, running, Modifier.weight(1f))
        else PushPanel(prefs, connected, running, Modifier.weight(1f))
    }
}

@Composable
private fun PushPanel(prefs: Prefs, connected: Boolean, running: Boolean, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val ctx = LocalContext.current
    val bgMode = remember { prefs.bgMode }
    var overlayOn by remember { mutableStateOf(prefs.showOverlay) }
    DisposableEffect(Unit) {
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> overlayOn = prefs.showOverlay }
        prefs.listen(l)
        onDispose { prefs.unlisten(l) }
    }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Tip(
            if (bgMode) "背景模式：會先把手機上開著的遊戲搬進背景螢幕接著推；搬不過去就重開遊戲，從大廳點作戰出擊。建議先在手機上進到要推的章節地圖再開始。橫屏的困難模式暫不支援背景。"
            else "無障礙模式：遊戲開在前景，HUD 圓鈕可以隨時停止。",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { if (running) TaskControl.stop(ctx) else TaskControl.startPush(ctx) },
                enabled = running || bgMode || connected,
                shape = RoundedCornerShape(28.dp),
                colors = if (running) ButtonDefaults.buttonColors(containerColor = Color(0xFF2A2438), contentColor = Color.White)
                         else ButtonDefaults.buttonColors(),
                modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(if (running) Icons.Filled.Stop else Icons.Filled.PlayArrow, null)
                Spacer(Modifier.width(8.dp))
                Text(if (running) "停止" else "開始推圖")
            }
            FilledTonalButton(
                onClick = { prefs.showOverlay = !overlayOn }, enabled = connected,
                shape = RoundedCornerShape(28.dp), modifier = Modifier.weight(1f).height(52.dp),
            ) {
                Icon(if (overlayOn) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, null)
                Spacer(Modifier.width(8.dp))
                Text(if (overlayOn) "HUD 開" else "HUD 關")
            }
        }
        if (!connected && !bgMode) Text("無障礙服務沒開，無法推圖。到「設定 → 無障礙權限」開啟。", fontSize = 12.sp, color = cs.error)
        Panel {
            SectionTitle("推圖功能")
            ToggleRow(Icons.Filled.FastForward, "跳過劇情與結算", "自動點 SKIP、點擊任意處繼續", prefs.skipStory) { prefs.skipStory = it }
            ToggleRow(Icons.Filled.Explore, "大地圖自動尋敵", "主線驚嘆號優先，擋路的紅圈怪先打", prefs.mapNav) { prefs.mapNav = it }
            ToggleRow(Icons.Filled.Bolt, "出擊準備自動點擊", "可用時點快速戰鬥，否則進入戰鬥", prefs.prepAuto) { prefs.prepAuto = it }
            ToggleRow(Icons.Filled.TravelExplore, "地圖巡弋探路", "找不到目標時縮小視角並上下左右滑動", prefs.patrol) { prefs.patrol = it }
            ToggleRow(Icons.Filled.Flag, "只打主線目標", "關閉後沒有主線時也會打普通紅圈怪", prefs.onlyMain) { prefs.onlyMain = it }
            ToggleRow(Icons.Filled.TouchApp, "先踩機關", "有還沒踩的圓形機關就先走過去踩（發光的是踩過的）", prefs.stepPlates) { prefs.stepPlates = it }
            ToggleRow(Icons.Filled.AutoAwesome, "AI 辨識（實驗）", "用 AI 模型認機關、光幕和怪；走不過去時先去踩機關", prefs.aiVision) { prefs.aiVision = it }
            ToggleRow(Icons.Filled.SkipNext, "困難模式自動切章", "打完 Boss 自動進入下一章（關閉則打完就停止）", prefs.hardNextChapter) { prefs.hardNextChapter = it }
        }
        val bondRunning by AutoService.bondRunning.collectAsState()
        Panel {
            SectionTitle("獨立功能")
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Filled.AutoStories, cs.primaryContainer, cs.primary, 36)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("妮姬花絮自動連跳", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text("開始播放花絮後啟動，自動點 SKIP、領 50 鑽並連播下一話，全部看完自動停止。",
                            fontSize = 12.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant)
                    }
                }
                FilledTonalButton(
                    onClick = {
                        AutoService.instance?.let {
                            if (bondRunning) it.stopBot() else { it.jumpToGame(); it.startBondStory() }
                        }
                    },
                    enabled = connected && !BgTaskService.running.value && (!running || bondRunning),
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) {
                    Icon(if (bondRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (bondRunning) "停止花絮連跳" else "開始花絮連跳")
                }
            }
        }
        Text(
            "在首頁按「開始推圖」會自動切到妮姬；也可以進入章節大地圖後點 HUD 圓鈕展開面板開始。戰鬥失敗時會自動停止並通知。",
            fontSize = 12.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 2.dp))
}

// ======================= 日誌 =======================

@Composable
private fun LogsTab(prefs: Prefs, modifier: Modifier, openSettings: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val logs by AutoService.logs.collectAsState()
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val shown = when (filter) {
        1 -> logs.filter { it.important }
        2 -> logs.filter { it.text.contains("✗") || it.text.contains("失敗") || it.text.contains("跳過") || it.text.contains("錯誤") }
        else -> logs
    }
    val state = rememberLazyListState()
    LaunchedEffect(shown.size) { if (shown.isNotEmpty()) state.scrollToItem(0) }
    val fmt = remember { java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US) }
    Column(modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("全部", "只看重要", "失敗與跳過").forEachIndexed { i, l ->
                FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(l) })
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = openSettings) { Icon(Icons.Filled.Tune, "日誌設定", tint = cs.onSurfaceVariant) }
        }
        Panel(Modifier.weight(1f).fillMaxWidth()) {
            if (shown.isEmpty()) {
                Text("還沒有紀錄。開始推圖或一鍵日常後，每一步都會顯示在這裡（最新的在最上面）。",
                    fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(16.dp))
            }
            LazyColumn(state = state, contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val rev = shown.asReversed()
                items(rev.size) { i ->
                    val e = rev[i]
                    Row {
                        if (prefs.logTime) Text(fmt.format(java.util.Date(e.time)), fontSize = 11.sp, color = cs.onSurfaceVariant,
                            modifier = Modifier.width(60.dp).padding(top = 1.dp))
                        Box(Modifier.padding(top = 6.dp, end = 8.dp).size(6.dp).clip(CircleShape)
                            .background(if (e.important) cs.primary else cs.outlineVariant))
                        Text(e.text, fontSize = 13.sp, lineHeight = 19.sp,
                            fontWeight = if (e.important) FontWeight.Medium else FontWeight.Normal,
                            color = if (e.important) cs.onSurface else cs.onSurfaceVariant)
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = { shareLogs(ctx) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Share, null); Spacer(Modifier.width(8.dp)); Text("分享日誌")
            }
            OutlinedButton(onClick = { AutoService.logs.value = emptyList() }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("清除")
            }
        }
    }
}

private fun shareLogs(ctx: android.content.Context) {
    val fmt = java.text.SimpleDateFormat("MM/dd HH:mm:ss", java.util.Locale.US)
    val text = AutoService.logs.value.joinToString("\n") { "${fmt.format(java.util.Date(it.time))}  ${it.text}" }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text.ifEmpty { "（沒有日誌）" })
    ctx.startActivity(Intent.createChooser(send, "分享日誌"))
}

// ======================= 設定 =======================

@Composable
private fun SettingsTab(prefs: Prefs, modifier: Modifier, openA11y: () -> Unit, openPerms: () -> Unit, openLogSettings: () -> Unit) {
    val running by AutoService.running.collectAsState()
    val connected by AutoService.connected.collectAsState()
    val cs = MaterialTheme.colorScheme
    var overlayOn by remember { mutableStateOf(prefs.showOverlay) }
    DisposableEffect(Unit) {
        val l = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> overlayOn = prefs.showOverlay }
        prefs.listen(l)
        onDispose { prefs.unlisten(l) }
    }
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        RunModeCard(prefs, running, openPerms)

        Panel {
            SectionTitle("自動化")
            ScheduleSection(prefs)
        }

        Panel {
            SectionTitle("懸浮窗 HUD（無障礙模式）")
            ToggleRow(Icons.Filled.Visibility, "顯示 HUD", "在遊戲上顯示瑪麗安圓鈕；長按圓鈕也能關閉", overlayOn) {
                prefs.showOverlay = it
            }
            ToggleRow(Icons.Filled.AutoAwesome, "開始時自動開 HUD", "按開始推圖或一鍵日常時，HUD 關著就自動打開", prefs.autoHud) {
                prefs.autoHud = it
            }
            SettingRow(Icons.Filled.Accessibility, "無障礙權限", if (connected) "已開啟" else "未開啟，自動推圖需要它", openA11y)
        }

        Panel {
            var range by remember { mutableStateOf(prefs.delayMin.toFloat()..prefs.delayMax.toFloat()) }
            SectionTitle("操作速度")
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("點擊後隨機延遲 ${range.start.toInt()} ～ ${range.endInclusive.toInt()} ms", fontSize = 14.sp)
                RangeSlider(
                    value = range, onValueChange = { range = it },
                    onValueChangeFinished = { prefs.delayMin = range.start.toInt(); prefs.delayMax = range.endInclusive.toInt() },
                    valueRange = 200f..3000f, steps = 27,
                )
            }
        }

        Panel {
            SectionTitle("紀錄與回報")
            SettingRow(Icons.Filled.Description, "日誌設定",
                "保留 ${prefs.logMax} 行" + if (prefs.logTime) "・顯示時間" else "", openLogSettings)
        }

        Panel {
            SectionTitle("關於")
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(36)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("瑪麗安助手 MarianHelper", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("版本 ${BuildConfig.VERSION_NAME}", fontSize = 12.sp, color = cs.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SettingRow(icon: ImageVector, title: String, desc: String, onClick: () -> Unit) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(desc) },
        trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** 設定 → 日誌設定。 */
@Composable
private fun LogSettings(prefs: Prefs, modifier: Modifier, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var max by remember { mutableIntStateOf(prefs.logMax) }
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
            Spacer(Modifier.width(4.dp))
            Text("返回")
        }
        Panel {
            SectionTitle("日誌設定")
            ToggleRow(Icons.Filled.Schedule, "顯示時間", "每一行前面顯示時:分:秒", prefs.logTime) { prefs.logTime = it }
            ToggleRow(Icons.Filled.FilterList, "只記錄重要事件", "只記開始、完成、失敗，不記每一步", prefs.logBrief) { prefs.logBrief = it }
            ToggleRow(Icons.Filled.PhotoCamera, "失敗時存截圖", "存到相簿的 MarianHelper 資料夾", prefs.saveShots) { prefs.saveShots = it }
            Column(Modifier.padding(16.dp)) {
                Text("最多保留 $max 行", style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(100, 300, 1000).forEach { n ->
                        FilterChip(selected = max == n, onClick = { max = n; prefs.logMax = n }, label = { Text("$n") })
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(onClick = { shareLogs(ctx) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Share, null); Spacer(Modifier.width(8.dp)); Text("分享日誌")
            }
            OutlinedButton(onClick = { AutoService.logs.value = emptyList() }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("清除日誌")
            }
        }
    }
}

@Composable
private fun ToggleRow(icon: ImageVector, title: String, desc: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    // 以 initial 為 key：長按懸浮窗隱藏後，回到 App 開關會跟著更新
    var checked by remember(initial) { mutableStateOf(initial) }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(icon, null) },
        headlineContent = { Text(title) },
        supportingContent = { Text(desc) },
        trailingContent = { Switch(checked = checked, onCheckedChange = { checked = it; onChange(it) }) },
    )
}

/** 設定頁：定時自動執行一鍵日常。 */
@Composable
private fun ScheduleSection(prefs: Prefs) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(prefs.scheduleOn) }
    var time by remember { mutableStateOf(Schedule.nextText(prefs)) }
    val cs = MaterialTheme.colorScheme
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        leadingContent = { Icon(Icons.Filled.Schedule, null) },
        headlineContent = { Text("定時自動執行一鍵日常") },
        supportingContent = { Text(if (on) "每天 $time 自動開始（今天做過的會跳過）" else "關閉") },
        trailingContent = {
            Switch(checked = on, onCheckedChange = {
                on = it; prefs.scheduleOn = it; Schedule.apply(ctx)
                if (it && Build.VERSION.SDK_INT >= 31) {
                    val am = ctx.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager
                    if (!am.canScheduleExactAlarms()) {
                        ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            android.net.Uri.parse("package:" + ctx.packageName)))
                    }
                }
            })
        },
    )
    if (on) {
        FilledTonalButton(
            onClick = {
                android.app.TimePickerDialog(ctx, { _, h, m ->
                    prefs.scheduleHour = h; prefs.scheduleMinute = m
                    time = Schedule.nextText(prefs); Schedule.apply(ctx)
                }, prefs.scheduleHour, prefs.scheduleMinute, true).show()
            },
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
        ) {
            Icon(Icons.Filled.Schedule, null)
            Spacer(Modifier.width(8.dp))
            Text("時間：$time")
        }
        Text(
            if (prefs.bgMode) "背景模式：到時間會在背景螢幕開始，手機需要解鎖、Shizuku 保持執行。"
            else "到時間會點亮螢幕並打開妮姬。有密碼／指紋鎖的話無法自動解鎖，建議讓手機在那個時間保持亮著。",
            fontSize = 12.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        )
    }
}
