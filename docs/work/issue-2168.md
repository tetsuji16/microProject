# Issue #2168 — 旧CCPMサンプル（日本語・観測1件）の出典

対象は、旧 `samples/` の履歴から取り出した次の2版だけです。同じ名前や同じ
`content.xml` の別ファイルは対象外です。原本全体のサイズと SHA-256 を照合した
場合だけ、既存の「別名で修正版を保存」で処理します。元ファイル・既存保存先は変更しません。

| 旧版（commit `f349ebd99`） | 原本 SHA-256 | 修正版の出典（commit `e28bea3cc`） |
| --- | --- | --- |
| `samples/CCPM path comparison 日本語.mpo` | `48179b852221618e302cc808f36cf4fa2018ab98ffed57261d5bfa868bd85815` | 同名MPO、SHA-256 `de5238b571f2a732930fc43449d1ac545101f6a07e2151e7b8e04f040f9e89ca` |
| `samples/CCPM 標準システム導入 20タスク.mpo` | `43b4369cc8a706834fa53780e262fc297f6f460b841c0b22617a5402829b220a` | 同名MPO、SHA-256 `47a5a39cabc714b75230b3c5555e9bbc98e3b69b6808ad37168a35b9da691c84` |

作成手順：表のコミットから各MPOを `git show <commit>:<path>` で取り出し、
ハッシュを確認します。修正版のZIPエントリを順序どおりに別のZIPへ複製し、
`ccpm/history.jsonl` のデータだけを対応する認証済み旧版の同じエントリに置き換えます。
その他のエントリは修正版とバイト単位で同じです。MPOF 1.0の修正版マニフェストは
`content.xml` のSHAだけを記録するため、修正版のマニフェストも変更せず使います。
リソースの出力全体SHAは `LegacyCcpmSampleCatalog` に記録します。

この2版の旧版は、対応済みの旧MPOと観測1行以外のエントリ内容が同じです。
時刻やタスクのずれを実行時に推測しません。作業配分の復元や、別世代の旧版はこの差分に含めません。

## 観測1件の英語版（commit `f349ebd99`）

`samples/CCPM path comparison English.mpo`（4492バイト、SHA-256
`3a0455683b5f4e5dff4af46c97216ba3d0b45cef31b7ef655f24624cab86c019`）を登録しました。
規則は「`content.xml` の日時要素と `DefaultStartTime`、`DefaultFinishTime`、`FromTime`、
`ToTime` を9時間戻し（日付をまたぐ）、`META-INF/manifest.xml` のSHAを更新する。
他のエントリは原本と同じ」です。同じ規則は、公開済みの修正版3点
（英語・日本語の経路比較、履歴付き標準）を全エントリ一致で再現しました。
この版の `content.xml` は、修正版の経路比較英語版と同じになります。
出力は4463バイト、SHA-256
`d43e90b3503abf303b020d2d162dbe3c5f72c7a018af5f4013d0ecbfdd1d93f0`です。

## 未登録の版

- 経路比較（英日）の commit `ef4cde38e`、`77835ec9b`、`89fbbd8bf`、標準20タスクの
  `838763ca1`、`d0f17a65b`。保存値は一律9時間ずれですが、読み込み後のタスク日時は
  「原本を読み込んだ日時−9時間」になりません（登録済みの公開版でも同じです）。
  確認基準が決まるまで登録しません。`89fbbd8bf` の2版は、同じ規則で作った修正版が
  `Custom MSPDI work contour has incomplete timephased work data` で読み込めません。
- `CCPM sample`（`content.xml` が `857d29b261`／`80aea47f4a`）は、稼働時間が二重に
  ずれ、タスク開始も11:00や02:00で一律ではないため、対象外です。
- commit `bd62798af` の日本語経路比較（`480f5d02b0`）は、稼働時間が正しく既定の時刻
  だけがずれ、`origin/master` にもタグにも含まれないため、対象外です。
