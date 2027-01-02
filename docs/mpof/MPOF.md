# MPOF — MicroProject Open Format (`.mpo`)

MPOF is the open, ODF-style project container for microProject.

## Container layout (versions 2.0, 3.0, 4.0 and 5.0)

- `mimetype` — first entry, stored uncompressed; content `application/vnd.microproject.openproject`
- `content.xml` — MSPDI project snapshot, written without indentation. White space between elements has no meaning:
  earlier releases wrote it indented, and every release reads both. No entry may exceed 64 MiB and all entries
  together 128 MiB uncompressed, which bounds what a damaged file can make a reader unpack; 10,000 tasks with
  eleven baselines and one assignment each take 54 MiB here and 103 MiB in all. A project beyond the limits is not
  saved, and the previous file stays.
- `microproject/dependency-lags.json` — required from MPOF 2.x; exact dependency lag values keyed by serialized predecessor UID, successor UID, and type. The standard MSPDI projection remains unchanged.
- `microproject/work-board-v1.json` — optional daily-management data with `version` 1: `projectId`, board `columns` (`id`, `name`, `visible`, `wipLimit`), `visibleTaskIds`, `cardFields`, assignee `todayLists`, per-task `tasks` (labels and checklist), `labels`, `sprints`, `actuals`, `goals`, `comments`, `attachments` (local relative references) and change `history`. IDs are stable entity IDs; tasks and assignees use the project and task/resource stable IDs. List order is display order. Japanese and empty text values are kept. No entry means the defaults (empty data); earlier versions do not read the entry, keep it unchanged when they save, and the data never changes task schedule values.
- `microproject/project-notes-v1.txt` — optional project-wide Notes field, UTF-8 (at most 1 MiB). All whitespace and line endings are retained. No entry means no native value; an empty entry explicitly clears a previously stored note. This does not change task notes or standalone MSPDI XML.
- `microproject/project-fields-v1.json` — optional Project Information values that MSPDI has no project-level element for: `priority`, `status`, `type`, `expenseType`, `division`, `group`, `netPresentValue`, `benefit`, `risk` (with `version` 1). No entry means the defaults; once written, the entry is kept so that returning a value to its default is saved. An unreadable entry is ignored on open and kept unchanged while the values stay at their defaults.
- `microproject/mpp-views-v1.bin`, `microproject/mpp-document-fields-v1.bin`, `microproject/mpp-resource-fields-v1.bin` — optional, written only for a project imported from MPP: its view tables, document properties and resource fields, each starting with format number 1, kept for a later experimental MPP export. They do not change scheduling. No entry means nothing was retained; earlier versions ignore them.
- `microproject/task-exact-values.json` — optional per-task values that MSPDI rounds or omits: the task's own `expenseType` (absent means inherited) and full-precision custom `numbers`, `costs` and `durations` keyed by zero-based field index. A custom value replaces the `content.xml` value only while that value is still its rounded form (two decimals for numbers, two decimals of cents for costs, whole seconds for durations). Only costs changed by the MSPDI projection are listed. Earlier readers without `costs` support see the rounded snapshot.
- `microproject/resource-exact-values.json` — optional per-resource values that MSPDI rounds: `version` 1 and a `resources` array of `{resourceUid, costs, numbers, durations, maximumUnits}`, where `resourceUid` is the MSPDI resource UID, the custom fields are keyed and applied as in `task-exact-values.json`, and `maximumUnits` is keyed by zero-based availability row and applied only while the `content.xml` value is still its four-decimal form. A record may also carry `rbsCode` and `externalId`, for which MSPDI has no element or only the resource UID; they are applied as stored. A record may also carry `kind`: `MACHINE`, `LOCATION` or `OTHER`, for which MSPDI has no type. `content.xml` has such a resource as work, and the kind is applied only while it still does; an unknown kind is ignored. A resource of another kind has no `kind`. Versions before this do not read it and open the resource as work. A record for a resource that no longer exists is ignored. No entry means the `content.xml` values; earlier versions do not read the entry, keep it unchanged when they save, and see the rounded snapshot. MSPDI assignments carry no microProject custom fields.
- `microproject/manual-schedule-text.json` — optional text that stands in Start, Finish or Duration of a manually
  scheduled task instead of a value (#4211): `version` 1 and a `tasks` array of `{taskUid, xml, start, finish,
  duration}`, where `taskUid` is the MSPDI task UID. An absent member means that the field holds a real value, an
  empty one that the source file left it blank; at least one is present. The text never changes the schedule:
  `content.xml` holds the dates and duration used for it and does not repeat the text. `xml` is the text of the
  task's `CreateDate`, `Manual`, `Start`, `Finish` and `Duration` elements in `content.xml`, each followed by `|`.
  A record counts only while those elements still read the same, so an edit made elsewhere wins, and a record for a
  task that no longer exists is ignored. Another version, a duplicate UID or a member that is not a string is
  rejected. No entry means no such text, and a project without it has no entry. Earlier versions open the file with
  the dates of `content.xml`, do not read the entry and keep it unchanged when they save. In a standalone MSPDI file
  the text is in the standard `StartText`, `FinishText` and `DurationText` elements.
- `microproject/calendar-options.json` — the document's calendar options that have no other place (`version` 1): `showTimeInDates`, `weekStartsOn` (1 Sunday to 7 Saturday), `fiscalYearStartsIn` (0 or 1 to 12), `defaultDuration`, `addedCalendarTimeIsNonStop`, and `xmlWeekStartDay` / `xmlFYStartDate`, the values written to the MSPDI `WeekStartDay` and `FYStartDate` elements of `content.xml`. An element that no longer holds that value was edited elsewhere and wins. Working hours, days per month and default start and end times are stored in the MSPDI header. No entry means the file opens as before, and the two MSPDI elements are not read. Earlier versions do not read the entry and keep it unchanged; because they write their own values to the two elements, a file saved by one opens with those.
- `microproject/assignment-exact-values.json` — `version` 1 and an `assignments` array, one record per assignment: `assignmentUid` (MSPDI assignment UID), `requestDemandType`, and, except for unknown work distributions, `units`, `duration`, `delay`, `levelingDelay`, `percentComplete` (the stored values that dates, work and cost are computed from) with `xml`, the text of the assignment's `TaskUID`, `ResourceUID`, `Units`, `Work`, `ActualWork`, `RemainingWork`, `PercentWorkComplete`, `Start`, `Finish`, `ActualStart`, `ActualFinish`, `Delay`, `LevelingDelay` and `WorkContour` elements in `content.xml`, each followed by `|`. Where the assignment has timephased rows, those give its duration and progress. The values are kept only if work and actual work stay within one second of what `content.xml` gives. The stored values are applied without rescheduling and only while those elements still read the same, so an edit made elsewhere wins; `requestDemandType` has no element and is always applied. A record for an assignment that no longer exists is ignored. No entry means the `content.xml` values; earlier versions do not read the entry and keep it unchanged when they save. The cost rate table of an assignment is the MSPDI `CostRateTable` element (absent or 0 is table A), in `.mpo` and in plain XML.
- Assignment-level manual actual costs (`#3349`) use the existing MSPDI projection in `content.xml` (manual-cost profile v1; MPOF 4.0 prevents older readers from overwriting manual costs). Project `EditableActualCosts` true selects manual mode; false or absent keeps the historical automatic calculation. Each assignment's optional `ActualCost` is the independently authored scalar in MSPDI currency units, including an explicit zero; the absent element means no authored amount (zero contribution in manual mode). `Cost` is the manual actual amount plus calculated remaining cost; planned and baseline values are not rewritten. The XML values are authoritative; the assignment exact-work sidecar does not override them. Old automatic MPO files remain readable without migration. The checksummed `microproject/manual-actual-costs-v1` entry contains exactly ASCII `manual-actual-costs:1\n`. A document with manual mode or a protected embedded child writes format 4.0; format 4 can also contain the checksummed historical flat source. Older readers reject 4.0. Unprotected automatic documents continue to use 2.0 or 3.0. This scalar contract has no date-bucket allocation: the application does not manufacture a historical cost series. External files with explicit unsupported manual timephased actual costs or declared amounts that cannot be reproduced are rejected before admission, retaining their original bytes. The POD legacy wire format is unchanged. Experimental MPP, XLSX and other external formats besides XML reject manual-cost mode before publishing output; MPO or XML are available for supported scalar amounts.
- A cost resource is written with the MSPDI `Resource` elements `Type` 0 and `IsCostResource` 1 (not a new entry). Its rates have no time unit and use rate format 8, as material rates do; its assignments' units are a number, not a share of a resource. Versions before this could not save a project that had a cost resource.
- A material assignment uses standard MSPDI elements where available: `Units` is the fixed quantity, or with a consumption per time the quantity per `RateScale` unit (`HasFixedRateUnits` 0) with `Work` as the total; baselines, `WorkContour` and `LevelingDelay` are written as for other assignments. Its stored values are in `assignment-exact-values.json` like theirs, but the material record has a versioned `xml` projection: `material/1|`, then the ordinary projection, then `HasFixedRateUnits`, `RateScale` and `Stop`, each followed by `|`, then the effective rate conversion factor (1 for a fixed quantity) followed by `|`. A change to any of those values or to the resource kind makes the XML values win; edits to unrelated day/week/month defaults do not erase the exact values or contour. New version-1 duration-defaults records have `headerOwnsLengths` true because the native writer already stores those whole-number lengths exactly in MSPDI; an edited header supplies these lengths instead of the stale sidecar. Older records without this marker keep their previous behavior. Rates are interpreted using the file's duration defaults, not the desktop options. Older version-1 material records with only `requestDemandType` still open; the ordinary labor projection is unchanged. A per-time assignment whose declared total Work or RemainingWork contradicts the quantity derived from its rate and duration, beyond rounding, is rejected instead of silently discarding its declared quantity. The exact material projection also protects a personal contour (editing a consumption after progress leaves one), stored as `contour` with `type` and `buckets` of `duration` and `units`, while `WorkContour` in `content.xml` says flat. Versions before this could not save these states and do not open a file that has a consumption per time, a contour or a leveling delay on a material assignment.
- `meta.xml` — XML author, generator, and application version metadata
- `META-INF/manifest.xml` — XML manifest with `format="mpof"`, `formatVersion="2.0"` (or `3.0` for protected historical rows, `4.0` for manual actual-cost protection, `5.0` for CCPM generations),
  the `content.xml` entry, and its SHA-256 checksum
- `operations/log.jsonl` + `changes/task-identities.json` — collaboration operation log, one validated JSON object per line
- `settings.xml` — optional CCPM settings/baseline, progress lines, and an explicitly chosen
  Gantt/Tracking Gantt annotation (`<ganttAnnotation value="RESOURCE_NAMES|TASK_NAME|HIDDEN"/>`), and
  the project's "New tasks created" mode (`<newTasks manual="true"/>`, absent means automatic; #1841).
  A missing annotation uses the older local workspace/default behavior. This choice does not edit tasks;
  use explicit native Save or Save As to carry it with the document.
- `layout.json` — optional task-sheet field IDs, widths, and manual-width flags
- `microproject/project-summary-visibility.json` — optional native-only Project Summary Task display switches
  for `GANTT`, `TASK_SHEET` and `TASK_USAGE`. Values are JSON booleans. Omitted values use the local
  view workspace if applicable, otherwise hidden. An explicitly saved value (including false) takes
  precedence over the workspace for that document. This entry is never emitted by MSPDI export
  and does not change task data or scheduling. Older readers that do not recognize this extra entry
  preserve it without using it.
- `microproject/gantt-drawings.json` — optional lines, rectangles and text boxes of the Gantt chart. Each entry names its
  anchor task (`taskUid`) and bar end (`anchor`: `START` or `END`). `x` is the distance along the timescale from that bar
  end, and `y` is the distance down from the top of the anchored task's row, so a drawing stays with its task when rows
  collapse, move or change height. `width`, `height`, ARGB `lineColor`/`fillColor` (`0` = no fill) and `text` complete it.
- `microproject/visibility.json` — hidden task identities (optional)
- `microproject/task-splits.json` — manual/generated split contours and optional manual-leveling date provenance
- `microproject/task-leveling-options.json` — per-task split and assignment leveling switches
- `microproject/task-text-styles.json` — per-task font family, size, color, and style flags
- `microproject/task-schedules.json` — project/task calendar definitions and schedule fallback snapshots
- `microproject/baseline-profiles.json` — baseline task/assignment profiles and fixed-cost calendars
  Version 2 lists every distinct calendar once, as `calendars: [{"id": <int>, "calendar": {...}}]`, and the
  uses refer to it: `fixedCostCalendarRef` of a task slot, and `calendarRef` of a profile and of a rolled-up
  fixed cost. Calendars share an id only when their whole definitions are equal; a name alone never merges
  them. Reading refuses a duplicate id or definition, a reference to a missing id, an inline calendar next to
  a reference and an unreferenced definition. Version 1, which repeats the whole definition at every use,
  remains readable and is still written for a project without baselines, so that earlier releases can open it.
  Releases that know only version 1 refuse to open a file with a version 2 entry.
  A task slot may carry `unassigned: {"start": <ms>, "finish": <ms>, "work": <ms>}`, the baseline work set
  while no resource was assigned. It is written only for a task that has resources now and whose baseline
  still has that share; `content.xml` has no assignment row for it then. An unassigned task states the same
  values as the baseline of its unassigned assignment in `content.xml` and needs no member. The member is
  optional and additive: earlier releases read the members they know by name, ignore it and drop it when
  they save. A file without it opens as before. `content.xml` of an MPO does not state it as task
  `Baseline/Work`, so the share is never counted twice.
  A standalone MSPDI file states it through the task `Baseline/Work` element, written for such a
  non-summary task with the sum of the exact unassigned share and the work in the emitted assignment
  labor baselines (excluding material and cost resources). This uses the shared MSPDI duration formatter, including fractional seconds, rather than
  rounding the task aggregate independently. On reading a standalone file, any positive residual of
  a non-summary task's explicit `Baseline/Work` beyond its stated labor assignment baselines (scalar first,
  timephased rows when absent) is kept as an unassigned
  share, spread from the baseline start to the baseline finish; an external file does not establish
  which historical resource owned that residual. A summary's
  `Baseline/Work` is a roll-up and is never read as a share.
- `microproject/assignment-leveling-splits.json` — generated assignment split ownership and source-contour provenance
- `ccpm/history.jsonl` — persisted CCPM status observations and audit retractions, one JSON object per line.
  Observation entries use `kind="observation"` and stable `id`; retractions use
  `kind="retraction"`, refer to that id, and retain the actor, time, and required reason.
  Older id-less observation entries remain readable and are assigned a deterministic id on import.
- unknown extra entries are preserved verbatim on round-trip

## Version policy

`formatVersion` is `major.minor`:

- `ccpm/history.jsonl` is optional project metadata. Older `.mpo` files without it
  remain readable and import with empty CCPM history; current writes include the entry.
- A format change may update `formatVersion` and all checked-in samples/fixtures together.
- Missing or malformed `formatVersion`, an unsupported major version, or malformed
  present CCPM history is rejected.
- MPOF 2.x, 3.x, 4.x and 5.x require a checksummed exact dependency-lag sidecar whose link identities
  must match `content.xml`.

## CCPM plan generations (MPOF 5.0)

A project with an active or archived plan writes a checksummed `ccpm/generations.json`.
A child that requires 5.0 also requires a 5.0 container. The manual actual-cost marker and historical
assignment protections still apply. Other files keep their previous profile. When opening versions 1–4,
retain settings and observations without inferring missing historical dates from the current schedule.

The JSON root has integer `version` 1, a `calendars` table, optional `active` plan and `archived` list.
Each plan has a unique UUID, a project calendar reference, the baseline including resource scope and buffers,
and activities with stable IDs, names, planned dates, working durations, constraints, slack, calendars,
dependency kinds and lags, and resource-order links. Schedule dates use the model's GMT milliseconds.
Active IDs follow the exported project IDs. The active baseline must agree with `settings.xml`.
The baseline's required UUID `observationId` retains the original observation key across task and
resource ID remapping, including repeated saves. This key is distinct from the plan generation UUID.
An archive retains its own IDs, actual starts and finishes, observations and retractions at closure.
Current history remains in `ccpm/history.jsonl`. Earlier observation IDs distinguish generations even
when the baseline values coincide. Reconstructed charts are derived data and never create observations.

Reject unsupported schema versions, inconsistent baselines, duplicate identities and invalid references
before admitting the document. The archive and entry size limits apply to this data.

## Evolving the format

The supported-version policy is centralized in `MpoFormatVersion`. The reader accepts
MPOF 1.x, 2.x, 3.x and 4.x, including files from earlier microProject releases, and additive minor
revisions within each supported major. When this format changes, update the schema,
checked-in samples, fixtures, and documentation together without dropping reads for
supported earlier MPO files. Older 1.x readers reject 2.x rather than opening and
re-saving exact values they do not understand.

Saving rewrites an ordinary project in the current standard layout (2.0).
For historical flat assignments whose recorded dates and totals cannot be reproduced
from the original calendar, the writer uses 3.0 instead. This is a required capability,
not an additive extension: a 2.x reader would recalculate away historical work on open.
Existing 2.x readers reject 3.x before opening the project.

Only 3.x carries the required, manifest-checksummed
`microproject/historical-flat-source.xml`, the unmodified MSPDI snapshot of the
recognized original. The writer sets **both** manifest and metadata versions.
Missing, unrecognized, or inconsistent provenance is rejected, as is a profile
marker on 1.x or 2.x. The first import recognizes the original content by digest
without changing the source file. The model keeps recorded date bounds and
Work, ActualWork and RemainingWork as scalar values, not inferred calendar
buckets. On Save As and reopen the historical assignment rows in `content.xml`
must agree with the source. Additional tasks remain ordinary editable tasks.

Entry schemas and names may evolve; readers preserve unknown extra entries and
write only the version they explicitly support. This does not narrow the
supported earlier MPO reader-compatibility policy above.

The implementation lives in `com.microproject.exchange.MpoFileImporter`
(see `MpoFileImporterTest` for round-trip and validation coverage).

## Observed application and payload generations

The `formatVersion="1.0"`, `2.0`, and `3.0` container generations are distinct from
`meta.xml`'s `applicationVersion`. MPOF first appears in the checked-in
previous-release cohort at application `0.0.23` (source commit
`b1141909de51d1a4841aa651ad4769d6dde63450`). The fixed-schedule archive and
the representative tagged-writer archive add source evidence for application
`0.0.24` (`v0.0.24.1265`, source `8404a6c3a15eeda8bc32e06d92cda11cb2fd52af`).
The earlier released raw-row baseline-cost probe was written at
`144675b75`; it remains a separate migration probe, not a general schedule
fixture. These cohorts do not prove every patch release or build combination.

Payload entries also have independent schema generations. The task split v1
record gained manual and leveling interval ownership and manual-leveling dates
in `e3ca33cbf`; records without provenance treat existing intervals as manual.
The task schedule v1 sidecar, introduced by `abb392ba4`, stores project/task
calendar definitions and snapshots; when absent, the MSPDI import supplies
calendar and schedule fallback. Assignment-leveling split v1 was upgraded to
v2 with `sourceContourMatchesGenerated` by `ab2f63ce5`; v1 remains readable
without that marker. Baseline profiles first appear at `8967bcc18`; task text
styles at `e48cfff0d` with validation hardened at `03cadf604`. The v0.0.24.1265
fixture exercises the non-empty layout, visibility, split, leveling-options,
text-style, schedule, and baseline-profile entries. It carries an empty v2
assignment-leveling entry; non-empty v2 contour provenance is covered by the
current synthetic round-trip/version probes, not by that historical cohort.

`MpoHistoricalFixtureTest.missingTaskScheduleEntryAndCalendarFieldsFallBackToMspdi`
is explicitly synthetic: it checks both a missing task-schedules entry and a
v1-shaped entry whose schedule values remain while project/task calendar
definitions are removed. It does not relabel the manipulated archive as a
historical writer output. The current test matrix also covers split provenance
fallback and assignment-leveling v1 compatibility.
