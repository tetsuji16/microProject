# Native MPO fixtures for #4270
These two archives were created using the unmodified writer at master
`3c57d4ff2b8159f81632f5342444cb20f1b5b2d0` on Linux, UTC, with a
2026-06-05 17:30 project start and a named 0-duration task UID 101. The
assigned case has a regular 100% labor assignment; the other has the
default unassigned row. Both native content.xml and the schedule sidecar
contain the erroneous 17:00 finish and content.xml explicitly declares
`PT0H0M0S`. The fixtures are output of the old product, not hand-edited.

- assigned.mpo SHA-256: d2d4d3611849dfbfe79fa42f900ab0cc1a30fd027a86d626516ab3b560f45a20
- unassigned.mpo SHA-256: 93df99846751d4e5af5a8b4540becbd585cfc95ded3c5133f172f612af946aab

Both legacy archives explicitly write task Duration `PT0H0M0S`. Task and assignment omit Work, ActualWork, RemainingWork, ActualStart and ActualFinish; the assigned fixture includes a separate exact-assignment record with duration/delay/levelingDelay/progress all zero. The unassigned fixture has no exact-assignment record, and ResourceUID -65535 is the default placeholder. These independent receipts delimit recovery; conflicting later evidence is not interpreted as zero.
