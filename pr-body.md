## Summary

- Issue: #1656
- What changed and why: Keep task outdent row order and IDs stable by reparenting the specified following sibling cohorts, with preflight rejection and one undoable mutation.

## Verification

- [ ] `.\gradlew.bat :microproject_core:test :microproject_ui:test` → pending
- [ ] `.\gradlew.bat :microproject_ui:guiTest --tests "*Indent*" --tests "*Outline*"` → pending
- [ ] `git diff --check` is empty.

## Completion criteria

- [ ] 途中の子をアウトデントしても、そのタスクの行と ID が変わらない（試験の名前を書く） → pending
- [ ] 後続の未選択の兄弟は製品仕様どおりにアウトデントしたタスクの子になる。複数選択と最後の子でも元の順序を保つ（試験の名前を書く） → pending
- [ ] 元に戻すと元の階層と ID に戻り、やり直すと同じ結果になる（試験の名前を書く） → pending
- [ ] 正常な依存関係を保ち、両サマリーの日程が再計算される。無効な祖先・子孫リンクや編集不可の付け替えは既存の階層とリンクを保って拒否する（試験の名前を書く） → pending
- [ ] 既存の物理操作テストで元の行を保つアウトデント、Undo／Redo と MPO 再読込を確認する（試験の名前を書く） → pending
- [ ] `:microproject_core:test` と `:microproject_ui:test` が失敗 0 → pending
- [ ] PR の `build` と `GUI acceptance` が通る

## Command contract

- Command ID and user routes: Existing canonical `Outdent` task command from ribbon, task popup, and supported shortcut routes.
- Selection / active-view / lock preconditions: Active task outline; reject filtered/sorted/grouped projections and read-only/locked tasks whose parent changes.
- Model state before → after: Apply the issue-defined ordered subtree/sibling cohort reparenting, preserving task identity and dependencies.
- Visible state before → after: Task table and Gantt stay aligned with the computed outline order and IDs.
- Undo/Redo and save/reload requirement: One Undo/Redo restores all parent/index positions; MPO round trip retains hierarchy/order/UID/dependencies.
- Invalid-state feedback: Return/publish rejection and preserve hierarchy, links, revision, selection, and Undo state.

## Implementation

- [ ] I searched menu, ribbon, popup, shortcut, `GraphicManager`, `DocumentFrame`, and the underlying service for equivalent routes.
- [ ] Equivalent routes use one canonical selection resolver and command/mutation/Undo path.
- [ ] This patch removes or avoids duplicated responsibility; it is not a one-entry-point workaround.

## Evidence

- [ ] Focused unit/contract test: pending
- [ ] Real Robot route test: pending
- [ ] Undo/Redo verified, or not applicable with reason: pending
- [ ] Save/reload verified, or not applicable with reason: pending
- [ ] Japanese/English and 100/125/150% visual check, or not applicable with reason: pending
- [ ] `git diff --check` and diff/status review completed.

## Risk / remaining work

- GUI acceptance is pending exact candidate verification.
