package com.nikkeauto.bg

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.nikkeauto.BuildConfig
import com.nikkeauto.IBgService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/** 背景模式（實驗）在 App 這一側：檢查 Shizuku 狀態、連上 shell 行程裡的 BgService。 */
object BgClient {
    const val SHIZUKU_PKG = "moe.shizuku.privileged.api"
    const val SHIZUKU_DOWNLOAD = "https://shizuku.rikka.app/download/"
    private const val REQUEST_CODE = 7001

    enum class Step { MISSING, NOT_RUNNING, NOT_GRANTED, READY }

    fun shizukuInstalled(ctx: Context): Boolean = try {
        ctx.packageManager.getPackageInfo(SHIZUKU_PKG, 0); true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    fun running(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun granted(): Boolean = try {
        running() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun step(ctx: Context): Step = when {
        // 也可能裝的是 Sui 等相容服務：服務在跑就不管有沒有裝 Shizuku App
        running() && granted() -> Step.READY
        running() -> Step.NOT_GRANTED
        shizukuInstalled(ctx) -> Step.NOT_RUNNING
        else -> Step.MISSING
    }

    /** 服務行程的身分：0＝Root、2000＝ADB（無線偵錯），-1＝不明。 */
    fun serverUid(): Int = try {
        Shizuku.getUid()
    } catch (_: Throwable) {
        -1
    }

    fun requestPermission() {
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (_: Throwable) {
        }
    }

    fun openShizuku(ctx: Context): Boolean {
        val i = ctx.packageManager.getLaunchIntentForPackage(SHIZUKU_PKG) ?: return false
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    // ---------------- 連線 ----------------

    private var service: IBgService? = null
    private var conn: ServiceConnection? = null

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(BuildConfig.APPLICATION_ID, BgService::class.java.name))
            .daemon(false)
            .processNameSuffix("bg")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    /** 連上服務；15 秒內沒連上回傳 null。 */
    suspend fun connect(): IBgService? {
        service?.let { if (it.asBinder().pingBinder()) return it }
        val ready = CompletableDeferred<IBgService?>()
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val s = binder?.takeIf { it.pingBinder() }?.let { IBgService.Stub.asInterface(it) }
                service = s
                ready.complete(s)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                service = null
            }
        }
        conn = c
        try {
            Shizuku.bindUserService(args, c)
        } catch (t: Throwable) {
            return null
        }
        return withTimeoutOrNull(15_000) { ready.await() }
    }

    fun disconnect() {
        val c = conn ?: return
        try {
            service?.release()
        } catch (_: Throwable) {
        }
        try {
            Shizuku.unbindUserService(args, c, true)
        } catch (_: Throwable) {
        }
        service = null
        conn = null
    }

    /** 手機上裝的妮姬（套件名稱或 App 名稱含 NIKKE／妮姬）。 */
    fun nikkePackages(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0).mapNotNull { ri ->
            val pkg = ri.activityInfo.packageName
            val label = ri.loadLabel(pm).toString()
            if (pkg.contains("nikke", true) || label.contains("NIKKE", true) || label.contains("妮姬")) pkg to label
            else null
        }.distinctBy { it.first }
    }
}
