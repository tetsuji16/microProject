# Issue #2719 — single-session MPO conflict

State: PARTIAL INVESTIGATION
Issue: https://github.com/tetsuji16/microProject/issues/2719
Baseline: 6e5b2b1dd938d710b7d8f7ef7b3cee6acc05568e

The previously observed recovery copy and original MPO contain different user-visible progress and dates. The recovery archive also contains conflict annotations, but those annotations alone do not establish which current merge branch rejected the save: historical operations are filtered against loaded operation IDs.

A GUI trial on master using an isolated copy of the previously created synthetic MPO reproduced the separate editor-lock warning but saved the dependency lag, undo/redo and progress edit without a conflict. This is not the complete new-project reproduction route. The full single-session sequence remains to be repeated with sidecar and process timing captured. The cause remains unknown.

The added exchange regression saves, reloads, edits a dependency lag, performs undo/redo, edits progress, and saves/reloads again. It passes on the baseline and does not reproduce the original error. A future fix requires a failing reproduction and tests for both this workflow and real concurrent writers; do not weaken conflict detection.

Evidence: https://github.com/tetsuji16/microProject/issues/2719#issuecomment-7824319301

- `./gradlew.bat :microproject_ui:installDist --console=plain`: BUILD SUCCESSFUL on detached master worktree.
- `./gradlew.bat :microproject_exchange:test --console=plain`: BUILD SUCCESSFUL.
- Focused `MpoFileImporterTest.singleSessionReloadedDependencyLagChangeSavesWithoutConflict`: BUILD SUCCESSFUL.
- `git diff --check`: clean.
