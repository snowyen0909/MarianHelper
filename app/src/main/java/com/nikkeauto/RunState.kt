package com.nikkeauto

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow

/** 一鍵日常一輪的進度，給首頁「執行中／已完成」畫面用（兩種模式共用）。 */
data class DailyProgress(
    val plan: List<DailyTask> = emptyList(),
    val current: Int = -1,                  // plan 裡正在做的索引；-1 = 進入大廳中
    val results: List<Pair<DailyTask, String>> = emptyList(), // 每項結果：✓/－/✗ 開頭
    val startedAt: Long = System.currentTimeMillis(),
    val endedAt: Long = 0L,
    val background: Boolean = false,
    val single: Boolean = false,
    val summary: String = "",
    val stopped: Boolean = false,
)

object RunState {
    /** 正在跑或剛跑完的一鍵日常；null = 沒有（或結果已關閉）。 */
    val daily = MutableStateFlow<DailyProgress?>(null)

    /** 背景模式虛擬螢幕的最新畫面（縮小版）。 */
    val preview = MutableStateFlow<Bitmap?>(null)

    /** 背景模式執行中，從預覽手動點擊用；座標是 720 寬的畫面座標。 */
    /** 有幾個畫面正在看預覽；0 時不額外抓預覽圖，省電。 */
    val watchers = MutableStateFlow(0)

    @Volatile var manualTap: ((Float, Float) -> Unit)? = null
    @Volatile var manualBack: (() -> Unit)? = null

    fun update(f: (DailyProgress) -> DailyProgress) {
        daily.value?.let { daily.value = f(it) }
    }

    fun finish(summary: String, stopped: Boolean) {
        update { it.copy(endedAt = System.currentTimeMillis(), summary = summary, stopped = stopped) }
    }
}
