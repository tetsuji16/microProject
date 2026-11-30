# microProject

**Plans, schedules, and progress — all in one view.**

**microProject** is a free, open-source desktop project planning application
for Windows, Linux, and macOS. It puts a task table and a Gantt chart side by
side, so you can build and update your plan while you see the WBS,
dependencies, resources, and progress on the same timeline.

**microProject** は、タスク表と Gantt チャートを並べて編集できる、無料・
オープンソースのデスクトップ計画アプリです（[日本語の説明](#日本語)）。

[Download the latest release](https://github.com/tetsuji16/microProject/releases/latest) ·
[Website and user guide](https://o-server.main.jp/micro-project/index-en.html) ·
[Compatibility roadmap](docs/msp-compatibility-roadmap.md) ·
[Sponsor on GitHub](https://github.com/sponsors/tetsuji16)

Free (MIT License) · Java runtime included · No account needed

![microProject showing a commercial building project: the task table on the left and the Gantt chart on the right](docs/images/site-gantt-en.png)

*A commercial building project: the WBS task outline on the left, and linked
tasks, milestones, and parallel work streams on the shared Gantt timeline on
the right.*

## Features

- **Task table and Gantt, always in sync** — edit the WBS outline in the table
  and see dates, links, milestones, and progress on the Gantt chart instantly,
  with no switching views.
- **Automatic scheduling** — dependencies, working calendars, constraints,
  baselines, and resource assignments drive automatic rescheduling.
- **Critical Chain (CCPM)** — preview and apply resource-aware leveling, then
  follow the critical-chain network and project and feeding buffer consumption
  as the project moves.
- **Feels like Office** — a Microsoft 365-style ribbon, Microsoft Project
  shortcut keys, Undo/Redo, printing, and PDF output.
- **Open file formats** — the native `.mpo` format, opening Microsoft Project
  `.mpp` and MPX files, and exchange through Project XML and XLSX.
- **Ready to run** — every package bundles the Java runtime; no separate Java
  installation is needed.

## Critical Chain: see delays as buffer, not surprises

Check the critical chain on a network diagram and follow project buffer
consumption on a chart, so you know where to act first.

| Critical chain network | Buffer status chart |
|---|---|
| ![Critical chain network diagram](docs/images/site-ccpm-network-en.png) | ![Buffer status chart with safe, caution, and action zones](docs/images/site-ccpm-buffer-en.png) |
| The task flow that really sets the finish date, with resource limits considered. | Progress versus buffer consumption in safe, caution, and action zones. |

## Download

| Platform | Package | Link |
|---|---|---|
| Windows | MSI installer (recommended) | [microProject-latest.msi](https://github.com/tetsuji16/microProject/releases/latest/download/microProject-latest.msi) |
| Windows | Portable ZIP — unzip and run `microProject.exe` | [microProject-latest-app-image.zip](https://github.com/tetsuji16/microProject/releases/latest/download/microProject-latest-app-image.zip) |
| Linux x64 | App-image ZIP (published with major updates) | [Releases](https://github.com/tetsuji16/microProject/releases) |
| macOS Apple Silicon | App-image ZIP (published with major updates) | [Releases](https://github.com/tetsuji16/microProject/releases) |

Windows is the reference platform. Linux and macOS packages are built from the
same source, and platform-specific behavior is verified separately. The
[website](https://o-server.main.jp/micro-project/index-en.html) always points at the
newest stable package for each platform.

## Support microProject

microProject is free, open-source software built by an independent developer.
There are no ads in the app and no account is needed — anyone can use it.

Sponsorship through [GitHub Sponsors](https://github.com/sponsors/tetsuji16)
pays for development time and the test infrastructure that keeps quality high.
Even the price of a coffee a month makes steady progress possible. Your support
goes to:

1. **Wider Microsoft Project compatibility** — views, commands, and file
   support, one step at a time.
2. **Stability and quality** — automated tests on three platforms and real GUI
   checks.
3. **Better Linux and macOS builds** — packages you can rely on beyond Windows.
4. **Docs and translations** — more guides and samples, in more languages.

Other help is welcome too: a ⭐ star on GitHub,
[bug reports and feature requests](https://github.com/tetsuji16/microProject/issues),
or simply telling others how you use it.

## File formats

| Format | Role |
|---|---|
| `.mpo` (MPO) | Native format and default save format. Newer releases keep reading files from earlier supported releases. |
| `.mpp` | Microsoft Project files — open only. Saving as MPP is out of scope; save as `.mpo` instead. |
| Project XML, XLSX | Interchange formats — open and save. |
| MPX | Older Microsoft Project exchange format — open only. |
| `.pod` | Open and save. CCPM settings are not stored, so use `.mpo` when you use CCPM. |

## Microsoft Project compatibility

microProject's goal is compatibility with the standalone **Microsoft Project
desktop** application: scheduling semantics, views, commands, keyboard and
mouse interaction, and project files. **That goal is not yet achieved**; the
milestones below are tracked publicly.

| Gate | Scope | Status |
|---|---|---|
| M0 | Target and complete coverage inventory | Open — [#792](https://github.com/tetsuji16/microProject/issues/792) |
| M1 | Current Office-style ribbon visuals | Open — [#793](https://github.com/tetsuji16/microProject/issues/793) |
| M2 | Offline desktop workflow parity | Open — [#794](https://github.com/tetsuji16/microProject/issues/794) |
| M3 | MPP reading and other file interoperability (MPP writing out of scope) | Open — [#796](https://github.com/tetsuji16/microProject/issues/796) |
| M4 | Microsoft Project-specific automation and extensions | Excluded by product scope — [#797](https://github.com/tetsuji16/microProject/issues/797) |
| M5 | Release compatibility acceptance | Open — [#795](https://github.com/tetsuji16/microProject/issues/795) |

Out of scope: Project Server, Project Web App, Project Online, Microsoft
Planner and other cloud sign-in or synchronization; VBA/macros, COM, VSTO, and
Microsoft Office add-ins. Local files, linked/master projects, shared
resources, offline collaboration, and microProject's own automation and
extensions remain in scope. See the [compatibility goal](docs/msp-compatibility-goal.md),
the [roadmap](docs/msp-compatibility-roadmap.md), and the
[ribbon command inventory](docs/MSP_STANDARD_COMMAND_INVENTORY.md).

## Build from source

Requirements:

- Windows, Linux, or macOS with a full JDK **25 or newer** that includes
  `jpackage`. Every module compiles with `--release 25`. If `JAVA_HOME` is not
  set, the Windows release tasks fall back to `C:\Program Files\Java\jdk-25`.
- The checked-in Gradle Wrapper (no separate Gradle install).
- WiX Toolset on `PATH` for the Windows MSI. A per-user WiX install under
  `%LOCALAPPDATA%\Programs\WiX Toolset v7.0\bin` is picked up automatically.

```powershell
.\gradlew.bat build          # compile and test all modules
.\gradlew.bat stageAppDist   # create the runnable desktop layout
.\scripts\run_microproject_clean.bat   # clean build and launch on Windows
```

The runnable layout is `modules\microproject_ui\build\install\microproject_ui`.
For manual UI checks always use a freshly generated layout, never an older
`build/install` copy; see [docs/build-and-run.md](docs/build-and-run.md).

Packaging tasks (outputs go to `build\releases\v<version>\`):

| Task | Output |
|---|---|
| `packageWindowsMsi` | Windows MSI with English and Japanese installer UI |
| `packageWindowsExe` | Windows self-contained EXE installer |
| `packageWindowsAppImage` / `packageWindowsZip` | Portable app-image and ZIP |

Platform packages must be built on their target OS. Public binaries are
GitHub Release assets; `docs/downloads/` is local scratch space and is never
committed.

## Repository layout

The Gradle build has eight production modules, listed authoritatively in
[`settings.gradle.kts`](settings.gradle.kts). Module and JAR identifiers use the
lower-case `microproject` spelling; see the
[naming policy](docs/architecture/naming-policy.md).

| Path | Contents |
|---|---|
| `modules/microproject_core` | Scheduling engine, data model, collaboration logic, configuration |
| `modules/microproject_application` | Open/save workflows, file policies, document coordination |
| `modules/microproject_ui` | Swing UI, spreadsheet and Gantt views, menus, startup |
| `modules/microproject_exchange` | MPO, MPP, XML, XLSX, and other import/export |
| `modules/microproject_reports` | Reports and templates |
| `modules/microproject_ribbon` | Reusable Swing ribbon API and extension SPI |
| `modules/microproject_contrib` | Bundled third-party compatibility code |
| `packaging` | Icons, licenses, file associations, installer resources |
| `samples` | Sample projects for screenshots and manual checks |
| `website` | Source of the [website](https://o-server.main.jp/micro-project/) |

The reports and exchange modules must not depend on the desktop UI or the
application workflow; `.\gradlew.bat verifyIndependentBoundaries` enforces this.
CI builds and tests on Linux, Windows, and macOS with Temurin JDK 25
([build.yml](.github/workflows/build.yml)), and
Windows GUI acceptance runs in [gui-acceptance.yml](.github/workflows/gui-acceptance.yml).

## Contributing and releases

- Contributor and agent rules: [AGENTS.md](AGENTS.md)
- Regression matrix: [TEST_PLAN.md](TEST_PLAN.md) and the
  [GUI quality gate](docs/gui-quality-gate.md)
- Stable release procedure: [docs/releasing.md](docs/releasing.md);
  prerelease route: [docs/trial-release-plan.md](docs/trial-release-plan.md)
- Website publishing: [docs/site-publishing.md](docs/site-publishing.md)

The release workflow packages the Windows MSI and portable ZIP for every stable
release, and Linux x64 and macOS Apple Silicon ZIPs for major updates. A stable
release requires the full GUI gate. Beta releases are prereleases and never
replace the stable `latest` assets. Release assets contain only these packages;
GitHub shows each asset's SHA-256 digest. Update by installing a newer package.

## Development status

microProject is built as a clean-room implementation from published
specifications and original test data. That work is still in progress, so
internal boundaries may change.

## License

microProject is released under the MIT License. License texts and third-party
notices are kept in [`packaging/licenses`](packaging/licenses) and ship with
every package. New and moved source files carry the MIT header
`Copyright (c) 2026 microProject`. Microsoft Project is a trademark of
Microsoft Corporation.

## 日本語

**計画も日程も進捗も、ひとつの画面で。**

microProject は、タスク表と Gantt チャートを並べて編集できる、無料・オープン
ソースのデスクトップアプリです。WBS、依存関係、リソース、進捗を同じタイム
ラインで確かめながら、計画を立てて更新できます。

無料（MIT ライセンス）· Java ランタイム同梱 · アカウント登録不要

![microProject で商業ビル建設の計画を表示した画面。左にタスク表、右に Gantt チャート](docs/images/site-gantt-ja.png)

### 主な機能

- **タスク表と Gantt が常に同期** — WBS のアウトラインを表で編集すると、日程、
  リンク、マイルストーン、進捗がすぐ Gantt に反映されます。
- **自動スケジューリング** — 依存関係、稼働日カレンダー、制約、ベースライン、
  リソースの割り当てをもとに、日程を自動で計算し直します。
- **CCPM（クリティカルチェーン）** — リソースの競合を考えた平準化をプレビュー
  してから適用し、ネットワーク図とバッファの消費を追跡できます。
- **Office と同じ操作感** — Microsoft 365 風のリボン、Microsoft Project と同じ
  ショートカット、元に戻す／やり直し、印刷と PDF 出力に対応しています。

| クリティカルチェーン ネットワーク | バッファ状況グラフ |
|---|---|
| ![クリティカルチェーンのネットワーク図](docs/images/site-ccpm-network-ja.png) | ![安全・注意・対策が必要の 3 段階で示したバッファ状況グラフ](docs/images/site-ccpm-buffer-ja.png) |
| 資源の制約まで考えた、本当に終了日を決めているタスクの流れ。 | 進捗率とバッファ消費率を、安全・注意・対策が必要の 3 段階で表示。 |

### ダウンロードと使い方

- **ダウンロード**: [最新リリース](https://github.com/tetsuji16/microProject/releases/latest)
  （Windows MSI / ポータブル ZIP。Linux x64・macOS Apple Silicon は大きな更新時に提供）。
  どの配布物も Java ランタイムを同梱しているので、ダウンロードしたらすぐ使えます。
- **使い方**: [紹介ページと使い方ガイド](https://o-server.main.jp/micro-project/)
- **ファイル形式**: `.mpo`（MPO）がネイティブ形式で、標準の保存形式です。
  Microsoft Project の `.mpp` と MPX は開くのみ対応です（MPP での保存は対象外）。
  Project XML と XLSX は開いて保存できます。`.pod` は開いて保存できますが、
  CCPM の設定は保存されないため、CCPM を使う場合は `.mpo` で保存してください。
- **互換性**: スタンドアロンの Microsoft Project デスクトップ版との互換を目標に
  していますが、まだ完全な互換は達成していません。Project Server、PWA、
  Project Online、Microsoft Planner のクラウド連携と、VBA／マクロ、COM、VSTO、
  Office アドインは対象外です。
- **開発状況**: 公開仕様と独自のテストデータにもとづくクリーンルーム実装で
  開発しています。

### microProject を支援する

microProject は個人で開発している、無料のオープンソース ソフトウェアです。
アプリに広告はなく、アカウント登録も不要で、誰でも自由に使えます。

[GitHub Sponsors](https://github.com/sponsors/tetsuji16) での支援は、開発の
時間と、品質を守るための検証環境に充てます。月 1 回のコーヒー 1 杯分からでも、
継続して開発を続ける大きな力になります。

金銭以外の応援も歓迎します。GitHub での ⭐ Star、
[不具合の報告や要望](https://github.com/tetsuji16/microProject/issues)、
使ってみた感想の共有も、開発の大きな助けになります。
