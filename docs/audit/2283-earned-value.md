<!-- MIT License. Copyright (c) 2026 microProject -->

# #2283 出来高フィールドの共通化と調査範囲

基準は `f41521714f8233529c35e37cb530c49fc299c327`。#3717 は調査、#3718 はカレンダーの実装を扱う。ここでは #2283 のうち出来高指標の値と表示判定を扱う。旧版に同じ処理があることから、旧版で初めて追加されたとは判断できない。

## 本番 Java の照合

| application | contrib | core | exchange | reports | ribbon | ui | 計 |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 12 | 6 | 694 | 149 | 13 | 10 | 620 | 1,504 |

`scripts/audit/inherited_java.py --revision f41521714`（調査コミット `54cc0ff65`）で 1.9.8 と照合した。535 ファイル、612 組に一致があった。残り 969 ファイルも短い処理、設定経由の呼び出し、ファイル移動の確認対象に残す。照合結果だけでは帰属、削除可否、回帰試験の有無を決めない。

## 処理ごとの判断

| 入口と旧実装 | 切り替え先と維持する挙動 | 確認方法 |
|---|---|---|
| `Field` が名前で解決する `Project`、`NormalTask`、`Assignment`、`EnterpriseResource` の指標取得 | `BasicEarnedValueFields` が ACWP、BAC、BCWP、BCWS を期間指定で取得。`EarnedValueFields` が派生 10 指標を既存の計算器に渡す。期間なしは従来の開始・終了値を使う。 | `EarnedValueCalculatorTest.fieldAccessorsUseTheRequestedIntervalAndMetric` |
| 同じ 4 クラスの `fieldHide*` | 各モデルの範囲判定を共通の入口から呼ぶ。タスクと割り当ての BCWP、BCWS は状況日後に非表示になるため個別の処理を残す。 | `EarnedValueProjectValuesTest.statusDateOnlyRestrictsBudgetedWorkWithinTheScheduledRange` |
| `ResourceImpl` | 指標別の委譲を維持。グローバルリソース側の個別実装を経由する。 | `ResourceImplTest` |
| `PageSetup` から利用する `ExtendedPageFormat` | 基準版では既に印刷可能領域との交差により補正している。実装は維持し、非対称余白、複製、印刷属性、PDF をテストする。 | `ExtendedPageFormatTest` |

`Field.java` の 1217 行と 1254 行から `ClassUtils.getAccessibleMethod` を呼ぶ。基準版の `ClassUtils.java` 327 行は `Class.getMethod` を使うため、継承した公開メソッドも検索できる。保存フィールド、シリアル番号、計算式を変えない。MPO 再読込後の指標は `EarnedValueProjectValuesTest.indicatorsFollowTheStatusDateAndSurviveAnMpoRoundTrip` で検証する。

## 他の作業との境界

1. 開く操作は [既存の経路台帳](../architecture/2283-windows-open-boundary.md) と #2141 に従う。#2337 の過去の MSI 結果を今回の変更に流用しない。
2. カレンダーの単独追加と一括コピーは #3718 の `29e2ab04f`、型変換・帳票・描画は `6134cff4b` に別の変更がある。基準版への取り込みと対象テストを確認してから次の変更を決める。
3. 次の調査では名前で呼ばれる設定、短い委譲、旧識別子と実行コードを分ける。実装単位ごとに変更前後のテストと配布物の確認を記録する。全体の分類および同一コミットの MSI 検証は未完了。
