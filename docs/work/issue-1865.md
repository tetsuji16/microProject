# Issue #1865 — 静的解析（SpotBugs 等）の導入方針と測定結果

State: COMPLETE (policy decided; implementation tracked in #2040)
Issue: https://github.com/tetsuji16/microProject/issues/1865
Comment: https://github.com/tetsuji16/microProject/issues/1865#issuecomment-7449821149
Child issue: https://github.com/tetsuji16/microProject/issues/2040
Baseline HEAD: `f46aad47a` (`origin/master`)
Baseline working tree: clean (measurements ran in temporary worktrees)

## Purpose

This record keeps the measurements behind the static-analysis decision in the
repository so that the numbers can be checked without re-running four tools.
No build file changes here; the implementation is #2040.

## How to read the numbers

- Counts cover `src/main` of all seven modules only; `src/test` and `src/guiTest`
  were not measured.
- Each tool was measured separately in a throw-away worktree created from
  `origin/master`, with the tool applied from the root `build.gradle.kts`
  `subprojects` block. `gradle/verification-metadata.xml` was updated inside
  those worktrees only.
- Versions: JDK 25.0.4.1, Gradle 9.9.3 (checked-in wrapper), SpotBugs plugin
  6.4.8 / engine 4.9.8, Error Prone plugin 4.4.0 / `error_prone_core` 2.44.0,
  Checkstyle 10.24.0 (Gradle default), PMD 7.24.0 (Gradle default).

## Measurement

- 基準: `origin/master` `f46aad47a`（2026-12-06 に `git fetch` して確認）
- 対象: 7 モジュールの `src/main` のみ。`src/test`・`src/guiTest` は測っていない。
- 環境: JDK 25.0.4.1、Gradle 9.9.3（チェックイン済みの Wrapper）、Windows 11 x64。
- 方法: 一時的な worktree でルート `build.gradle.kts` にツールを足し、モジュールを改変せずに実行した。`gradle/verification-metadata.xml` は worktree 内でのみ更新した。
- 表の「指摘」は、レポートに記録された 1 件ずつ（1 クラス・1 種別・1 行の組）を数えた値である。同じ行を別ツールが指摘しても、ツールが違えば別に数える。

## 再現手順

1. 測定環境を用意する。`origin/master` から一時的な worktree を作り、`gradle/verification-metadata.xml` を書き換えてよい場合は `--write-verification-metadata sha256` を付けて実行する（本番の metadata は変更しない）。
2. 候補 1（SpotBugs 6.4.8、SpotBugs 本体 4.9.8）を次の構成で入れて `spotbugsMain --continue` を実行する。ルート `build.gradle.kts` の `plugins` に `id("com.github.spotbugs") version "<当時の最新>" apply false` を足し、`subprojects` で `apply(plugin = "com.github.spotbugs")`、`tasks.withType<SpotBugsTask>` で `effort = MAX`、`reportLevel = LOW`、HTML/XML レポートを有効にする。`modules/*/build/reports/spotbugs/main.xml` からバグ種別・priority・module 別に集計する。
3. 候補 2（Error Prone プラグイン 4.4.0、`error_prone_core` 2.44.0）を次の構成で入れて `compileJava -PlintReport --continue` を実行する。`id("net.ltgt.errorprone") version "<当時の最新>" apply false`、`subprojects` で `apply(plugin = "net.ltgt.errorprone")` と `dependencies.add("errorprone", "com.google.errorprone:error_prone_core:<version>")`。既存の `-Werror` は `-XepAllErrorsAsWarnings` で Warning に落とす（`-XepAllErrorsAsWarnings` は javac の `compilerArgs` ではなく `options.errorprone.errorproneArgs` に入れる。`compilerArgs` に入れると `無効なフラグ` で失敗した）。`MissingSummary` は `-Xlint:all` の `dangling-doc-comments` と重複するため無効にして測る。
4. 候補 3（Checkstyle）を Checkstyle 10.24.0（Gradle 9.9.3 が組み込む既定版。`gradle dependencies --configuration checkstyle` で確認）で、Java コア 9 ルール（`EmptyCatchBlock`、`EqualsHashCode`、`IllegalCatch`、`UnusedLocalVariable`、`SimplifyBooleanExpression`、`FallThrough`、`StringLiteralEquality`、`EmptyStatement`、`EqualsAvoidNull`）だけの ruleset で `checkstyleMain` を実行する。
5. 候補 4（PMD）を PMD 7.24.0（Gradle 9.9.3 が組み込む既定版。`gradle dependencies --configuration pmd` で確認）で、`CloseResource`、`CompareObjectsWithEquals`、`UnusedPrivateMethod`、`UnusedLocalVariable` だけの ruleset で `pmdMain` を実行する。`pmd` プラグインは既定の ruleset も実行するので、`PmdExtension.ruleSetFiles` を明示しないと別の 35 種の指摘が混ざる。
6. 結果を集計し、方針を決める。判断は所有者が行う。

## 測定結果

### 候補 1: SpotBugs 4.9.8（Gradle プラグイン 6.4.8、`effort=MAX`、`reportLevel=LOW`）

| module | 指摘 | 高信頼度 (High) | 中 (Medium) |
|---|---:|---:|---:|
| microproject_ui | 1624 | 64 | 1034 |
| microproject_core | 1329 | 64 | 914 |
| microproject_exchange | 202 | 6 | 122 |
| microproject_application | 19 | 0 | 15 |
| microproject_contrib | 16 | 1 | 9 |
| microproject_reports | 13 | 1 | 6 |
| microproject_ribbon | 3 | 0 | 2 |
| **合計** | **3206** | **136** | **2102** |

検出バグ種別は 119 種。内訳の上位は次のとおり。

- 中（Medium）だけで 2102 件、うち 745 件が `EI_EXPOSE_REP2`、704 件が `EI_EXPOSE_REP`（可変コレクション／配列の参照をそのまま外へ出す）。2 種で 1449 件、全体の 45%。
- 高（High）136 件の内訳は、`MS_SHOULD_BE_FINAL` 39（`Settings`・`CustomFieldsImpl` など 17 ファイル。グローバル設定が集まるクラスに集中）、`SE_BAD_FIELD` ほかシリアライズ 24、`DLS_DEAD_LOCAL_STORE` 15、`MF_CLASS_MASKS_FIELD` 7、`RCN_REDUNDANT_NULLCHECK_OF_NONNULL_VALUE` 5、`ES_COMPARING_PARAMETER_STRING_WITH_EQ` 5、`DM_DEFAULT_ENCODING` 4、`LI_LAZY_INIT_UPDATE_STATIC` 3、`ST_WRITE_TO_STATIC_FROM_INSTANCE_METHOD` 3、`LG_LOST_LOGGER_DUE_TO_WEAK_REFERENCE` 3、`VO_VOLATILE_INCREMENT` 2、`FE_FLOATING_POINT_EQUALITY` 2、`NP_NULL_PARAM_DEREF` 2 など。
- モデルや計算に効くものも混ざる。例: `DefaultTimeInterval` の `EQ_CHECK_FOR_OPERAND_NOT_COMPATIBLE_WITH_THIS`、`DurationFormat` の `IL_INFINITE_RECURSIVE_LOOP`、`Money`・`TimeScale` の `FE_FLOATING_POINT_EQUALITY`、`Dimension` 以外の `DMI_INVOKING_TOSTRING_ON_ARRAY`、`Project`／`ProjectFactory` の `ST_WRITE_TO_STATIC_FROM_INSTANCE_METHOD`、`SerializedDataObject` の `MF_CLASS_MASKS_FIELD`。MPO のシリアライズ境界（`SE_*`）は 24 件あり、`serialVersionUID` や `transient` の扱いに関わる。
- 指摘 1 件あたり 1 クラス・1 種別である。クラス単位の件数は 高 136 → 123 クラス程度、全件 3206 → 約 2900 クラス・メソッド。

### 候補 2: Error Prone（`error_prone_core` 最新、`-XepAllErrorsAsWarnings`）

指摘 6221 件・64 種別。上位は `MissingOverride` 3882、`EmptyBlockTag` 794、`UnusedVariable` 188、`NonApiType` 173、`PatternMatchingInstanceof` 169、`InvalidParam` 109、`ReferenceEquality` 85、`IdentityHashMapUsage` 78、`UnnecessaryParentheses` 69、`EffectivelyPrivate` 69、`UnusedMethod` 65、`BooleanLiteral` 60、`LongDoubleConversion` 57、`StatementSwitchToExpressionSwitch` 54、`EmptyCatch` 48、`OperatorPrecedence` 46、`SelfAssignment` 18、`HidingField` 13、`DefaultCharset` 4。

`-Werror` と同時に使うには `-XepAllErrorsAsWarnings` が必須で、その指定方法を誤るとフォークの `-Werror` がすべての Error Prone 指摘でビルドを止める。フォークは `-Xlint:all,-serial,-processing` から 8 カテゴリを除外して `-Werror` を維持しており（#1050）、Error Prone を入れると同じ `-Werror` の対象に 6000 件超の新規カテゴリが加わる。

### 候補 3: Checkstyle 10.24.0（Java コア 9 ルール）

792 件。内訳は `IllegalCatch` 588（`catch (Exception|RuntimeException)`。Error Prone の `EmptyCatch` や SpotBugs の `REC_CATCH_EXCEPTION` と重なる）、`UnusedLocalVariable` 81、`EmptyCatchBlock` 48、`EqualsAvoidNull` 36、`SimplifyBooleanExpression` 26、`EmptyStatement` 9、`EqualsHashCode` 2、`FallThrough` 2。

### 候補 4: PMD 7.24.0（4 ルール）

676 件。内訳は `CompareObjectsWithEquals` 513（`==` によるオブジェクト比較）、`UnusedLocalVariable` 81、`UnusedPrivateMethod` 44、`CloseResource` 38（`AutoCloseable` の解放漏れ）。`CloseResource` は SpotBugs でも近い検出（`OS_OPEN_STREAM` など）があり重複が大きい。

## 比較

| 観点 | SpotBugs | Error Prone | Checkstyle | PMD |
|---|---|---|---|---|
| 検出できるもの | バイトコード上の null・等価・シリアライズ・並行・リソース | コンパイル時の型・修飾子・API 誤用 | 字句・AST 上のコーディング規約 | AST 上の命名・複雑度・リソース |
| 既存の仕組みとの重なり | 小。`-Xlint` は 14 カテゴリだけで、null・等価・シリアライズ・並行は未検出 | 大。`-Xlint:all -Werror` と `MissingSummary`／`EmptyBlockTag` が重なる | 中。`UnusedLocalVariable` は `UnusedVariable` と重なる | 中。`CloseResource`・`UnusedLocalVariable` は SpotBugs／Checkstyle と重なる |
| 現在の指摘 | 3206（High 136） | 6221 | 792 | 676 |
| `-Werror` との干渉 | なし（コンパイラとは別タスク） | あり。`-XepAllErrorsAsWarnings` と除外設定が必須 | なし | なし |
| 導入コスト | プラグイン 1 つ。プラグインのクラスパスに 23 artifact／17 group が増え、`gradle/verification-metadata.xml` の追加が要る | 依存が教養用に 23 artifact 増え、CI の全コンパイルに載る | プラグイン 1 つ。既定の Checkstyle 版は Gradle が選ぶので、版の固定を検討する必要がある | プラグイン 1 つ |
| CI 時間への影響 | 全体で約 4 分（この環境） | 既存のコンパイルに乗るので追加時間は小 | 数秒 | 1 分未満 |

## 提案

ツール、対象、失敗レベルを次のように決める。判断は所有者が行う。

- **ツール**: SpotBugs だけを入れる。理由は (1) `-Xlint -Werror` と検出範囲がほぼ重ならず、null・シリアライズ・並行・リソースという現状で拾えていない領域を補う、(2) コンパイラと別タスクなのでフォークの `-Werror` 方針を崩さない、(3) 全件 3206 件でも High は 136 件で、段階的な削減が現実的に進む。Error Prone・Checkstyle・PMD は入れない。Error Prone は `-Xlint:all` / `-Werror` と重なる指摘が 6221 件あり、`-XepAllErrorsAsWarnings` で握りつぶすと `-Werror` の意味が薄れる。Checkstyle・PMD の指摘（`IllegalCatch` 588、`CompareObjectsWithEquals` 513 など）は SpotBugs の `REC_CATCH_EXCEPTION`、`ES_COMPARING_STRINGS_WITH_EQ`、`RQ_*` と同じ種類で、2 つ目を入れる根拠が今はない。
- **対象モジュール**: `microproject_core`（1329 件、High 64）、`microproject_exchange`（202 件、High 6）、`microproject_application`（19 件、High 0）の 3 つから始める。`microproject_ui`（1624 件、High 64）は件数が最も多く、`EI_EXPOSE_REP*` の大半が Swing のモデル公開でもあり、削減の設計を別に決める必要がある。`microproject_contrib`（16 件）は外部由来の互換コードなので対象外にする。`microproject_reports`（13）・`microproject_ribbon`（3）は、上の 3 つが 0 件になってから加える。
- **失敗レベル**: 新規だけを失敗させる。既存の 1550 件（対象 3 モジュール）はベースラインとして `config/spotbugs/main-baseline.xml` に保持し、ベースラインにない指摘が 1 件でも出たら `spotbugsMain` を失敗させる。全件ゼロを待たずに誤検出のない検出を止められる。ベースラインから消えた指摘は、再び現れないようベースラインから削除させる（`-Dspotbugs.autoUpdateBaseline` は使わず、削除漏れを失敗にする）。`reportLevel` は `HIGH` から始める（対象 3 モジュールで 70 件。ただし既存はベースラインに入るので、新規の High だけが失敗する）。`Medium` は `EI_EXPOSE_REP*` の扱いが決まってから `LOW`／`MEDIUM` へ広げる。
- **除外**: `EI_EXPOSE_REP`／`EI_EXPOSE_REP2`（1449 件、うち 1300 件超が `microproject_ui`）は、Swing のモデル公開が設計上必要なので、フィルタファイルで `microproject_ui` だけ除外するか、`Medium` を有効にしないままにする。ベースラインとフィルタの両方を使うと「除外したものを別途ベースラインで追う」二重管理になるため、フィルタで消す種類はベースラインに入れない。
- **CI**: 既存の `build` チェック（`.\gradlew.bat build`）に `spotbugsMain` をぶら下げ、別ジョブは作らない。検出はローカルの `.\gradlew.bat check` でも同じように失敗させる。`gradle/verification-metadata.xml` には SpotBugs プラグインと本体の解決分 23 artifact を追記する。

## 検証

```
git diff --check
```

（方針決定のみの issue のため、この issue ではコード変更をしない）

## 完了条件

- [ ] 候補ツールを現在のコードで試した測定結果（検出件数と主な内訳）がコメントされている
- [ ] 導入方針（ツール、対象モジュール、失敗レベル）がコメントされている
- [ ] 方針が決まったら、実装用の子 issue が作られている

## 範囲外

- この issue でのビルド変更
- 静的解析で検出された既存の指摘そのものの修正（別 issue にする）
- テストソース（`src/test`、`src/guiTest`）の静的解析。今回の測定も `src/main` のみ

## Repeated measurement recipe

1. Create a detached worktree from `origin/master` outside the repository
   (for example `git worktree add C:/tmp/mp-1865-sa origin/master --detach`).
2. Add the tool to the root `build.gradle.kts` inside that worktree only.
3. Run `gradlew.bat --write-verification-metadata sha256 spotbugsMain --continue --console=plain`
   (swap the task for `checkstyleMain`, `pmdMain`, or `compileJava -PlintReport`).
4. Aggregate `modules/*/build/reports/spotbugs/main.xml` by `BugInstance@type`,
   `@priority`, and module. Checkstyle and PMD write
   `modules/*/build/reports/{checkstyle,pmd}/main.xml`; Error Prone prints
   `[BugPattern]` warnings to the `compileJava -PlintReport` output.
