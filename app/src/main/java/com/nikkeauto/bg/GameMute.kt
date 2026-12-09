package com.nikkeauto.bg

import com.nikkeauto.IBgService
import com.nikkeauto.Prefs

/**
 * 背景執行時靜音遊戲：把遊戲的 PLAY_AUDIO 權限設成 ignore，跑完改回原本的狀態。
 * 只影響遊戲，不動手機音量。做法參考 March7thAssistant 的 GameAudio。
 */
object GameMute {

    /** 先還原上一次沒還原的（例如程式被系統關掉），再視設定靜音。回傳要寫進日誌的文字。 */
    fun begin(prefs: Prefs, s: IBgService, pkg: String): String? {
        val pending = restorePending(prefs, s)
        if (!prefs.muteGame) return pending
        return try {
            val now = s.audioMode(pkg)
            when (now) {
                "error" -> "靜音失敗：讀不到遊戲的聲音權限"
                "ignore", "deny" -> "遊戲原本就是靜音"
                else -> {
                    // 先記下來再改，避免改完程式就被關掉而忘記還原
                    prefs.muteRestore = "$pkg|${if (now == "default") "default" else "allow"}"
                    val after = s.setAudioMode(pkg, "ignore")
                    if (after == "ignore") "已靜音遊戲（跑完會恢復）"
                    else { restorePending(prefs, s); "靜音沒有生效（目前：$after）" }
                }
            }
        } catch (e: Throwable) {
            "靜音失敗：${e.message}"
        }
    }

    /** 跑完或停止時還原。 */
    fun end(prefs: Prefs, s: IBgService?): String? = if (s == null) null else restorePending(prefs, s)

    private fun restorePending(prefs: Prefs, s: IBgService): String? {
        val rec = prefs.muteRestore
        if (rec.isEmpty()) return null
        val pkg = rec.substringBefore('|')
        val mode = rec.substringAfter('|', "allow")
        return try {
            val after = s.setAudioMode(pkg, mode)
            if (after != "error") { prefs.muteRestore = ""; "已恢復遊戲聲音" } else "恢復遊戲聲音失敗，下次執行會再試"
        } catch (e: Throwable) {
            "恢復遊戲聲音失敗：${e.message}"
        }
    }
}
