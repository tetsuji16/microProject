# Issue #1656 — preserve row order when outdenting a middle child

State: IN PROGRESS
Issue: https://github.com/tetsuji16/microProject/issues/1656
Contract frozen at: 2026-12-02 updated issue body and both comments; latest product specification supersedes earlier blocked rationale
Baseline HEAD: `9512d0bb4941287939826051b31d21d160555f7c`
Baseline working tree: isolated worktree clean; main shared workspace has unrelated pre-existing modifications, untouched

## Goal and scope

Implement the finalized task outdent contract in the canonical hierarchy mutation and existing task command gateway. Preserve the same row/order via moving the following unselected sibling cohort under each selected task, with one undoable atomic change and explicit rejection for read-only/locked moved tasks or dependency links that become ancestor/descendant-invalid.

Out of scope: resource hierarchy behavior; existing filters/sorts/grouping contracts; POD/MPO wire format changes; new parallel UI command routes.
Blockers: none currently; PR #1764 macOS build is still in progress as of intake, but parent authorized this prepared issue to proceed while it finishes.

## Acceptance

| ID | Required result/evidence | State | Evidence (SHA + link) |
|---|---|---|---|
| A1 | Middle child outdent preserves row and ID | open | Focused core regression pending |
| A2 | Following sibling cohorts, multiple selection, and last child preserve order | open | Focused core regression pending |
| A3 | Undo/Redo restores hierarchy and IDs | open | NodeIndentEdit focused regression pending |
| A4 | Dependencies, summaries, and rejection for invalid links/read-only edits | open | Core + gateway regression pending |
| A5 | Physical Outdent route, Undo/Redo, MPO reload | open | Parent-owned GUI test commit pending; exact GUI command later |
| A6 | Core/UI test commands fail 0 | open | Pending |
| A7 | PR build and GUI acceptance | open | CI pending; no PR yet |

## Current slice

**Next slice:** Add focused failing test(s) and commit before source changes.
**Done when:** Tests prove T1{T2,T3,T4} → T1{T2}, T3{T4}, stable visible ID/UID, multi-selected discontiguous cohort behavior, final-child boundary, invalid dependency ancestor pair rejection, read-only moved sibling rejection, one undo/redo.
**Then:** Implement one immutable/pure plan shared by `TaskCommandGateway.canExecute/execute`; apply via canonical core hierarchy path, include all moved nodes in edit/event snapshots; integrate GUI test commit from parent.

## Remaining blockers

- Parent-owned GUI test commit not yet received.
- Need exact candidate core/UI tests, issue GUI command, checklist, and final reviews.

## Latest evidence

- Baseline: `origin/master` exact SHA above; prepared branch `issue/1656-outdent-keep-row-order` in `C:/tmp/microproject-luna-1656`.
- Tests/build: not run yet.
- Physical GUI/manual: pending parent test commit and exact candidate.
- CI: pending PR; do not push/open PR per current instruction.
