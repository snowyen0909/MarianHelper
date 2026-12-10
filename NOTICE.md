# 授權說明

## 程式碼

瑪麗安助手 MarianHelper 的程式碼以 **GNU General Public License v3.0（GPL-3.0）** 授權，全文見 [LICENSE](LICENSE)。

Copyright (C) 2026 snowyen0909

你可以自由使用、修改、散布本程式；但散布修改後的版本時，必須同樣以 GPL-3.0 公開原始碼，並保留原作者的版權聲明。本程式不提供任何保證。

## 參考的開源專案

- 背景模式（實驗，`app/src/main/java/com/nikkeauto/bg/`）建立虛擬螢幕、以 shell 身分建立 Context、注入觸控的做法，改寫自 [三月七小助手 March7thAssistant](https://github.com/moesnow/March7thAssistant)（GPL-3.0）安卓版的 device-service；該專案又參考了 [scrcpy](https://github.com/Genymobile/scrcpy)（Apache-2.0）。
- 背景執行時靜音遊戲（`bg/GameMute.kt`，以 PLAY_AUDIO 權限靜音並在結束後還原）的做法參考自同一專案的 GameAudio。
- 跑圖 AI 模型 `app/src/main/assets/models/campaign/scene.onnx` 與 `scene.json`（v10-specialists，SHA-256 `ca536e34…26d4`）原樣取自 [NIKKEAutoScript](https://github.com/megumiss/NIKKEAutoScript)（作者 megumiss，GPL-3.0）的資源倉庫 [NIKKEAutoScriptResource](https://github.com/megumiss/NIKKEAutoScriptResource)。資源倉庫本身沒有附授權檔，此處依其主專案推定為 GPL-3.0；模型以 YOLO11（Ultralytics，AGPL-3.0）訓練。如原作者有不同意見，會立即移除。
- 執行模型使用 [ONNX Runtime](https://github.com/microsoft/onnxruntime)（MIT）。
- 背景模式使用 [Shizuku](https://github.com/RikkaApps/Shizuku-API)（Apache-2.0）的 API 取得權限。

## 不在 GPL-3.0 範圍內的內容

以下檔案**不**適用 GPL-3.0：

- `app/src/main/assets/templates/` 內的圖片比對樣本：從《勝利女神：妮姬》（NIKKE）遊戲畫面擷取，版權屬於 SHIFT UP Corporation 及其授權方，僅供本工具辨識畫面使用。
- App 圖示與封面圖（`app/src/main/res/mipmap-*`、`app/src/main/res/drawable-nodpi/`）：由作者使用 AI 繪製；圖中角色「瑪麗安」為《勝利女神：妮姬》的角色，角色相關權利屬於 SHIFT UP Corporation。

《勝利女神：妮姬》、NIKKE 及相關名稱、角色、圖像皆為其權利人所有。本專案為個人製作的非官方工具，與 SHIFT UP、Level Infinite 或任何官方單位無關。

## 使用風險

自動化工具可能違反遊戲服務條款，使用本工具造成的帳號處分或其他損失，由使用者自行承擔。
