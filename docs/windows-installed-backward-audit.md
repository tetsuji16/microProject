# Installed Windows backward-plan acceptance

This checks a **current-format** MPO in an application installed from a pinned MSI.
It is supplementary, not a replacement for the new-project or legacy cases.
It does not sign or publish anything and must run on a disposable GitHub-hosted
Windows x64 desktop. The normal stable release workflow does not opt into this
scenario.

## Inputs

- A release MSI and portable ZIP with their independently recorded SHA-256 values,
  and source SHA/product version. Do not use a rebuilt installer as evidence for
  those published bytes.
- The expected UI JAR, extracted from the already hash-verified ZIP.
- An isolated fixture generated **after** ZIP verification, using
  `.github/scripts/legacy-mpo-probe/BackwardAnchorFixture.java` and the ZIP's
  application classpath. Use JDK 25, English/US and Asia/Tokyo for fixture creation.
  The generator refuses an existing target and validates the seeded dates/link.

Run `.github/scripts/test-windows-candidate-packages.ps1` with its normal
Distribution arguments, adding `-BackwardFixturePath` and
`-ExpectedBackwardFixtureSha256` from the generated file. The optional route is
added to the existing cases. It cannot replace them. The MSI/ZIP identities,
absence of an existing installation, process ownership and clean exit remain
required.

## Independent oracles

Use the native picker to open the copied fixture. Verify backward mode and
2030-07-31 17:00 JST; physically type `8/7/30` in Project Information, Tab and OK,
then verify 2030-08-07 17:00. One Undo and one Redo must return those exact values.
Use the ribbon's Recalculate twice before saving and twice in the independent
reopened process; recorded scheduler state must advance each time.

For all observations, the task table and fresh model must report fixed
June 17, June 24 and July 1 (08:00–10:00), and Gantt must retain the one
finish-to-start relationship from the first to the second task (zero lag).
These are fixed expectations, not values sampled before saving and merely
compared for equality afterward. Save As to a separate current-format MPO, then
close and reopen using the same installed executable and a new process. The
source archive must stay byte-identical; compare the edited copy's hash before
and after reopen and recalculation too.

Evidence: exact package hashes, version, source SHA, installed executable,
before/after PIDs, and both stage receipts. This case is separate from legacy
compatibility, direction changes, and standard MSPDI export; it does not claim
those routes.
