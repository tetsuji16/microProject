# microProject

**Plans, schedules, and progress — all in one view.**

**microProject** is a free, open-source desktop project planning application
for Windows, Linux, and macOS. It puts a task table and a Gantt chart side by
side, so you can build and update your plan while you see the WBS,
dependencies, resources, and progress on the same timeline.

**microProject** は、タスク表と Gantt チャートを並べて編集できる、無料・
オープンソースのデスクトップ計画アプリです（[日本語の説明](#日本語)）。

[Download the latest release](https://github.com/tetsuji16/microProject/releases/latest) ·
[Website and user guide](https://o-server.main.jp/micro-project/index-en.html) · [Secondary calendar display](docs/audit/issue-413-alternative-calendar.md) ·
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
- **MPP import and export (alpha)** — open a Microsoft Project file, edit it
  locally and choose **Save As → Microsoft Project MPP14**.
  Keep the original and save your working document as MPO.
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
| `.mpp` | MPP import and export are in alpha. Save As creates a new [MPP14 copy](docs/msp-exchange-format-inventory.md#mpp-write-feasibility). Dates, assignments and formatting may change. Resource IDs may be renumbered. Opening in Microsoft Project is unverified. |
| Project XML | Interchange format — open and save. |
| XLSX | Spreadsheet exchange — open and save within the supported range. Use MPO for CCPM settings, baselines, and buffer history. |
| MPX | Older Microsoft Project exchange format — open only. |
| `.pod` | Open legacy files (read only). Save them as `.mpo` after opening. |

An XLSX that exceeds microProject’s existing reader limits is not saved or used to replace an existing file. This is not a fixed Excel file-size or task-count limit. Use MPO for a full project save.

## Microsoft Project compatibility

microProject aims to work like the standalone **Microsoft Project desktop**
application: the same scheduling results, views, ribbon commands, keyboard and
mouse behavior, and files. Each behavior is checked against Microsoft's
published documentation, and the app is tested in English and Japanese at
several display scales on Windows.

**Where it stands (v0.1, November 2026):** the six compatibility release gates,
M0 to M5, have all passed for their defined scope. These gates cover the
coverage inventory, ribbon visuals, the offline desktop workflow, file
interoperability, the automation scope decision, and release acceptance. This
is a solid working baseline, **not full feature parity**: work continues on the
items listed below.

### What already works like Microsoft Project

| Area | Status |
|---|---|
| Scheduling | Finish-to-start, start-to-start, finish-to-finish, and start-to-finish links with lead and lag; working calendars and exceptions; constraints; baselines; resource assignments and leveling; Update Project; Split Task. |
| Views | Gantt Chart, Tracking Gantt, Task Sheet, Task Usage, Resource Sheet, Resource Usage, Resource Graph, Network Diagram, Calendar, Timeline, and Team Planner. |
| Ribbon | Core tabs, groups, and commands in Microsoft Project order, the contextual **Format** tab for each view, KeyTips for keyboard access, and a Quick Access Toolbar. |
| Editing | Undo/Redo, Microsoft Project shortcut keys, text styles, row heights for wrapped text, the Project Summary Task row, the Assignment Information dialog, and manual box positions in the Network Diagram. |
| Files | Opens `.mpp` files (tested with the Project 98 to Project 2010-and-later file families); opens MPX; opens and saves Project XML (MSPDI) and XLSX. |

### In progress

| Work | Issue |
|---|---|
| Task Form, Task Details Form, and Resource Form as split-view panes | [#1298](https://github.com/tetsuji16/microProject/issues/1298) |
| Drawings on the Gantt chart and the Drawing tools | [#1416](https://github.com/tetsuji16/microProject/issues/1416) |
| Per-column Wrap Text and its ribbon command | [#1287](https://github.com/tetsuji16/microProject/issues/1287) |
| Project Summary Task ribbon check box, saved per view | [#1285](https://github.com/tetsuji16/microProject/issues/1285) |
| Network Diagram multi-select and Align | [#1289](https://github.com/tetsuji16/microProject/issues/1289) |
| Split tasks with several work segments in MPP and XML exchange | [#1168](https://github.com/tetsuji16/microProject/issues/1168) |
| Reports, report tools, and Timeline formatting | [#942](https://github.com/tetsuji16/microProject/issues/942), [#366](https://github.com/tetsuji16/microProject/issues/366) |
| Remaining ribbon tool tabs (reports, agile boards) | [#1180](https://github.com/tetsuji16/microProject/issues/1180) |

### Out of scope

- Project Server, Project Web App, Project Online, Microsoft Planner, and other
  cloud sign-in or synchronization.
- VBA/macros, COM, VSTO, and Microsoft Office add-ins.

Local files, linked/master projects, shared resources, offline collaboration,
and microProject's own automation and extensions remain in scope. Details: the
[compatibility goal](docs/msp-compatibility-goal.md), the
[roadmap](docs/msp-compatibility-roadmap.md), the
[ribbon command inventory](docs/MSP_STANDARD_COMMAND_INVENTORY.md), and the
[file format inventory](docs/msp-exchange-format-inventory.md).

## Build from source

For the optional local, read-only MCP server, see the [English/Japanese setup guide](docs/mcp-stdio.md).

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

The Gradle build has eleven production modules, listed authoritatively in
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
| `modules/microproject_ccpm` | CCPM buffer measurements |
| `modules/microproject_gantt_geometry` | Milestone selection and link bounds |
| `modules/microproject_task_commands` | Task paste eligibility and refusal reasons |
| `modules/microproject_contracts` | Immutable Gantt drawing, CCPM field IDs and task edit results |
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
- **使い方**: [紹介ページと使い方ガイド](https://o-server.main.jp/micro-project/) · [和暦・イスラム暦などの併記設定](docs/audit/issue-413-alternative-calendar.md)
- **ファイル形式**: `.mpo`（MPO）がネイティブ形式で、標準の保存形式です。
- **MPP読み書き（α版）｜受け取ったMPPを編集し、別のMPPに書き出す**
  「名前を付けて保存」で「Microsoft Project MPP14」を選び、新しいファイル名を指定します。
  元のMPPは上書きしません。作業中の文書は別途MPOで保存してください。
  日程・割り当て・書式が変わる場合があります。リソース ID は振り直されることがあります。Microsoft Projectでの再読込は未検証です。
  [確認済みの範囲と制限](docs/msp-exchange-format-inventory.md#mpp-write-feasibility)
- MPX は読み込みに対応しています。
  Project XML と XLSX は読み書きに対応しています。XLSXで読込上限に達する場合は既存ファイルを上書きしません。Excel一律の容量制限やタスク数上限とは別です。
  CCPM固有の設定・基準線・バッファ履歴を含む文書の完全保存には `.mpo` を使ってください。`.pod` は旧形式の読み込みのみ対応です。
- **開発状況**: 公開仕様と独自のテストデータにもとづくクリーンルーム実装で
  開発しています。

### Microsoft Project との互換性

スタンドアロンの Microsoft Project デスクトップ版と同じように使えることを目標に、
スケジューリングの結果、ビュー、リボンのコマンド、キーボードとマウスの操作、
ファイルを整えています。動作は Microsoft が公開している仕様と照らし合わせて
確かめ、Windows で日本語と英語、複数の表示倍率で試験しています。

**現状（v0.1、2026 年 11 月）**: 互換性のリリース判定（M0〜M5）は、決めた範囲で
すべて通過しました。完全な互換ではなく、次の作業を続けています。

- **できること**: FS・SS・FF・SF の依存関係とラグ、稼働日カレンダー、制約、
  ベースライン、リソースの平準化、プロジェクトの更新、タスクの分割。Gantt チャート、
  ガント（進捗管理）、タスク配分状況、リソース シート、リソース配分状況、リソース
  グラフ、ネットワーク図、カレンダー、タイムライン、チームプランナー。
  Microsoft Project と同じ順序のタブ・グループ・コマンド、ビューごとの
  「書式」タブ、KeyTips、クイック アクセス ツール バー。`.mpp` を開く（Project 98
  から 2010 以降のファイル形式で試験）、MPX を開く、Project XML・XLSX を開いて保存する。
- **進めている作業**: タスク フォームとリソース フォーム（[#1298](https://github.com/tetsuji16/microProject/issues/1298)）、
  Gantt の図形描画（[#1416](https://github.com/tetsuji16/microProject/issues/1416)）、
  列ごとの折り返し（[#1287](https://github.com/tetsuji16/microProject/issues/1287)）、
  ネットワーク図の整列（[#1289](https://github.com/tetsuji16/microProject/issues/1289)）、
  複数区間に分割したタスクの MPP・XML 交換（[#1168](https://github.com/tetsuji16/microProject/issues/1168)）、
  レポートとタイムラインの書式（[#942](https://github.com/tetsuji16/microProject/issues/942)、[#366](https://github.com/tetsuji16/microProject/issues/366)）、
  残りのリボンのツール タブ（[#1180](https://github.com/tetsuji16/microProject/issues/1180)）。
- **対象外**: Project Server・PWA・Project Online・Microsoft
  Planner のクラウド連携、VBA／マクロ、COM、VSTO、Office アドイン。

### microProject を支援する

microProject は個人で開発している、無料のオープンソース ソフトウェアです。
アプリに広告はなく、アカウント登録も不要で、誰でも自由に使えます。

[GitHub Sponsors](https://github.com/sponsors/tetsuji16) での支援は、開発の
時間と、品質を守るための検証環境に充てます。月 1 回のコーヒー 1 杯分からでも、
継続して開発を続ける大きな力になります。

金銭以外の応援も歓迎します。GitHub での ⭐ Star、
[不具合の報告や要望](https://github.com/tetsuji16/microProject/issues)、
使ってみた感想の共有も、開発の大きな助けになります。
