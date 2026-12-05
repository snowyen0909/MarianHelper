package com.nikkeauto

import android.content.Context
import com.nikkeauto.bg.BgTaskService

/**
 * 一鍵日常從這裡開始：依設定選無障礙模式（遊戲在前景）或背景模式（虛擬螢幕）。
 * 自動推圖目前只有無障礙模式。
 */
object TaskControl {
    fun bgMode(ctx: Context) = Prefs(ctx).bgMode

    /** 現在能不能按「一鍵日常」。 */
    fun canStartDaily(ctx: Context, a11yConnected: Boolean) = bgMode(ctx) || a11yConnected

    /** only = null 跑整套；指定一項就是單項測試。 */
    fun startDaily(ctx: Context, only: DailyTask? = null) {
        if (AutoService.running.value || BgTaskService.running.value) return
        RunState.daily.value = DailyProgress(background = bgMode(ctx), single = only != null)
        if (bgMode(ctx)) {
            BgTaskService.start(ctx, only)
        } else {
            val s = AutoService.instance ?: return
            if (only == null) s.startDaily() else { s.jumpToGame(); s.runDaily(only) }
        }
    }

    /** 停止目前在跑的東西（背景一鍵日常或無障礙的推圖／日常）。 */
    fun stop(ctx: Context) {
        if (BgTaskService.running.value) BgTaskService.stop(ctx)
        else AutoService.instance?.stopBot()
    }

    /** 定時任務叫醒時。 */
    fun scheduledStart(ctx: Context) {
        if (bgMode(ctx)) {
            AutoService.logs.value = AutoService.logs.value +
                LogEntry(System.currentTimeMillis(), "定時任務：開始一鍵日常（背景模式）", true)
            BgTaskService.start(ctx)
        } else {
            AutoService.instance?.scheduledStart()
        }
    }
}
