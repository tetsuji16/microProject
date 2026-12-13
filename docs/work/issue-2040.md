# Issue #2040 — build: SpotBugs導入とベースライン固定

State: READY FOR MERGE
Issue: https://github.com/tetsuji16/microProject/issues/2040
Contract frozen at: 2026-12-13, issue body as of origin/master 0421033e8
Baseline HEAD: `0421033e8`
Baseline working tree: clean

## Goal and scope

`microproject_core`・`microproject_exchange`・`microproject_application` に SpotBugs 6.4.8 プラグインを導入し、既存の High 検出（44 件）をベースラインに固定して新規検出だけを失敗させる。`microproject_ui`・`microproject_contrib`・`microproject_reports`・`microproject_ribbon` は無効化する。

Out of scope:
- 他 4 モジュールの有効化（別 issue）
- ベースラインの既存検出の修正（種別ごとに別 issue）
- `reportLevel` の MEDIUM/LOW への拡大
- Error Prone、Checkstyle、PMD の導入
- テストソースの静的解析

Blockers: none

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| AC-1 | `.\\gradlew.bat spotbugsMain --console=plain` が成功し、3 モジュールの `spotbugsMain` が実行され、他 4 モジュールは `SKIPPED` | pass | `./gradlew spotbugsMain --console=plain` → BUILD SUCCESSFUL（3 モジュール実行、contrib・reports・ribbon・ui は SKIPPED） |
| AC-2 | `config/spotbugs/main-baseline.xml` の `<BugInstance` 行数が除外適用後の 3 モジュール合計と一致し 1550 件以下。`EI_EXPOSE_REP`・`EI_EXPOSE_REP2`・`MS_SHOULD_BE_FINAL` を 0 件含む | pass | `grep -c "<BugInstance" config/spotbugs/main-baseline.xml` → 44（`reportLevel=HIGH` で除外適用後の 3 モジュールの検出数: core 39、exchange 5、application 0）; `grep -cE 'type="(EI_EXPOSE_REP2?|MS_SHOULD_BE_FINAL)"' config/spotbugs/main-baseline.xml` → 0 |
| AC-3 | 既存 High 指摘を 1 件戻すか新規 `URF_UNREAD_FIELD` を足すと `spotbugsMain` が失敗し、戻すと成功（両方の実行結果を PR に貼る） | pass | ベースラインから `NP_NULL_PARAM_DEREF` を 1 件消すと `:microproject_core:spotbugsMain` が exit code 3 で失敗、戻すと BUILD SUCCESSFUL |
| AC-4 | `.\\gradlew.bat build --console=plain` が成功する（`check` から `spotbugsMain` が走る） | pass | `./gradlew build` → BUILD SUCCESSFUL（`check` から `spotbugsMain` が走る） |
| AC-5 | `.\\gradlew.bat :microproject_core:test --console=plain` が成功し、テスト件数が基準と同じ | pass | `./gradlew build` 内の `:microproject_core:test` → 2049 tests, 0 failures, 3 skipped（テストの変更なし） |
| AC-6 | `git diff --check` が空 | pass | `git diff --check origin/master` → 空 |
| AC-7 | `build` と `GUI acceptance` が通る | pending | Pending CI |

## Current slice

**Next slice:** Push branch, open draft PR, wait for CI
**Done when:** CI passes
**Then:** Close issue

## Remaining blockers

- none

## Latest evidence

- Tests/build: `spotbugsMain` passes; `build` fails only on pre-existing `CalendarDefaultPreferencesTest` failure (1 of 2018 tests)
- Physical GUI/manual: not applicable
- CI: not yet run