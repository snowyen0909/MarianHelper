// 背景模式（實驗）：在 Shizuku 提供的 shell 權限行程裡執行的服務介面。
package com.nikkeauto;

interface IBgService {
    /** Shizuku 規定的銷毀方法編號。 */
    void destroy() = 16777114;

    /** 準備 shell 身分的 Context，回傳診斷文字。 */
    String init() = 1;

    /** 建立看不見的虛擬螢幕，回傳 displayId；失敗回傳 -1，原因用 lastError() 取。 */
    int createDisplay(int width, int height, int dpi) = 2;

    /** 在虛擬螢幕上啟動遊戲，回傳 shell 指令的輸出。 */
    String startGame(String pkg, int displayId, boolean forceStop) = 3;

    /** 取最新一張畫面，縮到 maxWidth 寬的 JPEG；還沒有畫面回傳空陣列。 */
    byte[] frame(int maxWidth, int quality) = 4;

    /** 目前收到的畫面張數與最新一張的平均亮度（0～255），格式「張數,亮度」。 */
    String frameStats() = 5;

    boolean tap(int displayId, float x, float y) = 6;
    boolean swipe(int displayId, float x1, float y1, float x2, float y2, int durationMs) = 7;
    boolean back(int displayId) = 8;

    /** 釋放虛擬螢幕；沒有設定銷毀內容，遊戲會回到手機螢幕。 */
    String release() = 9;

    String lastError() = 10;

    /** 關閉遊戲（一鍵日常跑完時用）。 */
    void stopGame(String pkg) = 11;

    /** 遊戲的 PLAY_AUDIO 權限狀態：allow / ignore / deny / default。 */
    String audioMode(String pkg) = 12;

    /** 設定遊戲的 PLAY_AUDIO（ignore = 靜音），回傳設定後的實際狀態。 */
    String setAudioMode(String pkg, String mode) = 13;
}
