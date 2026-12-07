<div align="center">

<img src="doc/images/logo.svg" width="104" alt="doona">

# doona for Android

**An Android VPN client that runs the honk engine inside the app.**

English | [繁體中文](README.zh-TW.md)

[Features](#features) / [Development](#development) / [Build](#build) / [Related projects](#related-projects) / [License](#license)

</div>

doona for Android is the Android client for [honk](https://github.com/daeuniverse/honk). The app contains the engine as a native library, so no separate honk process runs. It needs Android 12 (API 31) or later, and takes nodes from subscriptions, share links, or QR codes. There is no release build yet; build the APK from source, as described in [Build](#build).

<img src="doc/images/overview-en.webp" alt="Activity, traffic, nodes, node details, statistics and settings pages">

## Features

### Activity and connection

- Switch the outbound mode between Rule, Global and Direct.
- Run a latency test from the activity page.
- Toggle the VPN from the Quick Settings tile, or disconnect from the VPN notification.

### Nodes and groups

- Search nodes and sort them by latency, stability, name or region.
- A Score group picks a node by its observed reliability and recent connection quality.
- Add nodes by pasting share links or scanning a QR code.
- A group can use one node for TCP and another for UDP.

### Subscriptions

- Each subscription keeps its own update interval, User-Agent and download route.
- The download route applies to fetching the subscription, not to the traffic of its nodes.

### Per-app

- Choose which apps use the VPN: all apps, only the checked apps, or all but the checked apps.

<img src="android/doona-android/app/src/test/screenshots/app-rv-perapp-en.png" width="280" alt="Per-app page with All apps, Only checked and All but checked">

### Connections and statistics

- List and search live connections, and close one or all of them.
- See data used for today, this week or this month.
- Check the subscription quota, the routing split and the latency spread.

<img src="android/doona-android/app/src/test/screenshots/app-rv-connections-en-light.png" width="280" alt="Connections list with per-app traffic">

### Diagnostics

- Inspect flows and their traffic path, and the DNS queries, cache and log.
- Read the engine logs and events.
- Export a diagnostic report.

<img src="android/doona-android/app/src/test/screenshots/proto-rv-diag-flows-map-en.png" width="280" alt="Traffic path grouped by rule, outbound and node">

### Appearance

- Follow the system theme, or choose light, dark or pure black.
- Follow the system accent color, or pick a fixed color.
- Run the app in English, Traditional Chinese or Simplified Chinese.

## Development

The app is in `android/doona-android`. `crates/doona-core` is its JNI bridge to honk's embedded engine. `crates/honk-android` and `android/tunbench` are the benchmark tooling; their measurements are not a CI gate.

### Layout

| Path | Contents |
| --- | --- |
| `android/doona-android/` | The app (package `dev.doona.android`) in Jetpack Compose. Gradle builds its native core with cargo-ndk. |
| `crates/doona-core/` | The Rust JNI bridge, built as `libdoonacore.so`, linked against honk's embedded engine. |
| `crates/honk-android/` | The Rust crate, built as `libhonkengine.so` with cargo-ndk. It is a standalone crate with its own `Cargo.lock`, `rust-toolchain.toml` and release profile. |
| `android/tunbench/` | TunBench, the Gradle app (package `dev.tunbench`). hev-socks5-tunnel is a submodule under `app/src/main/jni/`. |
| `android/scripts/` | `run.sh` and `analyze.py` for bench runs, `build-netstack-bench.sh`, and the build and run guide. |
| `android/plans/` | Bench plans: `smoke.json`, `compare.json` (the first round) and `compare-v2.json` (the second, which adds bulk at a 2000 Mbit/s target rate). |
| `doc/en/design/android-bench.md` | The harness design and the rules that make its figures valid ([Chinese](doc/zh/design/android-bench.md)). |
| `doc/en/troubleshooting.md` | [Troubleshoot the doona VPN on Android](doc/en/troubleshooting.md). |
| `.github/workflows/android.yml` | CI: script checks, file and function limits, rustfmt, Clippy, tests, Kotlin format, the APK build, Android lint, the JVM tests and the 16 KiB page alignment check. |

`crates/honk-android/Cargo.toml` takes honk-netstack from Git, pinned to `c5b36a64` on
[Glassyiris/honk](https://github.com/Glassyiris/honk), the head of
[daeuniverse/honk#483](https://github.com/daeuniverse/honk/pull/483).

### Build

Install the prerequisites listed in
[`android/scripts/README.md`](android/scripts/README.md#prerequisites): JDK 21, the Android SDK
with the API 37.1 platform and NDK `30.0.16248370`, rustup with the `aarch64-linux-android`
target, and cargo-ndk 4.1.2. Then build the client's debug APK:

```sh
git clone --recursive https://github.com/Zakkaus/doona-android
cd doona-android/android/doona-android
./gradlew assembleDebug
```

The APK is `android/doona-android/app/build/outputs/apk/debug/app-debug.apk`; [`android/doona-android/README.md`](android/doona-android/README.md)
covers the release build. The TunBench benchmark APK builds the same way from `android/tunbench`, into
`android/tunbench/app/build/outputs/apk/debug/app-debug.apk`. There `assembleDebug` runs
`:app:buildHonkEngineDebug`, which provides that variant's native library: it runs `cargo ndk` in
`crates/honk-android` with `rustc --lib --crate-type cdylib --release --locked --features bench`.
It builds the `cdylib` alone because Cargo skips `lto = "fat"` for a unit that is also an `rlib`.

[`.github/workflows/android.yml`](.github/workflows/android.yml) lists the checks CI runs.

### Verify geo bundle pins

From the repository root, use `uv` with Python 3.11 or newer to fetch the pinned full MetaCubeX DATs
and write `geo-manifest.json` to a separate output directory. The Rust verifier uses the
`doona-core` toolchain and honk revision; its host build also needs CMake and libclang.

```sh
bundle=$(mktemp -d)
uv run crates/doona-core/tools/update_geo.py "$bundle"
uv run crates/doona-core/tools/update_geo.py --check "$bundle"
(cd crates/doona-core/tools/geo-check && DAE_LOCATION_ASSET="$bundle" cargo run --locked -- tests/fixtures/required-labels.dae)
```

[The weekly workflow](.github/workflows/geo-bundle.yml) verifies the newest release and regenerates the
Geo entries of the third-party notices. It commits `geo-pins.json`, `THIRD_PARTY_NOTICES.md` and the
licence index to `main` in one commit, then dispatches the Android workflow, because a commit made with
[`GITHUB_TOKEN` starts no push workflow](https://docs.github.com/en/actions/concepts/security/github_token#when-github_token-triggers-workflow-runs).
The schedule requires the workflow on the default branch.
The build bundles the pinned DATs into the doona APK. The repository does not track them.

CI fails a `v*` tag, and skips its release APK, when a pinned DAT differs from the newest MetaCubeX
release. To check before tagging, run
`uv run crates/doona-core/tools/update_geo.py --current`. To update the pins, run
`gh workflow run geo-bundle.yml`, then tag a commit that has them.

MetaCubeX replaces its `latest` assets and force-pushes its `release` branch. The pins use
commit-qualified snapshot URLs, with sizes and SHA-256 digests from the release API. The URLs
cannot move to newer bytes, but GitHub may garbage-collect old `release` commits. A first-party
mirror is an open owner decision.

Before opening the core, the app verifies the size and SHA-256 of both bundled DATs and seeds
them into its private data directory if needed. A completion marker lets the next open recover
an interrupted installation. A complete unmarked pair from an older installation is left untouched, as are online replacements. The schedule and data status can
be read without connecting the VPN. When automatic updates are enabled, Android waits for the
configured deadline while the VPN is running; in Standby there is no update timer or polling.

### Run a bench

A bench run needs `adb` and a phone with USB debugging. It can also run with the cable unplugged,
over wireless adb, so USB power does not charge the phone during the measurement.
[`android/scripts/README.md`](android/scripts/README.md) covers installing the APK, running a plan
with `run.sh`, and turning the Perfetto trace into energy and wakeup figures with `analyze.py`.

## Contributing

Use the [support guide](.github/SUPPORT.md) for bug reports and [CONTRIBUTING.md](CONTRIBUTING.md) for pull requests.

## Related projects

- [honk](https://github.com/daeuniverse/honk): the proxy engine. honk-netstack lives there.
- [doona](https://github.com/Zakkaus/doona): the web UI for honk.

## License

doona-android is licensed under AGPL-3.0-only; see [LICENSE](LICENSE).
If you distribute a modified version or run one that users interact with over a network, you must offer those users its corresponding source code.

honk remains GPL-3.0-only and is combined with doona-android under [GPL-3.0 section 13](https://www.gnu.org/licenses/gpl-3.0.html#section13).
The hev-socks5-tunnel submodule keeps its own MIT license.
