<div align="center">

<img src="doc/images/logo.svg" width="104" alt="doona">

# doona Android 版

**在 App 內執行 honk 引擎的 Android VPN 用戶端。**

[English](README.md) | 繁體中文

[功能](#功能) / [開發](#開發) / [建置](#建置) / [相關專案](#相關專案) / [授權](#授權)

</div>

doona Android 版是 [honk](https://github.com/daeuniverse/honk) 的 Android 用戶端。honk 引擎編譯成原生函式庫放進 App，不需要另外執行 honk。系統需求為 Android 12（API 31）以上；節點可從訂閱、分享連結或 QR 碼加入。目前沒有發布版，請從原始碼建置 APK，步驟見[建置](#建置)。

<img src="doc/images/overview-zh-TW.webp" alt="活動、流量、節點、節點詳情、統計、設定與主題頁面">

## 功能

### 活動與連線

- 出站模式可切換規則、全域與直連。
- 在活動頁測試延遲。
- 從快速設定圖塊連線或中斷連線，也可從 VPN 通知中斷連線。

### 節點與策略群組

- 搜尋節點，並依延遲、穩定性、名稱或地區排序。
- 綜合評分群組依節點的可靠度與近期連線品質選擇節點。
- 貼上分享連結或掃描 QR 碼即可加入節點。
- 同一個群組可以讓 TCP 與 UDP 使用不同節點。

### 訂閱

- 每個訂閱各自設定更新間隔、User-Agent 與下載路由。
- 下載路由只影響擷取訂閱，不影響該訂閱節點的流量。

### 依 App

- 決定哪些 App 經由 VPN：全部 App、只有勾選的 App，或勾選的 App 以外。

<img src="android/doona-android/app/src/test/screenshots/app-rv-perapp-light.png" width="280" alt="依 App 頁面，可選全部 App、只有勾選的或勾選的以外">

### 連線與統計

- 列出並搜尋目前的連線，可關閉單一連線或全部關閉。
- 檢視今日、本週或本月的流量。
- 檢視訂閱額度、分流比例與延遲分布。

<img src="android/doona-android/app/src/test/screenshots/app-rv-connections-close-all-light.png" width="280" alt="連線清單與全部關閉的確認面板">

### 診斷

- 檢視流程記錄與流量路徑，以及 DNS 查詢、快取與日誌。
- 檢視引擎日誌與事件。
- 匯出診斷報告。

<img src="android/doona-android/app/src/test/screenshots/proto-rv-diag-flows-map-light.png" width="280" alt="依規則、出站與節點分組的流量路徑">

### 外觀

- 主題可跟隨系統，或選擇淺色、深色、純黑。
- 強調色可跟隨系統，或選擇固定顏色。
- 介面支援英文、繁體中文與簡體中文。

## 開發

App 位於 `android/doona-android`。`crates/doona-core` 是它連接 honk 內嵌引擎的 JNI 橋接層；`crates/honk-android` 與 `android/tunbench` 是效能測試工具，量測結果不作為 CI 的通過條件。

### 目錄

| 路徑 | 內容 |
| --- | --- |
| `android/doona-android/` | App（套件名 `dev.doona.android`），以 Jetpack Compose 撰寫。Gradle 用 cargo-ndk 建置原生核心。 |
| `crates/doona-core/` | Rust 的 JNI 橋接層，建置成 `libdoonacore.so`，連結 honk 的內嵌引擎。 |
| `crates/honk-android/` | Rust crate，用 cargo-ndk 建置成 `libhonkengine.so`。它是獨立的 crate，有自己的 `Cargo.lock`、`rust-toolchain.toml` 和 release profile。 |
| `android/tunbench/` | TunBench 的 Gradle 專案（套件名 `dev.tunbench`）。hev-socks5-tunnel 是 `app/src/main/jni/` 下的 submodule。 |
| `android/scripts/` | 執行測試的 `run.sh`、分析用的 `analyze.py`、`build-netstack-bench.sh`，以及建置與執行說明。 |
| `android/plans/` | 測試計畫：`smoke.json`、`compare.json`（第一輪）和 `compare-v2.json`（第二輪，加上目標速率 2000 Mbit/s 的 bulk）。 |
| `doc/en/design/android-bench.md` | 測試工具的設計，以及保證數據有效的規則（[簡體中文版](doc/zh/design/android-bench.md)）。 |
| `doc/zh-TW/troubleshooting.md` | [Android 上的 doona VPN 疑難排解](doc/zh-TW/troubleshooting.md)。 |
| `.github/workflows/android.yml` | CI：腳本檢查、檔案與函式的上限、rustfmt、Clippy、測試、Kotlin 格式、APK 建置、Android lint、JVM 測試和 16 KiB 分頁對齊檢查。 |

`crates/honk-android/Cargo.toml` 從 Git 取得 honk-netstack，固定在 [Glassyiris/honk](https://github.com/Glassyiris/honk) 的 `c5b36a64`，也就是 [daeuniverse/honk#483](https://github.com/daeuniverse/honk/pull/483) 的頂端。

### 建置

先安裝 [`android/scripts/README.md`](android/scripts/README.md#prerequisites) 列出的前置需求：JDK 21、含 API 37.1 平台與 NDK `30.0.16248370` 的 Android SDK、加上 `aarch64-linux-android` target 的 rustup，以及 cargo-ndk 4.1.2。接著建置用戶端的 debug APK：

```sh
git clone --recursive https://github.com/Zakkaus/doona-android
cd doona-android/android/doona-android
./gradlew assembleDebug
```

APK 位於 `android/doona-android/app/build/outputs/apk/debug/app-debug.apk`；release 建置見 [`android/doona-android/README.md`](android/doona-android/README.md)。TunBench 效能測試 APK 以相同方式在 `android/tunbench` 建置，輸出到 `android/tunbench/app/build/outputs/apk/debug/app-debug.apk`。在那裡，`assembleDebug` 會執行 `:app:buildHonkEngineDebug`，由它提供該建置變體的原生函式庫：在 `crates/honk-android` 執行 `cargo ndk`，參數是 `rustc --lib --crate-type cdylib --release --locked --features bench`。只建 `cdylib`，因為 Cargo 遇到同時是 `rlib` 的編譯單元就不套用 `lto = "fat"`。

[`.github/workflows/android.yml`](.github/workflows/android.yml) 列出 CI 執行的檢查。

### 驗證 Geo 資料版本

在倉庫根目錄使用 `uv` 與 Python 3.11 以上版本，下載鎖定版本的 MetaCubeX 完整 DAT 檔，並將 `geo-manifest.json` 寫入獨立的輸出目錄。Rust 驗證工具沿用 `doona-core` 的工具鏈與 honk commit；在主機上建置還需要 CMake 和 libclang。

```sh
bundle=$(mktemp -d)
uv run crates/doona-core/tools/update_geo.py "$bundle"
uv run crates/doona-core/tools/update_geo.py --check "$bundle"
(cd crates/doona-core/tools/geo-check && DAE_LOCATION_ASSET="$bundle" cargo run --locked -- tests/fixtures/required-labels.dae)
```

[每週排程](.github/workflows/geo-bundle.yml) 驗證最新版本後，重新產生第三方授權聲明中的 Geo 項目。它將 `geo-pins.json`、`THIRD_PARTY_NOTICES.md` 與授權索引檔以同一個 commit 提交到 `main`，再以 dispatch 觸發 Android 工作流程，因為用 [`GITHUB_TOKEN` 建立的 commit 不會啟動 push 工作流程](https://docs.github.com/en/actions/concepts/security/github_token#when-github_token-triggers-workflow-runs)。排程必須放在預設分支。DAT 檔不納入版本控制；doona 的 APK 內含鎖定版本的兩個 DAT 檔。

推送 `v*` 標籤時，只要有一個鎖定的 DAT 檔與 MetaCubeX 最新版本不同，CI 就會失敗，也不建置發版 APK。加標籤前可執行 `uv run crates/doona-core/tools/update_geo.py --current` 檢查。需要更新時，先執行 `gh workflow run geo-bundle.yml`，再為包含新版本鎖定檔的 commit 加標籤。

MetaCubeX 會替換 `latest` 的附件，並強制推送 `release` 分支。版本鎖定檔使用含 commit SHA 的快照 URL，大小與 SHA-256 取自 release API。URL 不會指向新版內容，但 GitHub 可能回收舊的 `release` commit；是否設置第一方鏡像仍由維護者決定。

開啟核心前，App 會在需要安裝時驗證兩個隨附 DAT 檔的大小與 SHA-256，再將它們原子安裝到私有資料目錄。若安裝中斷，下次開啟時會依完成標記補齊，保留舊版安裝留下的完整無標記檔案，也不覆寫線上更新的資料。不必連上 VPN 就能讀取更新排程與資料狀態。啟用自動更新後，Android 只在 VPN 已連線時等到設定的時間才檢查更新；待命時不設更新計時器，也不輪詢。

### 執行測試

執行測試需要 `adb`，以及開啟 USB 偵錯的手機。也可以拔掉傳輸線、改用無線 adb 執行，量測期間手機就不會被 USB 充電。安裝 APK、用 `run.sh` 執行測試計畫、用 `analyze.py` 把 Perfetto trace 換算成能耗和喚醒次數，都寫在 [`android/scripts/README.md`](android/scripts/README.md)。

## 參與貢獻

回報問題前請閱讀[支援指南](.github/SUPPORT.md)；提交 PR 前請閱讀[貢獻指南](CONTRIBUTING.md)。

## 相關專案

- [honk](https://github.com/daeuniverse/honk)：代理引擎，honk-netstack 在這個倉庫。
- [doona](https://github.com/Zakkaus/doona)：honk 的 web 介面。

## 授權

doona-android 採用 AGPL-3.0-only 授權，見 [LICENSE](LICENSE)。
如果你散布修改版，或執行修改版並讓使用者透過網路與它互動，就必須向這些使用者提供取得對應原始碼的方式。

honk 維持 GPL-3.0-only 授權，依 [GPL-3.0 第 13 條](https://www.gnu.org/licenses/gpl-3.0.html#section13) 與 doona-android 結合。
hev-socks5-tunnel 子模組維持原有的 MIT 授權。
