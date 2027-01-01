# Issue execution

How to prove and close an issue. The steps from issue to pull request are in
[`implement-issue`](../.claude/skills/implement-issue/SKILL.md); the general
rules are in [`AGENTS.md`](../AGENTS.md).

## Scope

- The completion criteria at the time you start are the contract. A cause that
  blocks one of them is part of the work. An independent defect becomes its own
  linked issue. Never move a failed criterion out of scope in order to close.
- Before closing a defect, look for sibling callers, settings, and variants
  with the same cause, and record what you searched and found.
- Before a low-level setter starts publishing changes, list its callers,
  including initialization and detached objects. Only objects owned by a
  project may change the project revision.

## Evidence

- Name the layer you tested. A model probe, a headless route test, a physical
  Robot route, an MPO save and reload, and CI on the candidate commit prove
  different things, and none stands in for another.
- Evidence from an earlier commit stays valid while the relevant code, fixtures,
  and dependencies are unchanged. Record the commit it came from.
- After save and reload, compare by persisted keys (for example task UID plus
  resource UID), not by object identity or generated IDs.
- On a GUI failure, capture the screen, the log, and the model state before
  editing. Decide first whether the dialog on screen is expected. Record
  foreground overlap and other desktop contention separately from product
  failures. Do not change the display resolution or weaken a visual assertion
  to get a pass.
- Before asking a reporter to retest, run their exact steps with their kind of
  file as one test: open, edit, save, save again, close, reopen. Compare the
  whole document, check what is left beside the file, and include saving over
  an existing file, which takes a different path from a first save.

## Closing

- Close when every original criterion has evidence. When the reported symptom
  has not been confirmed as gone, use `status: verification` instead.
- A parent closes on evidence for its own criteria, not only because its
  children are closed.
- If it cannot close, report the unmet criteria and the evidence each needs.

## Work that spans sessions

When an issue will not finish in one session, keep its state in
`docs/work/issue-<N>.md`, based on
[`templates/issue-work-packet.md`](templates/issue-work-packet.md): criteria
with status and evidence, the one next step, and blockers. Update it in place
and keep it to about 100 lines. An issue that finishes in one PR does not need
a packet; the PR body is the record.

## Local handoff

```sh
python scripts/work_summary.py save 123 --path scripts --decision "Use the existing parser" --remaining "Check empty input" --command "python -m unittest discover -s scripts/tests" --result "Passed" --evidence "build/audit/result.json"
python scripts/work_summary.py show 123
```

Both print Markdown for manual inclusion in an existing PR. Nothing is posted
or replayed. Repeat flags for multiple entries. Supply short, non-personal notes
and repository-relative paths. Keep credentials and raw logs out of the inputs.
Only the first line of each note (up to 200 characters) is retained. Review
the output before sharing. The local file is `build/audit/work/<issue>.json`.

Refresh the base ref before resuming (default `origin/master`, set with
`--base` on save). A different base, HEAD, staged or unstaged tracked diff,
or untracked non-ignored file under a target invalidates the evidence. Rerun
the listed checks for those targets and save again. Missing or unreadable
records provide no evidence. Always check current CI and reviews separately.
