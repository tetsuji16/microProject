---
name: write-issue
description: 見つけた問題や作業を、本文だけで実装できる GitHub の issue として書く、または整理する。「issue にして」「起票して」「issue を整理して」と言われたときに使う。
---

# issue を書く、整理する

構成、ラベル、閉じる条件は `docs/issue-authoring.md` に従います。

1. 閉じたものも含めて、重複を探す。`gh issue list --search` が失敗する環境では、`gh api -X GET search/issues -f q="repo:tetsuji16/microProject is:issue <語>"` を使う。重複があれば、新しく作らずにコメントを足す。
2. 書こうとしている症状とシンボルを、今の master で自分で確かめる。確かめていないことは「未確認」と書く。
3. 利用者から見える動作、互換の根拠、変えてはいけないものを決めて書く。どう実装するかは、制約がある所だけを書く。
4. 本文はファイルに書き、`gh issue create --body-file` で作る（引数で渡すと、引用符と改行が壊れる）。`area:` と `priority:` のラベルを付け、本文だけで着手できるなら `status: ready` も付ける。
5. 索引の issue #1054 か、親の issue に足す。
