# Issue #2722 — dependency edit lock warning

State: IMPLEMENTED; local verification passed
Issue: https://github.com/tetsuji16/microProject/issues/2722
Baseline: 6e5b2b1dd938d710b7d8f7ef7b3cee6acc05568e

A synchronous projection update during JTable editingStopped reentered editCellAt while the dependency commit held the collaboration operation gate. Limit suppression of editor reconstruction to the commit itself, preserving ordinary refresh and actual lock refusal.

The new dependencyCommitDoesNotReopenItsEditorDuringSynchronousRefresh test failed on the unchanged baseline (expected zero restarts, saw two), and passed with the change. Focused editor and collaboration tests passed. The physical GUI class passed, including a real collaboration session, keyboard entry, model undo/redo and MPO serialization round trip. The test-source inventory check passed. Subsequent GUI reruns were blocked by foreground windows from the diagnostic applications; the original passing run used the same final test code.

The full UI suite initially failed nine AutoRecoveryQueueAdmissionTest subprocess cases with NoClassDefFoundError while another Gradle invocation concurrently recompiled the same worktree. A sequential rerun passed (BUILD SUCCESSFUL, 5m 30s). A subsequent isolated GUI class run passed with additional checks for the rendered undo/redo state.
