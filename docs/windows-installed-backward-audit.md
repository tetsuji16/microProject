# Installed Windows backward-plan acceptance

This checks a **current-format** MPO in an application installed from a pinned MSI.
It is added to the new-project and legacy cases and replaces neither.
It does not sign or publish anything and must run on a disposable GitHub-hosted
Windows x64 desktop. The stable release workflow runs it on the staged MSI, and
the `Windows candidate package` workflow runs it on a rebuilt one.

## Inputs

- A release MSI and portable ZIP with their independently recorded SHA-256 values,
  and source SHA/product version. Do not use a rebuilt installer as evidence for
  those published bytes.
- The expected UI JAR of the same build.
- JDK 25.

Run `.github/scripts/test-windows-candidate-packages.ps1` with its normal
arguments, adding `-RequireBackwardPlan`. **After** the ZIP is checked (its pinned
hash in Distribution mode, and its UI JAR against the build in both modes), the
script writes an isolated plan with
`.github/scripts/legacy-mpo-probe/BackwardAnchorFixture.java` and the ZIP's own
classes, in English/US and Asia/Tokyo. The generator refuses an existing target and
validates the seeded dates and link. The MSI/ZIP identities, absence of an existing
installation, process ownership and clean exit remain required.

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

The reopened process then runs the application's standard Microsoft Project XML
(MSPDI) serializer on the same document, without going through Save As. microProject
currently writes the finish calculated from the start into that header, so the check
expects 2030-06-17 12:00 and the backward flag. Last, the
Project Information checkbox is clicked to schedule from the start: the three tasks
keep their "start no later than" dates and move to June 17 (the second after the
first, 10:00–12:00). That plan is saved to a third file, and both backward files must
stay byte-identical. The expected values are in `installed-journey-expectations.ps1`.
v0.1.0.1368 shows the second task's finish as 13:00, the end of the lunch break,
because of a bug that was fixed later (#3174).

Evidence: exact package hashes, version, source SHA, installed executable,
before/after PIDs, both stage receipts and the exported XML. This case is separate
from legacy compatibility.
