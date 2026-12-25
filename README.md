# 小紅書 TV（Xiaohongshu TV）

專為 **Android TV／Google TV** 打造的輕量、非官方小紅書／rednote 網頁版電視瀏覽器（目前版本：**v1.5.0**，套件名稱：`com.jy.xiaohongshutv`）。

參考 **YouTube TV 深色劇院介面**設計，預設以 `#0f0f0f` 深色滿版無側欄開啟官方 **[rednote 網頁版](https://www.rednote.com/zh)**，透過原生 WebView 注入 ES5 遙控器導覽腳本與 TV 樣式，支援**影片進篇自動有聲起播與播畢自動連播下一篇**、全面攔截「打開／下載 App」與反饋／登入干擾彈窗，並針對低階電視進行方向鍵零 Reflow 與 GPU 繪製效能優化，不綁定電視品牌或型號，APK 約 103 KB。

> **免責聲明**：本專案為第三方個人封裝的網頁瀏覽器，**與小紅書／rednote 官方無關**。App 不提供 VPN、不繞過登入驗證，也不略過 HTTPS 憑證錯誤；實際可瀏覽內容與功能皆以網站當下對訪客／登入帳號開放的範圍為準。

---

## 功能特色

- **影片自動起播 ＋ 播畢自動連播下一篇（v1.5.0）**：開啟影片筆記或上下鍵換篇時自動偵測媒體來源並有聲起播（不需多按一次 OK，且尊重使用者手動暫停）；預設開啟「**自動連播下一篇**」（自動取消網站單篇 `loop` 鎖定，播完自動切到下一篇並在列表尾端自動載入更多），可在選單 →「連播」隨時切換「自動下一篇／單篇循環」並記住設定。
- **Android TV 極速流暢度優化（v1.5.0）**：全面移除造成 Blink 同步重排的 `innerText`、刪除高成本 CSS `:has()` 父層選擇器、將方向鍵候選掃描優化為視口預濾＋結果快取、停用電視低階 GPU 易掉幀的平滑捲動動畫、加入方向鍵長按 95ms 防塞車節流、將全頁輪詢改為節流 `MutationObserver`＋1500ms 低頻巡檢，並在筆記全螢幕劇院播放時暫停繪製底層瀑布流卡片以釋放 GPU 負擔。
- **YouTube TV 深色劇院全版介面**：採用深炭黑 `#0f0f0f` 底色與深色卡片，移除會觸發 450px 窄畫面與風控頁的手機版 UA；預設隱藏左側欄並解除寬度上限，首頁與搜尋頁改為響應式滿版瀑布流 Grid（支援 640p／960p／720p／1080p）。選單「版面切換」可即時切換「TV 全版（無側欄）」與「標準桌面（含左側欄）」。
- **頂部大分類膠囊完整展開**：解除分類列高度與 `overflow: hidden` 限制，改為自動換行的 YouTube TV 膠囊列，所有分類（推薦、穿搭、美食、旅行、健身、影片…）完整顯示不截斷。
- **全面攔截反饋、登錄與 App 下載彈窗**：非登入頁零閃爍隱藏並背景關閉自動跳出的登入視窗、反饋／NPS 調查與所有「打開／下載 rednote / 小紅書 App」按鈕；同時在頂部右上角提供固定 **「登入」** 與 **「選單」** 按鈕，隨時可主動點擊進入官方 `/zh/login` 登入頁。
- **筆記預設關閉評論 ＋ 按下／上直接換篇**：開啟筆記時預設隱藏右側評論區，影片／圖片獨佔 `100vw × 100vh` 全螢幕劇院舞台；按遙控器 **下／上鍵** 直接切換瀑布流下一篇／上一篇筆記，按 **右鍵 → OK** 隨時展開／收起深色評論抽屜，按返回先收起評論再回到首頁並聚焦回最後觀看的卡片。
- **遙控器友善導覽**：畫面上的可操作元素會顯示高對比焦點框，支援方向鍵移動、邊緣自動捲動、長按上／下快速捲頁，且焦點會鎖定在開啟中的彈窗或筆記覆蓋層內。
- **基本遙控器也能開選單**：無需專屬選單鍵，在網頁畫面**長按 OK 約 0.7 秒**即可開啟 App 選單；放開後不會誤觸第一個按鈕。
- **圖文筆記輪播與影片控制**：
  - 開啟圖文筆記時優先聚焦左右換圖箭頭（`.arrow-controller`），方便直接翻頁。
  - 開啟影片筆記時自動恢復播放器預設被靜音的音量，並支援播放／暫停／快轉／倒轉；選單內提供**聲音開關（開啟／靜音）**並自動記住偏好。
- **雙模式搜尋**：
  - **站內搜尋**：開啟官方搜尋結果頁（`/zh/search_result?keyword=...`，未登入依站方提示）。
  - **公開索引（免登入）**：透過 DuckDuckGo HTML 搜尋 `rednote.com` 與 `xiaohongshu.com` 公開筆記，無結果時會提示改用站內搜尋或返回。
- **主站網域自動改走 `rednote.com`**：導覽與外部連結若指向 `www.xiaohongshu.com`／`xiaohongshu.com`，會自動改寫為同路徑的 `https://www.rednote.com`（維持 HTTPS 憑證驗證，不改寫 `pages.`、`picasso-static.` 等資源子網域）。
- **連線狀態與啟動錯誤診斷**：
  - HTTPS 憑證錯誤一律停止連線（`handler.cancel()`），於頂端短暫提示並可至選單「連線狀態」檢視失敗主機、錯誤碼、憑證主體、簽發者與排查建議。
  - 採用兩階段啟動，若 WebView 引擎無法載入或程序崩潰，會顯示原生錯誤頁與恢復選項。
- **網頁輸入框支援**：進入網頁文字輸入框時放行 OK／Enter 與左右鍵給原生輸入與游標操作，並支援呼叫系統虛擬鍵盤；方向鍵離開輸入框時主動 `blur()`。
- **相容性與效能優化**：支援 Android 5.0（API 21）以上，內建無 `:has()` 的舊版 WebView 焦點卡片樣式回退、防重複注入與低成本 DOM 輪詢最佳化。

---

## 遙控器操作速查

| 按鍵 | 功能 |
| --- | --- |
| 方向鍵 上／下／左／右 | 首頁移動焦點框；筆記全螢幕（評論關閉）時 **下／上 直接切換下一篇／上一篇**，右鍵移至「評論」按鈕 |
| 短按 OK／Enter | 開啟筆記／點擊按鈕／展開或收起評論／切換輪播／播放或暫停影片；輸入框內呼叫鍵盤或送出 |
| 長按 OK（約 0.55 秒） | 開啟 App 選單（亦可直接點擊畫面右上角「選單」按鈕） |
| 返回鍵 | 收起評論抽屜 → 關閉選單、全螢幕或筆記 → 回上一頁；首頁 2.2 秒內連按兩次離開 |
| 長按上／下 | 快速捲動頁面 |
| 頻道 ±／Page Up／Down | 整頁捲動 |
| 播放／暫停／快轉／倒轉 | 控制影片播放與快進／快退 10 秒 |
| 全螢幕影片 左／右 | 快退／快進 10 秒 |
| 選單鍵／資訊鍵／紅色鍵 | 開啟 App 選單 |
| 搜尋鍵 | 開啟雙模式搜尋對話框 |

---

## 安裝與升級

| 電視目前狀態 | 建議方式 |
| --- | --- |
| 尚未安裝 | 直接安裝 **`Xiaohongshu-TV-v1.5.0.apk`** |
| 已安裝 v1.2～v1.4.0 | 直接覆蓋安裝（沿用同一套件與簽章金鑰，保留設定與登入狀態） |
| 原版 v1.1 或其他來源版本 | 若出現簽章衝突／應用程式未安裝，請先卸載舊版再安裝 |

### 安裝方式（USB 側載）
1. 下載 Releases 中的 `Xiaohongshu-TV-v1.5.0.apk`（或解壓縮 `Xiaohongshu-TV-v1.5.0.zip`）。
2. 複製至 USB 隨身碟並插入電視，使用檔案管理員開啟 APK。
3. 依系統提示允許該檔案管理員「安裝未知應用程式」。
4. 安裝完成後即可從應用程式列表或 Android TV 首頁啟動「小紅書 TV」。

> 詳細操作、品牌建議設定、憑證錯誤排查與常見問題，請參閱 [安裝與遙控器說明.md](安裝與遙控器說明.md)。

---

## 專案結構

```text
.
├── README.md                              # GitHub 專案說明
├── 安裝與遙控器說明.md                     # 完整安裝、操作、FAQ 與版本驗證紀錄
├── .gitignore                             # 排除簽章私鑰、編譯暫存與舊版封存
├── Xiaohongshu-TV-v1.5.0.apk              # 預編譯安裝檔
├── Xiaohongshu-TV-v1.5.0.zip              # 交付壓縮包（APK + 說明文件）
├── 原始碼/
│   ├── AndroidManifest.xml                # Manifest、Intent Filters 與版本資訊
│   ├── build.py                           # 官方 Android 工具編譯、對齊與簽章腳本
│   ├── assets/
│   │   ├── tv.js                          # 遙控器導覽、輪播、媒體與編輯狀態橋接腳本
│   │   └── tv.css                         # 電視版面排版放大與焦點框樣式
│   ├── res/                               # App 圖示、TV banner 與字串資源
│   ├── src/com/jy/xiaohongshutv/
│   │   ├── MainActivity.java              # 原生啟動頁、WebView 設定、選單、搜尋與按鍵處理
│   │   ├── SiteUrls.java                  # 主站網域改寫工具（xiaohongshu.com -> rednote.com）
│   │   └── StartupFailure.java            # 啟動失敗例外格式化工具
│   └── tests/                             # 自動化測試（封裝、JVM、Playwright DOM）
├── tests/                                 # 選用的公開網頁實測探針腳本
└── 驗證報告/                               # 歷次編譯、封裝與瀏覽器驗證紀錄（JSON / TXT）
```

---

## 自行編譯與測試

本專案不依賴 Gradle，直接透過 Python 呼叫官方 Android SDK 工具鏈編譯（`aapt2` → `javac` → `jar` → `d8` → `zipalign` → `apksigner`）。

### 環境需求
- Python 3.8+
- JDK 17
- Android SDK `build-tools`（android-14 / API 34）與 `platforms/android-34/android.jar`
- 執行 DOM 測試另需 Python `playwright` 與 Google Chrome

### 簽章金鑰說明
為了安全，簽章私鑰（`*.jks`）已加入 `.gitignore`，**不會上傳至公開 GitHub**。自行編譯前請先建立自己的 PKCS12 金鑰（或指定既有金鑰）：

```powershell
keytool -genkeypair -v -keystore my-release.jks -storetype PKCS12 `
  -alias xhstv -keyalg RSA -keysize 2048 -validity 10000 `
  -storepass YOUR_PASSWORD -keypass YOUR_PASSWORD
```

### 編譯指令

```powershell
$env:XHS_TOOLS = "C:\path\to\android-tools"
$env:XHS_JDK   = "C:\path\to\jdk17"
$env:XHS_KS    = "C:\path\to\my-release.jks"
$env:XHS_KS_ALIAS = "xhstv"
$env:XHS_KS_PASS  = "YOUR_PASSWORD"

python -X utf8 原始碼/build.py
```

`build.py` 會讀取 `AndroidManifest.xml` 的 `versionName`，自動產生對應版本的 APK，並驗證 `resources.arsc` 未壓縮且 4-byte 對齊、通過 `zipalign` 與 v1／v2／v3 簽章檢查後清除 `.idsig` 與 `原始碼/build/` 中間產物。

> 若想保留與官方 Release 相同的覆蓋安裝能力，請妥善備份你自己的 `.jks` 金鑰；不同簽章的金鑰無法直接覆蓋安裝。

### 執行自動測試

```powershell
python -X utf8 -m unittest discover -s 原始碼/tests -v
```

目前共 **34 項自動測試**：
- 1 項 APK 封裝測試（`resources.arsc` 未壓縮與 4-byte 對齊）
- 23 項瀏覽器 DOM／CSS 測試（焦點導覽、分類膠囊自動換行不截斷、非登入頁彈窗攔截與專用登入頁聚焦、頂部登入按鈕、筆記預設關閉評論抽屜與上下切篇、影片自動有聲起播與尊重手動暫停、播畢自動連播與單篇循環切換、筆記開啟時隱藏底層背景繪製、圖文輪播、卡片層級回退、App 按鈕隱藏與跳過、TV 全版 CSS 展開、輸入框退出、媒體鍵、音量恢復與記憶）
- 5 項 JVM 啟動錯誤格式化測試
- 5 項網域改寫與 SSL 取消／憑證資訊接線測試

---

## 已知限制

- **尚未在實體 Android TV／小米電視上驗證**：已通過官方 build-tools 編譯簽章、34 項自動測試與歷次未登入桌面 Chrome 實測；但各品牌遙控器按鍵映射、硬體解碼、HDR 與系統 WebView 回收行為仍以真機實測為準。
- **網站改版與登入牆**：小紅書／rednote 為動態 SPA，站方 DOM、風控與登入政策可能隨時調整，部分內容、留言或站內搜尋可能要求登入。
- **外部搜尋引擎限制**：DuckDuckGo HTML 搜尋端點偶爾會回傳驗證挑戰頁（0 筆結果），遇到時請改用站內搜尋或首頁分類瀏覽。
- **網路環境影響**：部分地區或網路若對舊網域攔截憑證，App 會自動改走 `www.rednote.com`；若連 `rednote.com` 資源也受阻，需自行調整網路環境（如 DNS 或熱點）。

---

## 目前版本資訊（v1.5.0）

| 項目 | 值 |
| --- | --- |
| 檔案名稱 | `Xiaohongshu-TV-v1.5.0.apk` |
| 檔案大小 | `103,075` bytes |
| versionName / versionCode | `1.5.0` / `16` |
| minSdk / targetSdk | `21`（Android 5.0）/ `34` |
| APK SHA-256 | `17a43c2a0734e25fc7d4dd02d531db5fd2f30fc5d881e1010fd26a0542a29f71` |
| 簽章憑證 SHA-256 | `fc9d8e97aeb567b2be9c6b73153853d26fe9734c15b7c801418f6d0fe41d8233` |
