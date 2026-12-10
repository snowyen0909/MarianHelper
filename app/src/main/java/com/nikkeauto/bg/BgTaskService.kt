package com.nikkeauto.bg

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.nikkeauto.Actions
import com.nikkeauto.AutoService
import com.nikkeauto.DailyProgress
import com.nikkeauto.DailyRunner
import com.nikkeauto.Bot
import com.nikkeauto.SceneModel
import com.nikkeauto.Templates
import com.nikkeauto.RunState
import com.nikkeauto.DailyTask
import com.nikkeauto.Frame
import com.nikkeauto.IBgService
import com.nikkeauto.LogEntry
import com.nikkeauto.MainActivity
import com.nikkeauto.Prefs
import com.nikkeauto.ScreenReader
import com.nikkeauto.TextLine
import com.nikkeauto.Vision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * 背景模式的一鍵日常：遊戲開在看不見的虛擬螢幕上，用 Shizuku 的服務截圖與點擊。
 * 一鍵日常的流程（DailyRunner）完全沿用，只把「看畫面、點畫面」換成虛擬螢幕。
 * 以前景服務執行，通知欄顯示進度與「停止」。
 */
class BgTaskService : Service() {

    companion object {
        private const val CHANNEL = "bg_run"
        private const val NOTIF_ID = 31
        private const val ACTION_STOP = "com.nikkeauto.bg.STOP"
        private const val EXTRA_ONLY = "only"
        private const val EXTRA_PUSH = "push"

        /** 目前背景在跑的是自動推圖（不是一鍵日常）。 */
        val pushing = MutableStateFlow(false)

        /** 背景一鍵日常是否正在執行（App 介面用）。 */
        val running = MutableStateFlow(false)

        /** 虛擬螢幕大小：固定，所有手機看到的遊戲畫面都一樣。 */
        const val WIDTH = 1080
        const val HEIGHT = 2400
        const val DPI = 440

        fun start(ctx: Context, only: DailyTask? = null, push: Boolean = false) {
            if (running.value) return
            val i = Intent(ctx, BgTaskService::class.java)
            if (only != null) i.putExtra(EXTRA_ONLY, only.name)
            if (push) i.putExtra(EXTRA_PUSH, true)
            ctx.startForegroundService(i)
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, BgTaskService::class.java).setAction(ACTION_STOP))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            job?.cancel(CancellationException("使用者停止"))
            if (job == null) stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY
        createChannel()
        val n = notification("準備背景執行…")
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF_ID, n)
        running.value = true
        AutoService.running.value = true
        wake = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MarianHelper:bg").apply { acquire(60 * 60_000L) }
        if (!Templates.has("plate_a")) Templates.load(assets)
        SceneModel.init(assets)
        val only = intent?.getStringExtra(EXTRA_ONLY)?.let { name -> DailyTask.values().firstOrNull { it.name == name } }
        val push = intent?.getBooleanExtra(EXTRA_PUSH, false) == true
        pushing.value = push
        job = scope.launch { if (push) runPush() else runDaily(only) }
        return START_NOT_STICKY
    }

    private suspend fun runDaily(only: DailyTask?) {
        val prefs = Prefs(this)
        val act = BgActions(this, prefs, ::updateNotification)
        var summary = ""
        var finished = false
        try {
            act.log(if (only != null) "背景模式：單項測試 ${only.label}" else "背景模式：開始一鍵日常", true)
            RunState.daily.value = DailyProgress(background = true, single = only != null)
            val err = act.prepare()
            if (err != null) {
                summary = err
                RunState.finish(err, stopped = true)
                act.notify("背景模式無法開始", err)
                return
            }
            summary = try {
                DailyRunner(prefs, act).run(only)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "發生錯誤：${e.message}"
            }
            finished = true
            act.notify(if (only != null) "單項測試完成：${only.label}" else "一鍵日常完成（背景）", summary)
        } catch (e: CancellationException) {
            act.log("背景一鍵日常已停止", true)
            RunState.update { if (it.endedAt == 0L) it.copy(endedAt = System.currentTimeMillis(), summary = "已停止", stopped = true) else it }
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) {
                // 跑完就關掉遊戲；中途停止則保留遊戲，釋放後它會回到手機螢幕
                act.finish(closeGame = finished)
            }
            AutoService.lastStatus.value = if (finished) "一鍵日常完成" else "已停止"
            running.value = false
            AutoService.running.value = false
            wake?.let { if (it.isHeld) it.release() }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    /**
     * 背景自動推圖：先試著把手機上開著的遊戲直接搬進背景螢幕（保留目前進度）；
     * 搬不過去就重開遊戲、登入、從大廳點「作戰出擊」，再交給推圖流程。
     */
    private suspend fun runPush() {
        val prefs = Prefs(this)
        val act = BgActions(this, prefs, ::updateNotification)
        var stopReason = "已停止"
        try {
            act.log("背景模式：開始自動推圖", true)
            RunState.daily.value = null
            val err = act.prepare()
            if (err != null) {
                act.notify("背景模式無法開始", err)
                stopReason = err
                return
            }
            if (act.attachGame()) {
                act.log("已把遊戲搬進背景螢幕，接著目前的進度推圖", true)
            } else {
                act.log("遊戲沒有搬進背景螢幕 → 重新啟動遊戲並進入大廳", true)
                if (!DailyRunner(prefs, act).enterLobby()) {
                    act.notify("背景推圖無法開始", "進不了遊戲大廳")
                    stopReason = "進不了遊戲大廳"
                    return
                }
                val f = act.look()
                val btn = f?.find("作戰出擊", "作战出击", yMin = 0.6f)
                if (btn != null) {
                    act.status("從大廳進入作戰出擊")
                    act.tap(btn.box.exactCenterX(), btn.box.exactCenterY())
                    delay(3000)
                } else act.log("大廳找不到「作戰出擊」，直接開始推圖流程", true)
            }
            var stop = false
            act.onStopRequest = { reason -> stop = true; stopReason = reason }
            val bot = Bot(prefs, act)
            while (!stop) {
                try {
                    val f = act.look()
                    if (f == null) { delay(700); continue }
                    bot.step(f.bmp, f.lines)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    act.status("錯誤：${e.message}")
                }
                delay(600)
            }
            act.log("背景推圖結束：$stopReason", true)
        } catch (e: CancellationException) {
            act.log("背景推圖已停止", true)
        } finally {
            withContext(kotlinx.coroutines.NonCancellable) {
                // 推圖不關遊戲：釋放背景螢幕後遊戲回到手機螢幕
                act.finish(closeGame = false)
            }
            AutoService.lastStatus.value = stopReason
            running.value = false
            pushing.value = false
            AutoService.running.value = false
            wake?.let { if (it.isHeld) it.release() }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        running.value = false
        super.onDestroy()
    }

    // ---------------- 通知 ----------------

    private fun createChannel() {
        val ch = NotificationChannel(CHANNEL, "背景執行進度", NotificationManager.IMPORTANCE_LOW)
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(ch)
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val stop = PendingIntent.getService(this, 1, Intent(this, BgTaskService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("瑪麗安助手・背景執行中")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "停止", stop)
            .build()
    }

    private fun updateNotification(text: String) {
        (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, notification(text))
    }
}

/**
 * 一鍵日常用的「眼睛和手」：截圖、點擊都送到虛擬螢幕。
 * 座標和無障礙模式一樣是縮成 720 寬的畫面座標，送出前乘回 1080 寬。
 */
class BgActions(
    private val ctx: Context,
    private val prefs: Prefs,
    private val onStatus: (String) -> Unit,
) : Actions {
    private var svc: IBgService? = null
    private var displayId = -1
    private var scale = 1.5f
    private var gameStarted = false
    private val pkg: String? = BgClient.nikkePackages(ctx).firstOrNull()?.first
    private val reader = ScreenReader()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var previewJob: Job? = null
    private companion object { const val PREVIEW_W = 360 }

    /** 連上服務、建立虛擬螢幕。成功回傳 null，失敗回傳原因。 */
    suspend fun prepare(): String? {
        if (pkg == null) return "手機上找不到妮姬。"
        // 冷啟動時 Shizuku 的連線要一點時間才會送到
        for (i in 0 until 20) { if (BgClient.running()) break; delay(250) }
        if (!BgClient.running()) return "Shizuku 沒有在執行。請打開 Shizuku 按「啟動」，再重新開始。"
        if (!BgClient.granted()) return "瑪麗安助手還沒取得 Shizuku 授權。請到「設定 → 執行方式」完成授權。"
        status("連線到背景服務…")
        val s = BgClient.connect() ?: return "連不上背景服務（15 秒逾時）。請確認 Shizuku 正在執行。"
        svc = s
        val id = withContext(Dispatchers.IO) { s.createDisplay(BgTaskService.WIDTH, BgTaskService.HEIGHT, BgTaskService.DPI) }
        if (id < 0) return "建立虛擬螢幕失敗：" + withContext(Dispatchers.IO) { s.lastError() }
        displayId = id
        log("虛擬螢幕 $id 建立完成（${BgTaskService.WIDTH}×${BgTaskService.HEIGHT}）")
        withContext(Dispatchers.IO) { GameMute.begin(prefs, s, pkg) }?.let { log(it, true) }
        RunState.manualTap = { x, y -> io.launch { tap(x, y, precise = true) } }
        RunState.manualBack = { io.launch { back() } }
        // 有人在看預覽時，每秒抓一張小圖
        previewJob = io.launch {
            while (true) {
                if (RunState.watchers.value > 0) {
                    val b = try { s.frame(PREVIEW_W, 70) } catch (_: Throwable) { null }
                    if (b != null && b.isNotEmpty()) BitmapFactory.decodeByteArray(b, 0, b.size)?.let { RunState.preview.value = it }
                }
                delay(1000)
            }
        }
        return null
    }

    suspend fun finish(closeGame: Boolean) {
        RunState.manualTap = null
        RunState.manualBack = null
        previewJob?.cancel()
        io.cancel()
        RunState.preview.value = null
        val s = svc ?: return
        withContext(Dispatchers.IO) {
            try { if (closeGame && pkg != null) s.stopGame(pkg) } catch (_: Throwable) {}
            GameMute.end(prefs, s)?.let { log(it, true) }
            try { s.release() } catch (_: Throwable) {}
        }
        reader.close()
        BgClient.disconnect()
        svc = null
    }

    // ---------------- Actions ----------------

    override suspend fun look(): Frame? {
        val s = svc ?: return null
        val shot = grab(s) ?: return null
        val small = Vision.normalize(shot)
        scale = shot.width / small.width.toFloat()
        RunState.preview.value = Bitmap.createScaledBitmap(small, PREVIEW_W, small.height * PREVIEW_W / small.width, true)
        // 左上角的小字用原解析度另外讀一次（和無障礙模式相同）
        val crop = Bitmap.createBitmap(shot, 0, 0, shot.width / 2, (shot.height * 0.4f).toInt())
        val extra = reader.read(crop).map { l ->
            val b = l.box
            TextLine(l.text, android.graphics.Rect(
                (b.left / scale).toInt(), (b.top / scale).toInt(), (b.right / scale).toInt(), (b.bottom / scale).toInt(),
            ), l.isWord)
        }
        crop.recycle()
        shot.recycle()
        Vision.hudRect = null   // 背景模式沒有懸浮窗擋在畫面上
        return Frame(small, reader.read(small) + extra)
    }

    /** 取原解析度畫面；太大傳不過來時降低畫質或解析度再試。 */
    private suspend fun grab(s: IBgService): Bitmap? = withContext(Dispatchers.IO) {
        for ((w, q) in listOf(0 to 90, 0 to 75, 720 to 90)) {
            val bytes = try { s.frame(w, q) } catch (_: Throwable) { null } ?: continue
            if (bytes.isEmpty()) return@withContext null
            return@withContext BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }
        null
    }

    private fun jitter() = Random.nextFloat() * 8f - 4f

    override suspend fun tap(x: Float, y: Float, precise: Boolean) {
        val s = svc ?: return
        val jx = if (precise) 0f else jitter()
        val jy = if (precise) 0f else jitter()
        withContext(Dispatchers.IO) { try { s.tap(displayId, (x + jx) * scale, (y + jy) * scale) } catch (_: Throwable) {} }
    }

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long) {
        val s = svc ?: return
        withContext(Dispatchers.IO) {
            try { s.swipe(displayId, x1 * scale, y1 * scale, x2 * scale, y2 * scale, ms.toInt()) } catch (_: Throwable) {}
        }
    }

    /** 一鍵日常不用雙指縮放；背景模式目前只支援單指。 */
    override suspend fun pinchOut(cx: Float, cy: Float) {}

    override suspend fun back() {
        val s = svc ?: return
        withContext(Dispatchers.IO) { try { s.back(displayId) } catch (_: Throwable) {} }
    }

    override suspend fun humanDelay() {
        val lo = prefs.delayMin
        val hi = maxOf(prefs.delayMax, lo + 1)
        delay(Random.nextLong(lo.toLong(), hi.toLong()))
    }

    override fun status(text: String) {
        AutoService.lastStatus.value = text
        onStatus(text)
        log(text)
    }

    /** 推圖流程要求停止時呼叫（背景推圖用）。 */
    var onStopRequest: ((String) -> Unit)? = null

    override fun stopWithAlert(title: String, body: String) {
        notify(title, body)
        log("$title：$body", true)
        onStopRequest?.invoke(title)
    }

    override fun logImportant(text: String) = log(text, true)

    /**
     * 不關遊戲，直接叫它開到背景螢幕上。成功（背景螢幕讀得到遊戲文字）回傳 true；
     * 之後的 launchGame 也不會再關遊戲。
     */
    suspend fun attachGame(): Boolean {
        val s = svc ?: return false
        val p = pkg ?: return false
        log("把開著的遊戲搬進背景螢幕…")
        try { withContext(Dispatchers.IO) { s.startGame(p, displayId, false) } } catch (_: Throwable) { return false }
        for (i in 0 until 8) {
            delay(1000)
            val f = look() ?: continue
            if (f.lines.size >= 3) { gameStarted = true; return true }
        }
        return false
    }

    /** 在虛擬螢幕上開遊戲。第一次先把手機上開著的妮姬關掉，才能開到虛擬螢幕上。 */
    override fun launchGame() {
        val s = svc ?: return
        val p = pkg ?: return
        val first = !gameStarted
        gameStarted = true
        log("在虛擬螢幕啟動遊戲" + if (first) "（先關閉原本開著的遊戲）" else "")
        // 關遊戲、開遊戲要一兩秒，不能卡住主執行緒；之後的登入流程會自己等畫面出現
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val out = s.startGame(p, displayId, first)
                if (out.contains("Error", true) || out.contains("Exception")) {
                    withContext(Dispatchers.Main) { log(out.trim(), true) }
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) { log("啟動遊戲失敗：$t", true) }
            }
        }
    }

    override fun saveDebug(bmp: Bitmap, name: String) {
        if (!prefs.saveShots) return
        log("已存失敗截圖：$name")
        try {
            val time = java.text.SimpleDateFormat("MMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "${name}_$time.png")
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MarianHelper")
            }
            val uri = ctx.contentResolver.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return
            ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: Exception) {
        }
    }

    override fun notify(title: String, body: String) {
        log("【$title】\n$body", true)
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("alerts", "腳本提醒", NotificationManager.IMPORTANCE_HIGH))
        val n = NotificationCompat.Builder(ctx, "alerts")
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull() ?: "")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        nm.notify(2, n)
    }

    /** 寫進 App 首頁的日誌（和無障礙模式共用）。 */
    fun log(text: String, important: Boolean = false) {
        if (prefs.logBrief && !important) return
        val cur = AutoService.logs.value
        if (cur.isNotEmpty() && cur.last().text == text) return
        val max = prefs.logMax.coerceAtLeast(50)
        AutoService.logs.value = (cur + LogEntry(System.currentTimeMillis(), text, important)).takeLast(max)
    }
}
