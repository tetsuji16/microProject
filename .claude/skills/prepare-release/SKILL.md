---
name: prepare-release
description: microProject の次の版を出せる状態か調べ、リリースノートと残りの条件をそろえる。「リリースの準備をして」「安定版を出したい」「次の版に何が入るか教えて」と言われたときに使う。
---

# リリースを準備する

候補の検証と公開は所有者が行う。`release/stable-*` か `release/beta-*` のブランチ、`v*-beta.*` のタグを push すると、公開まで進む。依頼なしに push や `workflow_dispatch` をしない。

## 安定版の条件（`.github/workflows/release-and-pages.yml`）

- 候補のコミットが、公開する時点の master の先頭と同じ。準備が終わってから公開までは、master に何もマージしない。
- `bug` ラベルの開いた issue と、開いた PR が 0 件。所有者は `waive_open_work_reason` に理由を書いて免除できる。
- `build.gradle.kts` の版とブランチ名が合う（`release/stable-<版>`）。末尾の番号は実行番号が付く。
- `docs/releases/stable-<版>.md` がある。
- `gui_suite=full` で通る。Linux と macOS の配布物も出すときは `build_unix_packages` を付ける。

条件は変わることがあるので、毎回ワークフローで確かめる。

## 進め方

1. 直前の公開版のタグから master までの変更を調べる。0.1 系の安定版には不具合の修正と配布の検証だけを入れ、内部の整理、新機能、リリース手順の変更は次に回す。すでに入っているものは所有者に知らせる。
2. 開いた不具合と PR を、「この版で直す」「次に回す」「免除を相談する」に分ける。データを失う、開けない、保存できないものは次に回さない。
3. リリースノートを更新する。利用者から見える変化を先に、issue 番号つきで書く。直していない既知の問題も書く。試していない互換性や環境を、できると書かない。
4. `python scripts/license_audit.py --check` を実行する。失敗したら `--update-paths` で台帳を更新し、PR にする。PR ごとには更新していないので、たいてい差がある。リリースのワークフローも同じ検査をする。
5. master の `build`、`GUI acceptance`、定期の full の結果を、候補のコミットについて確かめる。
6. 条件ごとの合否、分類の結果、所有者が行う操作（ブランチ、入力値、実行する画面）を報告する。

## 公開のあと（依頼されたとき）

公開された MSI と ZIP の SHA-256 を `SHA256SUMS` と照合し、リリースのページ、ノート、`microProject-latest` の配布物を確かめる。見つかった不具合は issue にし、公開済みの配布物は差し替えない。
