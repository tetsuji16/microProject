# Issue #2300 — Prevent saving over another open document

State: IMPLEMENTED LOCALLY; parent review and CI pending
Issue: https://github.com/tetsuji16/microProject/issues/2300
Contract frozen at: 2026-12-12 (issue body and all existing comments reviewed)
Current base HEAD: `ba869d87526b45f379e6fde52c282345a2c91625` (#2328 and #2330 included)
Pre-change reproduction HEAD: `d4f58eb25ad99d32904fa16e046ee5d6fa904213`

## Goal and scope

Prevent every user-facing local save/export route from replacing a path owned by another open document, including paths that become occupied while an asynchronous save or open is pending.

Out of scope: #2226 same-document-ID load recovery; changing overwrite confirmation for files that are not open; changing POD wire behavior; changing recovery-snapshot conflict semantics.

## Acceptance

| ID | Required result/evidence | State | Evidence |
|---|---|---|---|
| A1 | Open-document save/export collision is stopped before writing; both files, bindings, and unsaved edits remain intact. | passed locally | `SaveAsOpenDocumentTargetTest.saveAsTargetOpenedAfterJobAdmissionDoesNotOverwriteTheNewDocument`; scripted and Windows GUI paths preserve bytes, bindings, and dirty edits. |
| A2 | Ordinary save to the owning document's file and Save As to a path without another open owner still succeed. | passed locally | Existing own-file and new-target cases in `SaveAsOpenDocumentTargetTest`. |
| A3 | Real MPO save-path regression and Windows Save As GUI route pass. | passed locally | Exchange regression and both `SaveAsOpenDocumentTargetGuiAcceptanceTest` cases passed on Windows. |
| A4 | `build` and `GUI acceptance` pass. | partial | GUI acceptance passes locally. Full core tests have a failure reproduced on unchanged baseline; no full build or CI run yet. |

## Implementation

Added a process-local path admission registry. All local file-backed opens reserve before scheduling an importer, regardless of document-identity binding or `openAs`; opens that arrive during writes resume asynchronously after writer release. Ordinary saves reserve every output path atomically before the first writer; same-owner writes remain allowed, and conflicting outputs from distinct owners fail before any batch write. Typed `ProjectPortCoordinator` exports/saves use the same reservation. Recovery snapshots stay outside this admission contract.

Open/save identity uses `FilePathUtils.canonicalPath`, matching `sameFileIdentity` normalization. Registry and project lock sections do not perform filesystem I/O or wait on futures/UI dispatch. `preSaving` remains synchronous before `getSaveProjectJob` returns, preserving existing behavior.

## Verification evidence

- Baseline data-loss reproduction: at `d4f58eb25`, target B grew from 6303 to 6485 bytes and reloaded with A's `unsaved A edit`, while both documents remained clean and bound to `b.mpo`.
- Focused exchange test after change: `SaveAsOpenDocumentTargetTest` passes, including target-open-after-job-admission, the actual reverse-order openAs-without-identity writer gate (`openAsWithoutDocumentIdentityWaitsForTheActiveWriterBeforeReading`), and failed-writer lease release.
- Reverse-order real integration: actual MPO writer is held inside `exportFile`; a real `openProject` call with `openAs=true` and no requested identity does not start `importFile` until writer completion, then import finishes. Test: `openAsWithoutDocumentIdentityWaitsForTheActiveWriterBeforeReading`.
- Core admission tests pass, covering owner identity, same-owner write, concurrent owner-bind/close, cancellation, aliases, open coalescing, atomic multi-target reservations, and duplicate linked targets with different owners. `openProject` admission now covers every local file-backed stream read, including `openAs` and requests without document identity.
- `SaveThenCloseCollaborationTest` passes; `preSaving` remains synchronous.
- `:microproject_application:test` passes.
- `:microproject_ui:test` passed against latest production code in 7m44s (`build/issue-2300-final-ui-rerun.log`).
- After the last `openProject` production change, Windows GUI acceptance completed `BUILD SUCCESSFUL` in 10m20s (`build/issue-2300-final-gui-rerun.log`); both test methods passed. GUI run records have `status: passed`, `uncaught: 0`.
- Test source inventory passed; `git diff --check` is empty (draft PR body reports a line-ending conversion warning only).
- `:microproject_core:test` after final code: 1997 tests, 1 failure at `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite`, line 70. Detached, unmodified baseline at `e176217e4` reproduced the same failure. Logs: `build/issue-2300-final-core-rerun.log`, `C:\tmp\microproject-2300-baseline-preferences\build\baseline-calendar-test.log`.

## Remaining work

- Parent review is pending. No commit, push, or PR has been created.
- The full core test failure is reproduced on baseline. Keep the PR `Refs #2300`; the full-core command was executed and its baseline-reproduced failure is documented in the PR body. The `build` / `GUI acceptance` criterion remains unchecked pending required CI.
- Run full build and required CI after parent review; resolve any review comments before merge.
