# Exchange format inventory

**Scope/source check:** 2026-12-08. The bounded #796 gate evidence below was
recorded in October 2026, including tested tree `8481f4dfc`. The current
support status is separate from those historical runs. This inventory is not
a full Microsoft Project interoperability claim. Named tests are evidence
references, not new Microsoft Project desktop runs.

For the canonical M0 status, owner, source/applicability, and remaining-gap
register, see [MSP standard command and format inventory](MSP_STANDARD_COMMAND_INVENTORY.md).

## Reader and writer paths

| Format / direction | Handler | Contract, concrete evidence/version, and remaining gap (owner) |
|---|---|---|
| MPP read | MPXJ `MPPReader` via [`MspImporter`](../modules/microproject_exchange/src/main/java/com/microproject/exchange/mpx/MspImporter.java) | Fixed Project-origin fixtures cover MPP8/9/12/14: MPP9 ten-interval/55h contour, Project 2003/2007 eight task-link pairs, Project 2013 `MUST_START_ON` (2006-08-23), and Project 2019 links, assignments, calendars, and baseline slots 0/1/10 ([fixture manifests](../modules/microproject_exchange/testdata/mpxj/README.md)). `MpxExportTrackingTest` compares those literal contracts after MPP import and MPO reload, including MPP-derived baseline reload. It also asserts clear failure for truncated OLE and valid OLE with unsupported MPP99 token before parsed/model publication. Calendar periods are document-derived from Microsoft DayType/DayWorking/WorkingTime documentation, not measured in MSP. Derived DayType.WORKING over a nonworking parent with no effective intervals, calendar exceptions, and constructs absent from these fixtures remain unverified. Other builds (including Microsoft 365 and Project 2024) are also unverified. Owner: #917. |
| MPP write | ProjectWriterFactory selects the binary Mpp14Writer. | **EXPERIMENTAL** via Save As or [exportMpp14](#mpp-write-feasibility). New files only. MPO remains native/default. |
| MPX read | MPXJ `MPXReader` via `MspImporter` | Registered reader; no fixed semantic manifest identified. Coverage unverified. Owner: #921. |
| MPX write | MPXJ `MPXWriter` via `ProjectWriterFactory` | Registered writer; no fixed semantic manifest identified. Coverage unverified. Owner: #921. |
| Microsoft Project XML / MSPDI read | MPXJ `MSPDIReader` through `MspImporter`; `.xml` also has the established `.pod` fallback path | Specific test sources: [`MpxExportTrackingTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/serialize/MpxExportTrackingTest.java), [`MpxCustomFieldsConverterTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/mpx/converter/MpxCustomFieldsConverterTest.java), and [`MpxResourceConverterTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/mpx/converter/MpxResourceConverterTest.java). Baseline scalar input is checked-in [`Assignment Baseline Scalars.xml`](../modules/microproject_exchange/testdata/Assignment%20Baseline%20Scalars.xml); elapsed-duration, timephased, and availability cases are literal/in-test, not separate external golden files. AvailabilityPeriod XML read, MPO persistence, MSPDI reimport, missing AvailableUnits, and overlap rejection have focused coverage. Future/historical baseline timephased work preserves current task and assignment dates, work, and constraint. Broader schema/version coverage remains incomplete. Owner: #918. |
| Microsoft Project XML / MSPDI write | `MSPDISerializer` → MPXJ `MSPDIWriter` | [`MspdiDurationFormatContractTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/mpx/converter/MspdiDurationFormatContractTest.java) checks all ten working/elapsed DurationFormat codes through XML/MPO/reimport. [`MspdiBaselineMatrixContractTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/mpx/converter/MspdiBaselineMatrixContractTest.java) checks task and assignment scalar baseline slots 0–10, explicit zero and no-baseline controls, work/cost TimephasedData type IDs, and future/historical date independence across XML/MPO round trips. [`MpxExportTrackingTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/serialize/MpxExportTrackingTest.java) retains focused assignment-only, cost-only, omitted-work, contour, and selected baseline lifecycle cases. Literal/in-test manifests; no general XML parity claim. Owner: #918. |
| POD (legacy) read | [`LocalFileImporter`](../modules/microproject_exchange/src/main/java/com/microproject/exchange/LocalFileImporter.java): frozen Java object stream first, then legacy embedded/plain XML recovery | Fixed samples: [`June_1_sample.pod`](../samples/June_1_sample.pod), [`Commercial construction project plan.pod`](../samples/Commercial%20construction%20project%20plan.pod), and [`Commercial construction project plan2.pod`](../samples/Commercial%20construction%20project%20plan2.pod). [`PodDescriptorInventoryTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/PodDescriptorInventoryTest.java) compares these descriptors with [`pod-descriptors.txt`](../modules/microproject_exchange/src/test/resources/com/microproject/exchange/pod-descriptors.txt); [`PodRoundTripTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/PodRoundTripTest.java) has fixed sample import assertions. Frozen import-only wire contract. Owner: #920. |
| POD (legacy) write | Internal recovery may still use `LocalFileImporter` for frozen POD payloads | Not a user Save format. The frozen legacy import contract is unchanged; no new POD write contract. |
| MPO (`.mpo`) read | [`MpoFileImporter`](../modules/microproject_exchange/src/main/java/com/microproject/exchange/MpoFileImporter.java) archive validation/extraction; content decoded through `MicrosoftImporter` | Container `formatVersion=1.0` is distinct from application/payload generations: fixed reader cohorts are app 0.0.23 and actual tagged writer v0.0.24.1265; the 0.0.24 fixture has literal dates/calendar/duration/constraint/progress/link/resource/assignment and non-empty native layout, visibility, task splits, leveling options, text style, schedule and baseline profile entries. [`MpoHistoricalFixtureTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/MpoHistoricalFixtureTest.java) verifies import and current-MPO reopen plus a synthetic missing-schedule-sidecar/MSPDI fallback. Assignment-leveling v1→v2, split-without-provenance, and baseline-cost remain separate bounded probes. Cohorts do not prove every patch build or arbitrary future minor versions; see [MPOF schema and generation inventory](mpof/MPOF.md) and [fixture provenance](../modules/microproject_exchange/testdata/mpo/README.md). Owner: #919. |
| MPO (`.mpo`) write | [`MpoFileImporter`](../modules/microproject_exchange/src/main/java/com/microproject/exchange/MpoFileImporter.java) archive/container writer | Authoritative native format and default save target. Opening a supported older MPO leaves it unchanged; an explicit native save writes this build's latest MPO format (MPOF 1.0). Container/checksum/transaction and persisted layout/native-payload assertions are in [`MpoFileImporterTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/MpoFileImporterTest.java) and [`MpoHistoricalFixtureTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/MpoHistoricalFixtureTest.java). Save/reload and failure/cancel/overwrite refusal are distinct evidence layers. Owner: #919. |
| XLSX read | `MicroProjectXlsxReader`; native payload first, MSPDI sheet fallback through MPXJ | [`externalXlsxSummaryFallbackPreservesHierarchyUnitsAndProgress`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/XlsxSupportTest.java) asserts hierarchy, progress, units, zero/omitted units; [`microsoftAndDirectMspImportUseTheSameNativeXlsxPayload`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/XlsxSupportTest.java) asserts schema-3 native payload equivalence. These are in-test fixture constructions, not separate checked-in external golden files; no general XLSX parity claim. Owner: #921. |
| XLSX write | `MicroProjectXlsxWriter`; native payload plus MSPDI worksheet | Native microProject payload schema 3 has focused same-payload/import assertions in [`XlsxSupportTest`](../modules/microproject_exchange/src/test/java/com/microproject/exchange/XlsxSupportTest.java); fixtures are constructed in-test, not separate external golden files. No general external XLSX parity claim. Owner: #921. |
| GNOME Planner (`.planner`) read | MPXJ `PlannerReader` via `MspImporter` | GNOME Planner, not Microsoft Planner; reader is registered but no fixed semantic manifest found. Owner: #921. |
| GNOME Planner (`.planner`) write | MPXJ `PlannerWriter` via factory | Writer is registered but no fixed semantic manifest found. Owner: #921. |
| PMXML read | No reader path found in `MspImporter` | Unsupported/unverified import; not advertised by desktop Open chooser. Owner: #921 (classify). |
| PMXML write | MPXJ `PrimaveraPMFileWriter` via factory | Internal factory registration only; not advertised by desktop Save chooser and no semantic contract found. Owner: #921 (classify). |
| JSON read | No reader path found in `MspImporter` | Unsupported/unverified import; distinct from MPO container JSON and not advertised by desktop Open chooser. Owner: #921 (classify). |
| JSON write | MPXJ `JsonWriter` via factory | Internal factory registration only; not advertised by desktop Save chooser and no semantic contract found. Owner: #921 (classify). |
| SDEF read | No reader path found in `MspImporter` | Unsupported/unverified import; not advertised by desktop Open chooser. Owner: #921 (classify). |
| SDEF write | MPXJ `SDEFWriter` via factory | Internal factory registration only; not advertised by desktop Save chooser and no semantic contract found. Owner: #921 (classify). |

The desktop Open chooser advertises MPO, POD, MPP, MPX, XML, XLSX, and GNOME
Planner; the Save chooser offers MPO, XML, XLSX and experimental MPP (the last two export copies). MPO is the
default/native save format. Lower-level factory registrations for MPX, PMXML,
Planner, JSON, and SDEF are not desktop-advertised contracts. POD remains an
Open format, not a user Save format.

Ordinary Save and close-time Save for import-only MPP/MPX/Planner sources now
ask for a writable target and suggest MPO. Cancelling retains the source path
and dirty state; successful saving associates the document with the MPO target.
Save As for XML, XLSX, MPP, MPX, Planner, and legacy POD sources also defaults
to MPO; the Save chooser still permits explicitly selecting XML or XLSX for
external export. MPO remains the default native format, and POD remains an
import-only format whose wire contract is frozen.

## MPP write feasibility

The application pins MPXJ `16.12.0` in [the Gradle version
catalog](../gradle/libs.versions.toml). MPXJ's [format
matrix](https://www.mpxj.org/supported-formats/) and [FAQ](https://www.mpxj.org/faq/)
describe MPP as read-only; MSPDI XML has read and write support. The
[repository writer factory](../modules/microproject_exchange/src/main/java/com/microproject/exchange/ProjectWriterFactory.java)
registers MPP, MPX, XML, PMXML, Planner, JSON, SDEF and XLSX.
`ProjectWriterFactoryTest` checks the binary writer selection: a `.mpp` extension
cannot silently select another writer. Historical #796 evidence at the October
2026 gate used the supported directions at that time and does not establish
MPP writing.

[The #2187 investigation](work/issue-2187.md) found no ready-to-ship writer.
The independent MPP14 prototype uses the existing Apache POI dependency to
build a fresh [compound file](https://learn.microsoft.com/en-us/openspecs/windows_protocols/ms-cfb/53989ce4-7b05-4f8d-829b-d08d6148375b).
It requires no Project installation, service or binary template. The
[Project 2019 fixtures](../modules/microproject_exchange/testdata/mpxj/project2019/README.md)
provide independent examples for links, assignment progress, calendars and
baselines. The experimental command accepts local MPO, MPP and MSPDI XML files.
Run from the repository root with absolute paths and a new destination.

```powershell
.\gradlew.bat :microproject_exchange:exportMpp14 --args="'C:/work/input.mpo' 'C:/work/output.mpp'"
```

The exporter builds a new binary document. Before publishing it, Mpp14Audit
decodes the emitted task and dependency tables directly through POI. It checks
row boundaries, dates, progress, dependency multiplicities and lag against the
converted model. This decoder covers only our output layout. MPXJ then reads
the bytes and checks task names, dates, parents, dependency endpoints and
types, resource names and assignment identities against the converted model.
It also checks Text1–30 and Flag1–20 on tasks, resources and assignments,
and Number1–20 on tasks and resources. An unset number may read back as zero.
The writer rejects embedded NULs and malformed UTF-16 in encoded text,
and non-finite amounts in work, cost, rate and numeric custom fields, before
writing the destination. This includes overflow during currency scaling.
A resource unique ID outside 1 to 65535 gets the lowest free ID in the exported
file only. The MPXJ reader takes 16 bits of that ID from a resource record, and
ID 0 belongs to the unnamed resource row that Project writes first. Assignments
and calendars follow the new ID, and the open project keeps its own. Duplicate
IDs and more than 65,535 resources are refused before writing. The read-back
also compares the calendar of each resource. Mpp14ResourceIdsTest covers these
cases with MPXJ. Behavior in Microsoft Project is not measured.
Those checks cannot detect losses during import or model conversion.
`Mpp14ExportTest` also reopens edited output through microProject.
The writer encodes scalar task and assignment baselines 0–10, selected custom
fields, dated working weeks and calendar exceptions. MPP14 imports retain
the original view, table, filter and grouping streams and the base font table.
These preserve existing Gantt formatting, including bar styles, fonts and
timescale settings. The exporter does not translate microProject UI changes
into new Project views. VBA, command bars and embedded objects are excluded.
For MPP9 and MPP12, the converter maps legacy view records and table
columns to MPP14. MppLegacyViewsTest compares view and table names,
column fields, widths and titles. The legacy numeric Duration column
maps to Scheduled Duration. MppLegacyGanttTest also checks the bar styles,
individual overrides, label fields, font and grid settings, nonworking time,
progress lines and three timescale tiers after an intermediate MPO save.
The tested user-visible settings follow Microsoft's documentation for
[Gantt bars](https://support.microsoft.com/en-us/project/format-the-bar-chart-of-a-gantt-chart-view)
and [timescale tiers](https://support.microsoft.com/en-us/project/change-the-timescale-in-a-project-view-in-project-desktop).
MppLegacyFiltersTest compares named task and resource filters, logical
expressions, automatic filters, group clauses, order and intervals.
See [filtering](https://support.microsoft.com/en-us/project/filter-tasks-or-resources)
and [grouping](https://support.microsoft.com/en-us/project/group-tasks-or-resources).
The byte layouts are inferred from the fixtures and MPXJ readers.

The comparison covers file properties. It does not establish identical
rendering or filter execution in Project Desktop. The MPP14 reader exposes
an empty top tier and grid when a two-tier source omits them. The Duration
column font can reference Duration Text in the new layout. The group-on
code is one byte in the MPP14 reader, so higher bits cannot be verified.
Down-saved MPP9 files with 230-byte grouping rows can expose additional
indexed groups after conversion. The legacy reader assumes 110-byte rows.
A local MPO save and reload before MPP14 export preserved all four views
and tables in mpp9timephasedsegments.mpp and the single view and table
in task-links-project2007-mpp12.mpp.
A local MPXJ round trip of samples/sampledata.mpp retained 146 tasks,
159 assignments and one view.

Regular assignment work is encoded as actual and remaining intervals.
When a task in progress is split, the exporter keeps completed work
and places the remaining contour into the available working periods.
Mpp14SplitTest checks a ten-interval MPP9 contour across a new gap.
Overtime has separate totals and actual intervals. MPXJ derives remaining
overtime from remaining regular work and the overtime balance. Edited
overtime is apportioned by progress. Mpp14OvertimeTest checks two gaps
over two saves and unequal actual overtime intervals after a rename
and a new split in the remaining work.
The writer reads the result back with MPXJ and compares nonzero intervals
and overtime totals before publishing. Exact imported assignment profiles
are transient. Baseline contours and complex rate tables can be lost.
Non-hourly work rates are normalized using project calendar settings.

The writer encodes weekly, monthly and yearly rules and daily intervals.
Consecutive daily exceptions can read back as a single date range. Working-day
only and multi-year patterns are expanded to individual exceptions. A working
day can have up to five intervals with whole-minute precision.

Keep the original. Do not use this output as the sole copy or assume Microsoft
Project can open it.

Run the standalone checks without installing Project:

```powershell
.\gradlew.bat :microproject_exchange:test --tests "*Mpp14*" --tests "*MppLegacy*" --tests "*MpoMpp*" --tests "*ProjectWriterFactoryTest" --console=plain
```

Mpp14CorpusTest imports 21 Project 2019 files and compares original and
exported MPP data through MPXJ. It checks task names (including Japanese
edits), dates, progress, selected custom fields and assignment counts.
The 19 matching Project XML files also provide an independent check of start,
finish, completion, cost, work, actual work and remaining work for 421 rows
including project summaries. The test parses the XML directly with DOM.
Task work, actual and remaining work, costs, duration and milestone state
are checked independently of assignment work. In particular, an unassigned
row can carry eight hours while its parent task reports zero. Explicit edits
to assignment work take precedence over the imported task work.
The project-properties fixture also checks title, descriptive metadata,
currency settings, GUID, two scheduling flags and an edited manager.
The corpus compares project start and fiscal start month, task actual dates
and summary dates, work, cost and completion. For imported projects with
a summary and ordinary tasks, the exporter rebuilds the summary from
top-level rows to avoid double counting nested totals. Duration uses
the default calendar. Completion is weighted by top-level durations.
This approximation is unverified for mixed calendars and nested progress.
The project start is restored only while the imported forward scheduling
boundary is unchanged. Missing actual dates can be recovered when the
task's start and completion still match their imported values.
The suite compares resource types, codes, labels, contact details and maximum units,
plus assigned resources' dates, units, work, actual work, remaining work and cost.
Seven files have no ordinary tasks. Optional versioned MPO entries retain
document properties, selected resource codes, types and units, and the
allowlisted view data (up to 16 MiB). Files without these entries still open.
Assignment custom text and flags, original regular-work binary blocks and the
distinction between missing and implicit unassigned rows remain transient.
Mpp14ViewsTest checks view and font preservation, including native reload.
Mpp14SplitTest checks two generations of a manual gap and MPP9 timephased
work. Mpp14CalendarsTest checks dated exceptions, work weeks and recurrence.
The MPP export restores source resource types for unchanged work resources.
This preserves the file field without providing material or cost scheduling
semantics in the editor. An explicit conversion to material uses the edited
unit and per-unit rate. These checks do not establish that Project Desktop
accepts the output.

The ten-generation regression begins with Project 2019's task-links MPP.
At every generation it checks 16 user tasks (UID, scheduled start and finish,
progress) and eight dependencies (endpoints, type and [lag in tenths of a
minute](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/linklag-element?view=project-client-2016))
against the paired XML parsed directly by the JDK. Separate negative tests
change progress and a record offset in otherwise readable containers.
This establishes bounded preservation, not acceptance by Project itself.

Before promoting export beyond experimental status, test Project open/save/reopen on recorded
Project Professional 2024 and Microsoft 365 desktop builds. Compare WBS,
calendars, links, resources and assignments, baselines, custom fields and
covered views; document losses. Never rename MSPDI XML to `.mpp` or treat a
successful export as a native save. MPO continues to carry native data.

## Current semantic coverage and known losses

- The pinned [MPXJ 16.12.0 MPPReader](https://github.com/joniles/mpxj/blob/v16.12.0/src/main/java/org/mpxj/mpp/MPPReader.java) dispatch table includes MPP file families 8, 9, 12 and 14. This is dependency decoding evidence, not semantic proof. Recorded application tests cover selected fields in Project 2003 MPP8, Project 2007 MPP12, MPP9, and MPP14; valid-OLE MPP99 and truncated OLE failures are tested at the importer boundary.
- MPP read: fixed tests cover MPP8/9/12/14 fixture families and selected task,
  hierarchy, calendar working periods, resource assignment, dependency/lag,
  baseline, and custom contour fields, limited to their literal fixture
  assertions. Project 2019 MPP-derived baseline duration/cost slots 0/1/10 are
  checked after MPO reload. Failure behavior covers a truncated OLE header and
  a valid OLE file with an unsupported MPP99 format token. Microsoft
  365/Project 2024 editions, other builds, calendar exceptions, and other
  constructs not represented in the fixtures remain unverified; these are
  not broad MSP parity claims.
- MPP read, tasks without resources: Project stores a placeholder assignment
  whose Work is duration-based (8 hours per day) and a task Work of 0 hours. An
  unsplit leaf task now opens with the task Work from the file, as the MSPDI path
  already did (#2900); `MpxExportTrackingTest.mppTasksWithoutResourcesOpenWithTheTaskWorkMicrosoftProjectStored`
  checks the Project 2019 MPP against Project 2019's own MSPDI save and the MPP9
  `splits9a.mpp` Task 1. Split tasks without resources still take the
  placeholder's work ([#2901](https://github.com/tetsuji16/microProject/issues/2901)).
- MPP write is experimental. Desktop round-trip evidence remains open. MPO is native;
  MPP read/import is a separate direction.
- XML: import/export supports task baselines 0–10 for start, finish, duration,
  and cost, plus assignment scalar baselines and bounded baseline work/cost
  timephased rows. `MspdiBaselineMatrixContractTest` fixes all task and
  assignment scalar slot expectations and independent work/cost type IDs for
  slots 0–10. `MspdiDurationFormatContractTest` covers working/elapsed
  DurationFormat codes 3/5/7/9/11 and 4/6/8/10/12 through XML/MPO/XML.
  Current schedule slot 11 is preserved separately. Literal MSPDI
  `DurationFormat=8` plus `PT48H0M0S` remains two elapsed days through XML
  import/export/reimport; this is document-derived from Microsoft's elapsed
  duration definition, not a claim about a physical MSP run. A zero-duration milestone retains
  its equal start/finish, while MPXJ omits an explicit zero duration element.
  Assignment baseline scalar Start/Finish/Work values transfer for slots 0–10,
  including assignment-only values that have no task-level baseline schedule.
  The task schedule remains absent in that case. MPXJ omits zero Work when
  writing, so the serializer restores an explicit zero Work element from the
  canonical assignment value before publishing XML. Literal XML tests cover
  missing Finish versus explicit zero Work, including a zero-only slot, and MPO
  save/reopen preserves nullable scalars. The DOM safeguard follows Microsoft's
  Assignment schema sequence: assignment ExtendedAttribute elements, Baseline
  records in ascending slot order, then local custom fields. It checks only
  direct same-namespace Work children and accepts any XML duration whose value
  is zero.
  `MpxExportTrackingTest.assignmentBaselineTimephasedWorkRoundTripsThroughMpoAndMspdi`
  also asserts assignment baseline timephased work and cost (XML types 4/5 and
  17/22/23), zero/missing distinctions, cost-only baselines, and MPO reload.
  `MpxResourceConverterTest.literalMspdiAvailabilityPeriodsRoundTripThroughModelMpoAndMspdi`
  tests literal MSPDI availability periods from XML decode through MPO and XML
  reimport, including bounded/unbounded periods, 0/25/50/150 percent, gaps,
  scalar MaxUnits fallback only when periods are absent, and typed malformed
  input rejection. This is a bounded timephased/availability contract, not full baseline
  interoperability. See Microsoft [Baseline
  element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/baseline-element?view=project-client-2016)
  and [Work element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/work-element?view=project-client-2016).
  Assignment ordering follows Microsoft's [XML Schema for the Assignments
  Element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/xml-schema-for-the-assignments-element?view=project-client-2016),
  which places assignment Baseline records after ExtendedAttribute and before
  the local custom-field sequence. Microsoft's [Type element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/type-element-multiple-parents?view=project-client-2016)
  defines the timephased Type enumeration; for this bounded mapping, work types
  are 4 for slot 0, 16 for slot 1, then +6 per slot, with adjacent cost types.
  Sources accessed 2026-10-13; these compatibility choices are document-derived,
  not results from a physical MSP run. Baseline rows stated under a Task (9, 18 + 6 per slot) or a Resource
  (7, 20 + 6 per slot) are kept on that owner for MPO and XML saves; they are not shown or added to any total.
- MSPDI indexed custom fields: `ExtendedAttribute/FieldID` is the identity used
  for local task/resource values; `FieldName` and `Alias` are not persisted by
  the current model. Microsoft distinguishes literal `Value` from lookup
  `ValueGUID` ([ExtendedAttribute element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/extendedattribute-element?view=project-client-2016),
  [custom-field data](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/custom-field-data-in-xml?view=project-client-2016)).
  The importer supports mapped indexed fields represented by `CustomFieldsMapper`
  and rejects unknown or malformed IDs, missing values, lookup GUIDs,
  conflicting duplicates, and assignment-level custom values before changing
  project state. Numeric Cost/Number literals must be finite decimal values;
  unexpected parsed MPXJ runtime types and non-finite numeric or duration values
  also fail instead of being skipped or rounded into a misleading result.
  Same-value duplicates are accepted. Alias persistence and lookup-value
  resolution remain unsupported. Duration parsing remains delegated to MPXJ's
  `DurationFormat` interpretation. Literal MSPDI Task and Resource
  XML tests cover Cost, Date, Duration, Finish, Flag, Number, Start, and Text,
  including MPO save/reopen. Field type numbers follow Microsoft's
  [CFType element](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/cftype-element?view=project-client-2016).
  The historical MPXJ 11.5.4 evidence used `DatatypeConverter.parseCustomFieldCurrency` /
  `printCustomFieldCurrency` path maps MSPDI currency values in hundredths; the
  literal test uses 1250/2250 for domain values 12.5/22.5. This is a pinned
  library conversion, not a general currency precision rule.
- Calendar date-only exception and dated work-week fields map by calendar day,
  independent of UTC, Tokyo, and Mexico City JVM defaults. The contract is
  recorded against a hand-authored MSPDI date fixture and the historical
  MPXJ 11.5.4 host-local `DateHelper.getDayStartDate` behavior.
- MPX: both directions are wired; no fixed semantic manifest or end-to-end
  contract was identified. Read/write semantics and supported version are
  unverified (#921).
- XLSX: native embedded payload schema 3 supports microProject round trips.
  `XlsxSupportTest.externalXlsxSummaryFallbackPreservesHierarchyUnitsAndProgress`
  asserts hierarchy, 40% progress, 50% assignment/resource units, and zero vs
  omitted units; `microsoftAndDirectMspImportUseTheSameNativeXlsxPayload`
  asserts schema-3 payload and equivalent task/document IDs. General XLSX
  parity and other versions are unverified (#921).
- GNOME Planner: reader and factory writer are wired, but no fixed semantic
  contract/version was found (#921). This is GNOME Planner, not Microsoft
  Planner; Microsoft Planner and cloud services are outside product scope.
- PMXML, JSON and SDEF: factory writers are internal registrations, not
  advertised Save formats; no readers or semantic contracts were found. Keep
  them classified as unadvertised/unverified, not supported product promises
  (#921).
- MPO: native/default save is format version 1.0. `MpoHistoricalFixtureTest`
  verifies selected fields from prior release 0.0.23 and literal schedule/work
  from a previous writer after reopen; `MpoFileImporterTest` covers persisted
  column widths/manual flags. These fixed fixtures do not prove acceptance of
  arbitrary future minor versions (#919).
- POD: legacy import-only target with frozen serialization; descriptor and
  import assertions are in `PodDescriptorInventoryTest` and `PodRoundTripTest`.
  Historical chooser/writer discrepancies were tracked in #920; internal
  recovery is not a user write contract. External-format tests
  must not replace native MPO or legacy POD fixtures.
## Recent verification evidence

- `MpxCustomFieldsConverterTest` covers all eight indexed categories for task
  and resource MPXJ objects and literal MSPDI task/resource fields, then checks
  MPO save/reopen. Negative cases cover unsupported/malformed IDs, missing
  values, ValueGUID, assignment values, and conflicting duplicates. Currency
  expectations use the pinned MPXJ MSPDI hundredths conversion.
- Focused lifecycle and assignment-only XML/MPO round-trip tests passed after implementation. Full verification command `:microproject_core:test :microproject_exchange:test --no-daemon --max-workers=1 --console=plain` completed successfully on 2026-10-12 (`BUILD SUCCESSFUL`, 43s).
- Physical Windows Robot acceptance passed on 2026-10-12 with JDK 25, Japanese locale, and UI scale 1. Command: `gradlew.bat :microproject_ui:installDist :microproject_ui:guiTest --tests "com.microproject.model.graphic.frames.RibbonExternalCommandGuiAcceptanceTest.robotSavesImportedMppAsMpoAndCancellationOrOverwriteRefusalKeepsSource" -PguiTestLocale=ja -PguiTestUiScale=1 --no-daemon --max-workers=1 --console=plain`. The route imports the checked-in MPP copy, verifies cancellation and overwrite refusal preserve the source, saves MPO, reopens it, then opens a fixed MSPDI XML copy and verifies assignment baseline slots 0/9/10 survive Save As MPO and reopen. The checked-in New Product MPP currently has no assignment baseline scalars, so its round trip is not counted as scalar baseline evidence. The test report is `modules/microproject_ui/build/reports/tests/guiTest/index.html`.
- The physical test first failed because it expected ordinary Save on an XML source to prompt for Save As; XML is a supported explicit export format and ordinary Save remains associated with that XML path. A later Save As attempt timed out at the save-completion assertion; the run did not record a modal owner/title, so it is not evidence of a window-ownership defect. The corrected route uses the explicit Save As command and native MPO default, and passed.
- The October 2026 gate did not use installed Microsoft 365 Project or Project 2024. The MSPDI behavior above is based on the linked Microsoft schema references, not an empirical MSP comparison. Broader assignment baseline contour semantics remain an open interoperability gate beyond the bounded work/cost fixture contract above. MPP writing was excluded from that historical gate; the current [experimental exporter](#mpp-write-feasibility) has separate tests.


### Manual actual costs: ownership and verification boundary

A project that enables editable actual costs may state an assignment total (including an
explicit zero). Keep it separate from “amount not stated”. A task's Actual Cost is also
a reporting total; subtracting the assignments does **not** prove that the difference
is an authored task-only charge. Never use a residual to manufacture an owner or a
daily curve.

MSPDI [period types and units](https://learn.microsoft.com/en-us/office-project/xml-data-interchange/xml-schema-for-the-timephaseddatatype-complex-type?view=project-client-2016)
identify type 6 as **assignment** actual cost. The period's Value is per time unit, not
necessarily the total for the full interval. Task, Resource, and Baseline are valid
containers for other period types, not substitutes for an assignment identity. In
manual mode, refuse a type 6 row there before publishing the document. Correctly
placed manual timephased amounts also remain unsupported; refusal is preferable to a
successful open that drops the periods. This makes no new native MPP compatibility claim.

To extend #4028, capture one independently authored Project desktop MPP and its XML
export, plus the visible grand total, task-only charge (if any), assignment amounts
and dated entries. Include a zero, an omitted amount, two unequal days, a partial
working day and an automatic-calculation control. Record the Project version, cost
settings and resource/task ownership, and check values after reopening the originals.
Only redistribute a share if the source identifies its owner and date interval.
Verify total, on-screen time periods, ACWP and reports against those independent
observations after XML import, MPO reopen and XML export. Preserve fractional currency
and distinguish missing from zero. A round trip that only matches microProject's own
writer is not this evidence.

The current manual-cost archive capability covers scalar values, not period ownership.
A future profile needs an explicitly registered version/capability that an older reader
must reject, including when nested in a subproject; do not silently extend the existing
scalar marker or assign a major version without coordinating concurrent format changes.
See also the [Microsoft Project actual-cost field semantics](https://support.microsoft.com/en-us/project/actual-cost-fields).
