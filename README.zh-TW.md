<div align="center">

<img src="doc/images/logo.svg" width="104" alt="doona">

# doona Android 版

[English](README.md) | 繁體中文

[功能](#功能) / [開發](#開發) / [建置](#建置) / [驗證 Geo 資料版本](#驗證-geo-資料版本) / [執行效能測試](#執行效能測試) / [參與貢獻](#參與貢獻) / [相關專案](#相關專案) / [授權](#授權)

</div>

doona 是 [honk](https://github.com/daeuniverse/honk) 代理引擎的 Android VPN 用戶端。App 內建 honk 原生函式庫，需使用 Android 12（API 31）以上的 arm64 裝置。

依[建置](#建置)步驟取得並安裝 APK。若使用節點分享連結，複製連結（一行一個），點「貼上分享連結」，確認節點後點「新增」。若使用訂閱，點「新增訂閱」，輸入網址後點「新增」。公網 HTTP 連結須確認才會以明文下載。等訂閱新增完成，再點「完成」返回。在「活動」點「連線」，允許 Android 建立 VPN。

在歡迎頁點「稍後再說」即可進入「活動」，之後仍可在「活動」新增訂閱。

<img src="doc/images/overview-zh-TW.webp" alt="上排為活動、策略、連線，下排為統計、設定及節點詳情">

## 功能

### 活動

- 在「活動」連線或中斷連線，以「出站模式」切換「規則」、「全域」或「直連」，也可點「測試延遲」。快速設定的 doona 圖塊可切換 VPN，VPN 通知也能中斷連線。
- 若「活動」顯示 VPN 流量已暫停，經由 VPN 的流量仍會封鎖。點選「重試」可重新連線，點選「中斷連線」可關閉 VPN。
- 點「下載」或「上傳」開啟「流量」，查看即時速率，以及 honk 流量計數器起算後的用量和經過時間。圖表的時間範圍可選 1 分鐘至 1 小時，拖曳可查看各時間點的速率。

<img src="android/doona-android/app/src/test/screenshots/app-rv-traffic-light.png" width="280" alt="流量頁的下載、上傳分頁與即時速率圖表">

### 策略

- 可新增策略群組、編輯成員及測試群組延遲。群組策略有「手動選擇」、「平均最快」、「依序備援」、「負載平衡」及「綜合評分」。「綜合評分」會依節點的可靠度與近期連線品質自動選擇。開啟「分開選擇 TCP/UDP」可讓兩種協定使用不同節點。
- 在「規則」模式下，可新增、編輯或調整「路由規則」的順序，第一條符合的規則生效。可用「新增服務規則」加入預設項目，在套用「範本」前檢視變更，或啟用「封鎖廣告」。此模式下，「封鎖 QUIC」只在規則來源為範本時顯示。

### 節點與訂閱

- 搜尋節點時，可依訂閱篩選，並依「延遲」、「名稱」或「地區」排序。有足夠的測量資料時，也可依「穩定」排序。開啟節點可檢視延遲記錄及連線資訊。可分享的節點提供「複製分享連結」與「顯示 QR 碼」。
- 在「新增節點」貼上分享連結（一行一個）、掃描 QR 碼，或用「代理鏈」依序串接兩到四個現有節點。新增的節點可加入策略群組。
- 在「新增訂閱」選用預設的 User-Agent 或自行輸入。欄位留空時，會使用 honk 的預設值。
- 可對個別訂閱執行「立即更新」，也可各自設定更新間隔和 User-Agent。「下載路由」可選直連、依路由規則或經由策略群組，只影響訂閱下載，不改變節點的流量路由。
- 在「設定」關閉訂閱的「自動更新」，可暫停排程而不變更個別訂閱的更新間隔。「訂閱提醒」可在到期前 3 天內、已到期或用量達 90% 時通知。

<img src="android/doona-android/app/src/test/screenshots/app-rv-addnode-ready-light.png" width="280" alt="新增節點面板中已填入分享連結">

### 連線與統計

- 在「連線」搜尋目前的連線，也可依 App 篩選。開啟連線可檢視「路徑」，或依目的地新增規則。可逐一關閉連線；「全部關閉」只處理目前清單中的連線，不影響搜尋或篩選結果以外的連線。doona 無法關閉由系統核心直連的連線。
- 在「統計」可查看「今天」、「本週」或「本月」的用量，以及訂閱額度、節點分布、延遲分布和分流比例。也可以測試所有節點的延遲，或更新所有訂閱。

<img src="android/doona-android/app/src/test/screenshots/app-rv-connections-light.png" width="280" alt="目前的連線清單，含 App 篩選與各連線用量">

### 設定檔與 DNS

- 在「設定檔」匯入 honk 設定檔、從範本建立設定，或編輯原始碼並在套用前檢視差異。「版本記錄」可復原舊版本，也可匯出設定檔。
- 「生效組態」顯示 honk 目前套用的設定。「追蹤模擬」可用網域或 IP 位址測試路由規則，不套用目前的出站模式。
- 在「設定」的「DNS」選用預設的上游伺服器或輸入自訂位址。也可管理「DNS 伺服器」，編輯查詢及回應規則。

<img src="android/doona-android/app/src/test/screenshots/app-rv-config-diff-light.png" width="280" alt="套用前預覽設定檔原始碼的差異">

### 設定

- 在「依 App」以「全部 App」、「只有勾選的」或「勾選的以外」指定哪些 App 經由 VPN。「永久連線 VPN」會開啟 Android 的 VPN 設定。「關閉 IPv6」會讓經由 VPN 的 App 只用 IPv4。
- 可開啟「切換後中斷舊連線」，在切換路由時關閉受影響的連線。若想在 VPN 意外中斷時收到通知，可開啟「中斷連線時通知」。
- 「主題」可選「跟隨系統」、「淺色」、「深色」或「純黑」。強調色可用系統配色或選固定顏色。「語言」可跟隨系統，或選英文、繁體中文、簡體中文。
- 點「檢查更新」可查詢 GitHub 是否有新版。只有查到新版時，結果才會提供通往倉庫發布清單的連結。

<img src="android/doona-android/app/src/test/screenshots/app-rv-perapp-light.png" width="280" alt="依 App 頁面的三種 VPN 套用範圍">

### 診斷

- 在「診斷」檢視「流程記錄」與「流量路徑」、執行「DNS 查詢」，也能查看「DNS 快取」、「DNS 日誌」、「DNS 統計」、「日誌」及「事件」。可在「設定」調整「日誌等級」。
- 在「回報問題」點「分享檔案」可匯出診斷 ZIP；點「在 GitHub 回報」會開啟已填入部分資料的問題表單。送出前請自行附上 ZIP。
- 如果報告包含 VPN 中斷連線的事件，`report.json` 的 `lastVpnStopCause` 會列出最近一次記錄的原因。

<img src="android/doona-android/app/src/test/screenshots/proto-rv-diag-events-light.png" width="280" alt="診斷頁面中的近期事件">

## 開發

App 位於 `android/doona-android`。`crates/doona-core` 是它連接 honk 內嵌引擎的 JNI 橋接層；`crates/honk-android` 與 `android/tunbench` 是效能測試工具，量測結果不作為 CI 的通過條件。

### 目錄

| 路徑 | 內容 |
| --- | --- |
| `android/doona-android/` | App（應用程式 ID `org.daeuniverse.doona`），以 Jetpack Compose 撰寫。Gradle 用 cargo-ndk 建置原生核心。 |
| `crates/doona-core/` | Rust 的 JNI 橋接層，建置成 `libdoonacore.so`，連結 honk 的內嵌引擎。 |
| `crates/honk-android/` | Rust crate，用 cargo-ndk 建置成 `libhonkengine.so`。它是獨立的 crate，有自己的 `Cargo.lock`、`rust-toolchain.toml` 和 release profile。 |
| `android/tunbench/` | TunBench 的 Gradle 專案（套件名 `dev.tunbench`）。hev-socks5-tunnel 是 `app/src/main/jni/` 下的 submodule。 |
| `android/scripts/` | 執行測試的 `run.sh`、分析用的 `analyze.py`、`build-netstack-bench.sh`，以及建置與執行說明。 |
| `android/plans/` | 測試計畫：`smoke.json`、`compare.json`（第一輪）和 `compare-v2.json`（第二輪，加上目標速率 2000 Mbit/s 的 bulk）。 |
| `doc/en/design/android-bench.md` | 測試工具的設計，以及保證數據有效的規則（[簡體中文版](doc/zh/design/android-bench.md)）。 |
| `doc/zh-TW/troubleshooting.md` | [Android 上的 doona VPN 疑難排解](doc/zh-TW/troubleshooting.md)。 |
| `.github/workflows/android.yml` | CI：腳本檢查、檔案與函式的上限、rustfmt、Clippy、測試、Kotlin 格式、APK 建置、Android lint、JVM 測試和 16 KiB 分頁對齊檢查。 |

`crates/honk-android/Cargo.toml` 將效能測試使用的 honk-netstack 鎖定於 [Glassyiris/honk](https://github.com/Glassyiris/honk) 的 `92211429`。

若要用截圖基準檔重製 README 的總覽圖，請在 `android/doona-android` 執行：

```sh
uv run --no-project --with pillow python -I tools/readme_overview.py
```

### 建置

先安裝 JDK 21、含 API 37.1 平台與 NDK `30.0.16248370` 的 Android SDK、倉庫指定的 Rust 工具鏈及其 `aarch64-linux-android` 目標（透過 rustup 安裝），以及 cargo-ndk 4.1.2。工具鏈設定見 [`android/scripts/README.md`](android/scripts/README.md#prerequisites)。建置用戶端的原生核心時，主機還需要 CMake 和 libclang。以下指令會建置用戶端的偵錯 APK：

```sh
git clone --recursive https://github.com/Zakkaus/doona-android
cd doona-android/android/doona-android
./gradlew assembleDebug
```

APK 位於 `android/doona-android/app/build/outputs/apk/debug/app-debug.apk`；release 建置見 [`android/doona-android/README.md`](android/doona-android/README.md)。TunBench 效能測試 APK 以相同方式在 `android/tunbench` 建置，輸出到 `android/tunbench/app/build/outputs/apk/debug/app-debug.apk`。在那裡，`assembleDebug` 會執行 `:app:buildHonkEngineDebug`，由它提供該建置變體的原生函式庫：在 `crates/honk-android` 執行 `cargo ndk`，參數是 `rustc --lib --crate-type cdylib --release --locked --features bench`。只建 `cdylib`，因為 Cargo 遇到同時是 `rlib` 的編譯單元就不套用 `lto = "fat"`。

[`.github/workflows/android.yml`](.github/workflows/android.yml) 列出 CI 執行的檢查。

### 驗證 Geo 資料版本

在倉庫根目錄使用 `uv` 與 Python 3.11 以上版本，下載鎖定版本的 MetaCubeX 完整 DAT 檔，並將 `geo-manifest.json` 寫入獨立的輸出目錄。Rust 驗證工具沿用 `doona-core` 的工具鏈，在主機上建置時需要 CMake 和 libclang。

```sh
bundle=$(mktemp -d)
uv run crates/doona-core/tools/update_geo.py "$bundle"
uv run crates/doona-core/tools/update_geo.py --check "$bundle"
(cd crates/doona-core/tools/geo-check && DAE_LOCATION_ASSET="$bundle" cargo run --locked -- tests/fixtures/required-labels.dae)
```

[Geo 工作流程](.github/workflows/geo-bundle.yml)每週執行，也可手動觸發。它會下載 MetaCubeX 最新的資料套件，驗證檔案並檢查必要的 Geo 標籤。若驗證後的鎖定版本有變，工作流程會重製第三方授權聲明中的 Geo 項目，將 `geo-pins.json`、`THIRD_PARTY_NOTICES.md` 與授權索引檔一併提交到 `main`，再主動觸發 Android 工作流程。以 `GITHUB_TOKEN` 建立的 commit 不會啟動 push 工作流程。排程必須放在預設分支。

doona 的 APK 內含鎖定版本的兩個 DAT 檔，檔案不納入版本控制。

推送 `v*` 標籤時，只要有一個鎖定的 DAT 檔與 MetaCubeX 最新版本不同，CI 就會失敗，也不建置發版 APK。加標籤前可執行 `uv run crates/doona-core/tools/update_geo.py --current` 檢查。若需更新鎖定檔，執行 `gh workflow run geo-bundle.yml`；等工作流程成功完成後，再為包含已驗證鎖定版本的 commit 加標籤。

MetaCubeX 會替換 `latest` 的附件，並強制推送 `release` 分支。版本鎖定檔使用含 commit SHA 的快照 URL，大小與 SHA-256 取自 release API。URL 不會指向新版內容，但 GitHub 可能回收舊的 `release` commit。

安裝隨附的 DAT 檔時，App 會在開啟核心前驗證兩個檔案的大小及 SHA-256。若安裝中斷，下次開啟時會重試，不覆寫已完整安裝的線上更新資料。可在「設定」手動更新「GeoIP/GeoSite」，或設定「GeoIP/GeoSite 自動更新」。手動與定時更新都只在 VPN 已連線時執行。

### 執行效能測試

執行測試時，`adb` 可透過 USB 或 Wi-Fi 連到手機。Android 11 以上可使用「無線偵錯」配對，無須開啟 USB 偵錯。若採用指南中的 `adb tcpip` 做法，初次設定時須接上 USB 並開啟 USB 偵錯。若要量測電池供電時的表現，請拔掉 USB 線。安裝 APK、用 `run.sh` 執行測試計畫、用 `analyze.py` 把 Perfetto trace 換算成能耗和喚醒次數，都寫在 [`android/scripts/README.md`](android/scripts/README.md)。

## 參與貢獻

回報問題前請閱讀[支援指南](.github/SUPPORT.md)；提交 PR 前請閱讀[貢獻指南](CONTRIBUTING.md)。

## 相關專案

- [honk](https://github.com/daeuniverse/honk)：代理引擎，honk-netstack 在這個倉庫。
- [doona](https://github.com/Zakkaus/doona)：honk 的 web 介面。

## 授權

doona-android 採用 AGPL-3.0-only 授權，見 [LICENSE](LICENSE)。
散布修改後的原始碼時，須沿用 AGPL 授權，並在顯眼處註明曾修改及相關日期。若散布 APK 等二進位檔，須以授權條款允許的方式提供對應原始碼，例如隨二進位檔一併提供。若使用者透過網路與修改版遠端互動，修改版須在顯眼處告知使用者如何透過網路免費取得對應原始碼。

honk 維持 GPL-3.0-only 授權，依 [GPL-3.0 第 13 條](https://www.gnu.org/licenses/gpl-3.0.html#section13) 與 doona-android 結合。
hev-socks5-tunnel 子模組維持原有的 MIT 授權。
