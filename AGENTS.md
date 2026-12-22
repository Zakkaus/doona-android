# Agent guide

doona-android holds the doona Android VPN app (`android/doona-android`) and its Rust core
(`crates/doona-core`), honk's Android VpnService integration crate (`crates/honk-android`), the
TunBench benchmark app (`android/tunbench`), the bench scripts and plans (`android/scripts`,
`android/plans`) and the harness design (`doc/{en,zh}/design/android-bench.md`). Start with
[`README.md`](README.md) and [`android/scripts/README.md`](android/scripts/README.md).

## Layout

```
.
├── android/doona-android/ # the app: Gradle project, Kotlin UI and VPN service
├── crates/doona-core/     # the app's Rust core (JNI); standalone, own Cargo.lock and toolchain file
├── crates/honk-android/   # Rust crate -> libhonkengine.so; standalone, own Cargo.lock, toolchain file, release profile
├── android/tunbench/      # Gradle app dev.tunbench; hev-socks5-tunnel submodule under app/src/main/jni/
├── android/scripts/       # run.sh, analyze.py (uv project), check_limits.py, build-netstack-bench.sh, android-env.sh, README
├── android/plans/         # bench plans: smoke.json, compare.json, compare-v2.json
├── doc/en, doc/zh         # design/android-bench.md in both languages
└── .github/workflows/     # android.yml: CI for the Rust, Android and script checks
```

## Toolchain

On the maintainer's desktop, `source ~/.cache/android-dev/env.sh` before building. It sets
`JAVA_HOME`, `ANDROID_HOME`, `RUSTUP_HOME`, `CARGO_HOME` and the uv variables, and exports
`CARGO_TARGET_DIR`; override that per build where a step needs its own target directory.
Elsewhere, install the prerequisites in `android/scripts/README.md`.

## Gates

Run these before every push. CI runs all of them except `shfmt`.

In `crates/honk-android`:

```sh
cargo fmt --check
cargo clippy --locked --all-targets -- -D warnings
cargo clippy --locked --all-targets --features bench -- -D warnings
cargo test --locked --features bench
cargo test --locked --release --test relay
cargo ndk -t arm64-v8a --platform 29 clippy --locked --all-targets --features bench -- -D warnings
```

In `crates/doona-core`: `cargo fmt --check`, `cargo clippy --locked --all-targets -- -D warnings` and
`cargo test --locked`. From the root: `python3 crates/doona-core/tools/check_honk_pin.py`,
`android/doona-android/tools/check-no-netstack.sh crates/doona-core` and
`android/doona-android/tools/test-check-no-netstack.sh`.

In `android/doona-android`: `tools/check-tokens.sh`, `tools/check-components.sh --base-rev origin/main`,
`tools/test-check-components.sh`, `tools/check-layers.sh`, `tools/check-samples.sh`, `tools/check-motion.sh`,
`python3 tools/check-honk-gaps.py` and
`./gradlew -Pdoona.skipCore=true spotlessCheck :build-logic:test :app:lintDebug :icons:lintDebug :flags:lintDebug :app:testDebugUnitTest :flags:testDebugUnitTest :app:verifyRoborazziDebug`.
CI's `doona-release` job also builds the release APK and checks its hooks, size, notices and alignment.

In `android/tunbench`: `./gradlew spotlessCheck assembleDebug lint testDebugUnitTest`, then
`zipalign -c -P 16 4` on `app/build/outputs/apk/debug/app-debug.apk` and `llvm-readelf -lW` on
both `.so` files: every `LOAD` segment must be aligned to `0x4000`. The `Java_dev_tunbench_*`
dynamic symbols of `libhonkengine.so` must match the `external fun`s of `HonkEngine` and `Bench`
exactly; CI checks this in the same step. Lint and Kotlin compiler warnings are
errors. Fix a warning, or suppress it where it occurs and say why; there is no lint baseline file.
`spotlessApply` fixes most format findings.

In `android/scripts`: `uv run ruff check`, `uv run ruff format --check`, `uv run pytest`,
`uv run python check_limits.py --base-rev origin/main`, `shellcheck run.sh` and `shfmt -d run.sh`.

`check_limits.py` limits a file to 600 lines and a function to 80 lines (NLOC) and a cyclomatic
complexity of 15, in both apps and both crates, tests included. App source directories
must not be named `util`, `common`, `helper` or `misc`. `limits-ratchet.txt` lists the existing
violations by name, each with exactly its measured value: a change that shrinks the code lowers
the value to the new measurement, or deletes the line once the item is within the limit. CI
compares the ratchet with the base's (a pull request's target branch, or the branch as it was
before a push), so raising or adding an entry fails: that needs the maintainer's ruling, and the
pull request is then merged over the red check. When two branches change ratcheted code, the one
merged second measures again on the final base and updates the ratchet in its own pull request.

## Build invariants

- `crates/honk-android` is its own Cargo workspace root. Gradle runs cargo in that directory, so
  its `rust-toolchain.toml`, release profile (`opt-level = 3`, `codegen-units = 1`, `strip`;
  `lto = "fat"`, which applies because Gradle builds the `cdylib` alone with `cargo rustc --crate-type cdylib`), `Cargo.lock` and `.cargo/config.toml` (the 16 KiB page linker flag) all apply. Do not
  add a root workspace or move these files.
- `rust-toolchain.toml` pins the same compiler as honk. Change it together with honk.
- Do not run `cargo update` as a side effect. Change a dependency version in its own commit.
- `crates/honk-android/Cargo.toml` pins honk-netstack's Git repository and revision.

## Netstack bench

`android/scripts/build-netstack-bench.sh` builds honk-netstack's `tcp_bulk` example and `stack`
bench in a honk checkout. Set `HONK_DIR` to that checkout; the known-good revision is
Glassyiris/honk `5d0a900d` (`feat/android-bench`). The script copies the executables Cargo reports.

## Phone rules

- Do not run an engine comparison (`android/plans/compare*.json`, or any hev against honk run)
  without the maintainer's approval.
- When no phone test is running, leave `svc power stayon false` and the screen allowed to sleep.
  A step that sets `stayon` must restore it in a trap on EXIT, INT and TERM (`run.sh` never
  changes it). After any phone step, check that `settings get global stay_on_while_plugged_in` prints `0`.

## Docs and commits

- UI strings in en, zh-TW and zh-CN use the terms in
  [`android/doona-android/docs/glossary.md`](android/doona-android/docs/glossary.md): one word per
  concept and locale. A new string reuses a listed term before it coins one.
- `README.md` (English) and `README.zh-TW.md` change together.
- `doc/en` and `doc/zh` change together. `doc/zh` uses Simplified Chinese, as in honk.
- Commit subjects are English and conventional (`feat(android): ...`, `build: ...`). Commits,
  pull requests and docs carry no AI attribution.
