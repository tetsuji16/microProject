---
name: clean-worktrees
description: 役目を終えた git の作業フォルダ（worktree）とローカルブランチを、安全なものだけ見分けて片付ける。「作業フォルダを整理して」「worktree を消して」「ディスクを空けて」と言われたときに使う。
---

# 作業フォルダを片付ける

複数の道具が同時に作業しているので、消してよいかの判定は同梱のスクリプトに任せる。

1. 調べる（何も変えない）。

   ```
   python .claude/skills/clean-worktrees/scripts/worktrees.py
   ```

   一覧は `build/worktrees.tsv` に入る。`safe` は、変更が残っておらず、中身が GitHub の PR か master にあり、3 日以上動いていないもの。
2. `safe` の件数と、残すものの理由の内訳を伝え、消してよいか確認する。git が無視しているファイル（ビルドの出力、ログ、画像など）は一緒に消えることも伝える。
3. 了解を得てから `--apply` を付けて実行する。ブランチも消すなら `--branches` も付ける。消したブランチと SHA は `build/worktrees-removed.tsv` に残り、`git branch <名前> <SHA>` で戻せる。
4. 消した数、消せなかったもの、残りを報告する。

`safe` 以外を消すのは、対象を 1 つずつ示して依頼されたときだけにする。`--force` は使わない。stash は消さず、件数と、対応する issue が閉じているかだけを報告する。
