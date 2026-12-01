# Issue #1733 — Critical Chain Network in the document

State: verification
Issue: https://github.com/tetsuji16/microProject/issues/1733
Contract: https://github.com/tetsuji16/microProject/issues/1733#issuecomment-7312997904
Baseline: 90d66b91a, clean isolated checkout

## Acceptance

| Result | Evidence |
| --- | --- |
| View ribbon and Ctrl+Shift+N activate the document network | CriticalChainStatusDialogGuiAcceptanceTest, with a pre-fix failure on 90d66b91a |
| Configure refreshes the applied graph and controls | Unconfigured and Configure/Apply/Undo/Redo journeys |
| CSV/HTML use the shared chooser and a document-specific graph | Export and document switch journeys |
| Closing the document cancels analysis | DocumentFrame cleanup reaches the view and cancels the queued or active worker |
| MPO reopens a plan in the same two result surfaces | CCPM apply and reload fixture |

## Current slice

Verify the candidate with the Windows Robot routes and mandatory PR checks.
The PR records exact test and CI results.
