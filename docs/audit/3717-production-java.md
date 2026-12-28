# Production Java audit: #3717 / #2283 (checkpoint)

**Status: incomplete.** This checkpoint inventories every tracked production
Java file and distinguishes a reviewed operation from an unreviewed file.
It is not completion of #3717, a license classification, or a compatibility claim.

## Exact scope and method

- Audited master commit: `a355c1df4e2399288c174747c8dff388041eb668`
  (tree `b2780dcb1029224eacd10e33ba91d96eaaeea6d8`).
- The production Java tree is identical to
  `7a895cd7df59e0191d4b57b95fada2f6484b1b08`, at which the existing
  `scripts/audit/inherited_java.py --revision HEAD` comparison was run.
- Comparison baseline: `ea2f9e6edd9040e8edc86f0bb058bb68d323666a`.
  The scanner examined 1,899 baseline files and 1,507 current files; 530
  current paths had matches, yielding 603 baseline/current pairs.
- A shared fragment is a review lead, not proof of a defect or origin.
  Absence of a match does not establish independent implementation.
  The comparison ignores non-code tokens, uses sampled 50-token windows
  and can miss short or substantially modified code.

| Module | Tracked files | Paths with candidate matches |
|---|---:|---:|
| application | 12 | 0 |
| contrib | 7 | 1 |
| core | 694 | 310 |
| exchange | 150 | 24 |
| reports | 13 | 2 |
| ribbon | 10 | 0 |
| ui | 621 | 193 |
| **Total** | **1,507** | **530** |

[Path ledger](3717-production-java.tsv) records one row per production
source file. Both set differences against the pinned git tree and duplicate
path count are zero. Reproduce with Python from the repository root:

```python
import csv, subprocess
revision = "a355c1df4e2399288c174747c8dff388041eb668"
tracked = set(subprocess.check_output(
    ["git", "ls-tree", "-r", "--name-only", revision], text=True).splitlines())
tracked = {p for p in tracked if p.startswith("modules/")
           and "/src/main/java/" in p and p.endswith(".java")}
with open("docs/audit/3717-production-java.tsv", encoding="utf-8") as f:
    rows = list(csv.DictReader(f, delimiter="\t"))
paths = [r["path"] for r in rows]
assert len(tracked) == len(paths) == len(set(paths)) == 1507
assert tracked - set(paths) == set(paths) - tracked == set()
```

### Classification rules

- `INTEGRATED`: the named operation already delegates to the shared owner.
- `RETAIN`: retain the **named operation** and contract; not an assertion
  about every method in that file.
- `REWRITE`: concrete follow-up for the named operation, linked below.
- `MIXED`: reviewed operation must be separated from residual methods.
- `DECISION_PENDING`: a specific decision must follow further call-site,
  behavior, or persistence evidence.
- `UNREVIEWED`: caller/history/contract not yet reviewed; no disposition is
  inferred from scanner output.

Current ledger: 3 integrated, 5 retain, 3 rewrite, 9 mixed, 9 decision
pending, **1,478 unreviewed**. These counts describe review progress, not
the number of outstanding bugs. The ledger must be rebased and reconciled
against later production changes, rather than silently rewriting the
baseline revision.

## Reviewed operation groups and follow-up decisions

| Scope | Actual callers / evidence | Contract and next work | Regression evidence / tracking |
|---|---|---|---|
| calendar-ranges | ContribIntervals and Intervals derive from CalendarRanges; JXXMonthView and ChangeWorkingTimeDialogBox own the selection | Single additions merge touching closed endpoints, snapshot addAll preserves separate ranges, UI snapshot copies CalendarInterval values. Keep shared implementation rather than a second merge loop. | ContribIntervalsTest, IntervalsTraversalTest, CalendarInstanceTest; #3718 closed |
| summary-conversion | Field.getSummarizedValueForField uses the visitor result then ClassUtils.doubleToObject; exactly one production call. Field.build boxes primitives. | Keep boxed narrowing, Double identity, exact existing domain factory behavior, null and unsupported type behavior. Move only this operation to a field-local owner, not the MPXJ enum converter. Existing encoded-long-to-double rounding is not repaired by this refactor. | SummaryVisitorFactoryTest, FieldGroupDurationTest, remaining ClassUtils suites; #3755 |
| exchange-integer | MpxTaskConverter -> MpxPriorityConverter -> MpxIntegerValueConverter; separate MPXJ priority/accrual factories | Integer IDs must round-trip; subclass only supplies external ID/value factories, common from/to already final. No duplicate conversion layer. | MpxIntegerValueConverterTest |
| report-metadata | ReportDataSource -> DataSource.getFieldValue -> DecoratedField -> Configuration lookup | Preserve metadata markers, suffix, formatted vs raw path and existing malformed-delimiter exceptions. Do not silently choose an unrelated field. | DecoratedFieldTest |
| paint-mask | TexturedShape and GanttRenderer create recolored PredefinedPaint from a pattern | Built-in names and nine exact pixel masks stable. Public constructor aliases caller array; recoloring after caller mutation diverges from original texture. Capture pattern once at construction. | ShapeRegistryTest, PredefinedShapeCopyTest, TexturedShapeRendererTest; #3752 |
| stable-drawing-data | configured GanttRendererSupport resolves PredefinedShape names; Colors constants registry | 1,664 matching tokens in Colors and 1,136 in PredefinedShape are mostly catalog data. Preserve 151 color names, identity, geometry and safe copy semantics. Residual rendering ownership remains to review. | ShapeRegistryTest, PredefinedShapeCopyTest |
| report-array-ownership | ReportModel columnWidths and ReportLayout Segment widths | Both constructors and accessors copy input/output arrays; not affected by the paint-array alias bug. Preserve layout, report rows and PDF/CSV semantics; detailed report path audit remains. | ReportRenderingTest, ReportTextLayoutTest |
| shared-calendar-display | JXXMonthView + CalendarViewDialogBox use CalendarRenderingSupport; JXXMonthView + AlternativeCalendarDisplay use YearMonthText | One rendering policy and one locale-aware month formatter. Preserve selected-range behavior and locale labels. | CalendarMonthTitleOrderTest |
| calendar-widget | JXXMonthView remains maintained selection widget | Review previous dependency evaluation #192/#1978 before proposing a replacement. Must cover multiple/week selections, keyboard interaction and native Windows drawing. | CalendarInstanceTest, CalendarMonthTitleOrderTest; no new native GUI evidence |
| date-span-identity | DateSpan used by ContribIntervals and JXXMonthView | Keep current UID, null-to-minus-one conversion and endpoint/equality behavior until stored references have been inventoried. | ContribIntervalsTest; #243 |
| script-registration | ScriptConfiguration implements ClassResolverFilter; Digester creates it through string registration. ScriptRunner is an interface, not another runtime algorithm. | Search found no other typed runtime canBeResoved caller, but reflective/configuration registration is still live. Decide product scope before pruning; no automatic unused classification. | ScriptConfigurationTest, ConfigurationBeanContractTest |
| menu-accelerator | MenuManager -> ExtMenuFactory -> MenuFactory.createJMenuItem -> toKeyStroke | Legacy parser accepted malformed strings and bound wrong shortcuts. Validate full modifier/key token syntax, use Swing KeyStroke conversion, retain actual 24 resource bindings, separate bare F1 behavior. | MenuKeyStrokeParsingTest; #3759 |
| print-margin-policy | PageSetup paper selector and width/height listeners use two fixed-margin methods; margin editor uses a distinct fixed-size method; print service limits come from ExtendedPageFormat | First two duplicate normalization of negative/excessive margins. Third must retain old-margin rollback, orientation conversion, and Big Page adaptive sizing, not use same fallback indiscriminately. Custom-height 0 has now been reproduced: actual custom paper choice and JFormattedTextField.commitEdit leave the EDT looping at PageSetup.java:814 (10s bounded process; thread dump confirmed). Reject unrepresentable/invalid dimensions before mutation and consolidate the two fixed-margin normalizations, preserving distinct fixed-size behavior. | PageSetupSettingsTransactionTest, PageSetupPrintServiceOptionTest, PageSetupDialogGuiAcceptanceTest; prior #1688/#1696, #3767 |
| persisted-duration | Duration bit encoding, exchange adapters and schedule arithmetic | Keep encoded flags, units and old files. Separate runtime typed representation vs wire format; no removal based on token count. | DurationEncodingTest, MpxDurationConversionTest; #1876 |
| persisted-custom-fields | CustomFieldsImpl serialize and clone | Preserve wire order, copy semantics, dirty generation and save behavior. Need fixture-backed migration before reducing code. | #2553 regression and exchange fixtures |
| earned-value | EarnedValueCalculator domain arithmetic | #1854 already fixed divide-by-zero; remaining arithmetic is not necessarily duplicated. Separate evaluation from views/formatting and preserve baseline and calendar selection. | docs/audit/2283-earned-value.md, #1854 |
| resource-facade | ResourceImpl delegates resource rates/calendar/identity to GlobalResource | Inspect whether alternate owners mutate the same state. Do not remove delegates by signature similarity; preserve linked/resource-pool ownership. | resource and assignment regression suites; decision pending |
| graph-input | GraphInteractor mouse routing | #2071/#414 implemented typed gestures/common routes; remaining behavior must preserve popup owner, selection, physical drag/drop and navigation before consolidation. | gesture and GUI acceptance; decision pending |
| print-sheet | SpreadSheetParamsImpl print page geometry and mutable renderer snapshot | Keep print rendering independent from live sheet state; prior print fixes #3227/#3228 must not regress. | print/preview GUI acceptance; decision pending |

## Evidence and limits

A direct JDK 25 compilation of all 1,507 current production sources and
focused direct JUnit runs verified the reviewed slices. Paint candidate:
33 related tests across the six named class families passed. Summary
conversion candidate: 34 tests passed; identical direct boundary tests
passed against the original helper as well. Menu accelerator candidate:
13 tests passed, including the actual menu construction route and all 24
native resource rows. Ten of those 13 failed against the original parser.
This is source/Swing evidence, **not** the complete hosted Gradle/Windows
GUI or installed application test. The implementation candidates are
tracked in their own issues, not included in this documentation change.

## Remaining work and order

1. Land the independent, characterized defects and rewrites (#3752,
   #3755, #3759, #3767) only after distinct review and required CI.
2. Investigate the specific print margin policies, resource ownership,
   graph input, and script registration decisions above. Add linked
   implementation issues only where evidence establishes scope.
3. Partition the unreviewed set by actual module/package responsibility,
   identify calling/registration routes and persistence boundaries, and
   characterize the operation before deciding rewrite/integration/retain.
   Prioritize scheduling, document open/save, transaction and command
   ownership first; then field/view adapters and layout; separate catalogs,
   interfaces, and opaque external/wire data.
4. Reconcile every path/operation with #2141 and #2283 child work. Update
   the pinned master, path-set check and disposition evidence at each
   checkpoint. Retain all attribution and applicable license notices.
5. Only close #3717 when every pending operation has an evidence-based
   disposition; only close #2283 after its separate implementation and
   installed-distribution exit gates are met.
