# Production Java audit: #3717 / #2283 (checkpoint)

**Status: incomplete.** This checkpoint inventories every tracked production
Java file and distinguishes a reviewed operation from an unreviewed file.
It is not completion of #3717, a license classification, or a compatibility claim.

## Current source snapshot

The [path ledger](3717-production-java.tsv) inventories commit
`55c008193efeb2c34a7939d6bb1d5f51e248ebcd` (tree
`e23d0f2b1d76dd9b07cb27690db4287051b2f980`). It supersedes the
[original 1,507-path snapshot](https://github.com/tetsuji16/microProject/blob/55c008193efeb2c34a7939d6bb1d5f51e248ebcd/docs/audit/3717-production-java.tsv).
Compared with audited source commit `a355c1df4e2399288c174747c8dff388041eb668`,
40 paths entered and two left the inventory; two of these changes are
byte-identical relocations into contracts (GanttDrawing and TaskCommandResult).

Run `python scripts/audit/inherited_java.py --revision 55c008193efeb2c34a7939d6bb1d5f51e248ebcd --output pairs.csv`
with the historical revision `ea2f9e6edd9040e8edc86f0bb058bb68d323666a`
available locally. Against 1,899 baseline files, 525 of 1,545 current paths
matched, in 591 path pairs. The scanner samples 50-token windows, ignores
non-code tokens and misses short or rewritten code. A hit is not a defect
or proof of origin, and zero hits are not a classification.

| Module | Tracked Java | Matched paths | Not yet reviewed |
|---|---:|---:|---:|
| application | 12 | 0 | 12 |
| ccpm | 1 | 0 | 0 |
| contracts | 3 | 0 | 0 |
| contrib | 7 | 1 | 0 |
| core | 707 | 310 | 694 |
| exchange | 153 | 24 | 151 |
| gantt_geometry | 1 | 0 | 0 |
| reports | 13 | 2 | 10 |
| ribbon | 10 | 0 | 10 |
| task_commands | 1 | 0 | 0 |
| ui | 637 | 188 | 632 |
| **Total** | **1,545** | **525** | **1,509** |

Verify against both git and the regenerated CSV (a count alone would not
detect a swapped path or a correct path with another file's metrics):

```python
import collections, csv, subprocess
rev = "55c008193efeb2c34a7939d6bb1d5f51e248ebcd"
tracked = {p for p in subprocess.check_output(
    ["git", "ls-tree", "-r", "--name-only", rev], text=True).splitlines()
    if p.startswith("modules/") and "/src/main/java/" in p and p.endswith(".java")}
with open("docs/audit/3717-production-java.tsv", encoding="utf-8") as f:
    rows = list(csv.DictReader(f, delimiter="\t"))
paths = [r["path"] for r in rows]
assert len(paths) == len(set(paths)) == len(tracked) == 1545 and set(paths) == tracked
hits = collections.defaultdict(dict)
with open("pairs.csv", encoding="utf-8") as f:
    for r in csv.DictReader(f):
        current, old = r["current_path"], r["baseline_path"]
        assert current in tracked and old not in hits[current]
        hits[current][old] = int(r["matching_tokens"])
assert len(hits) == 525 and sum(map(len, hits.values())) == 591
for r in rows:
    values = hits.get(r["path"], {}).values()
    assert (int(r["matching_pairs"]), int(r["max_matching_tokens"])) == (len(values), max(values, default=0))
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

Current ledger: 5 integrated, 13 retain, 0 rewrite, 9 mixed,
9 decision pending, **1,509 unreviewed**. These describe reviewed operations, not bug counts.
A dash in the last column, like an empty value, means no linked issue.

## Current operation decisions

| Owner/route | Verified operation and decision | Evidence |
|---|---|---|
| GanttDrawings / edit / layer / MPO → GanttDrawing | Retain the detached value. Moving or formatting preserves ID, task anchor, and dimensions; neither edits the original. Persistence and actual painting remain owned by their callers. | ValueContractTest; ValuePropertyTest (one property, 300 fixed-seed checks) |
| TaskCommandGateway / PastePreflight → TaskCommandResult | Keep the detached result and copied selection/affected IDs. User intent validation and mutation stay in the caller. | ValueContractTest |
| CcpmManagementPanel / GanttView → CriticalChainManagementFields | Keep the five initial column IDs distinct from optional columns, preserving their order. Column visibility, formatting, and rendering are separate UI contracts. | ValueContractTest |
| CriticalChainService → BufferMath | Detached work inputs drive buffer quantity and color; do not duplicate scheduler state. Retain the computation, not a verdict on the whole CCPM feature. | BufferMathTest |
| Gantt selection geometry → MilestoneBounds | Dependency and selection endpoints use the same horizontal geometry. Retain the detached bounds; this does not certify hit testing or pixels. | MilestoneBoundsTest |
| TaskCommandGateway → PastePreflight | The live gateway owns node identity and mutation; a detached preflight returns refusals in defined priority. Retain that separation. | PastePreflightTest |
| Field.getSummarizedValueForField → SummaryFieldValue.materialize | Field now owns result conversion; ClassUtils is not its owner. Do not repeat the extraction or mark unrelated ClassUtils methods reviewed. | SummaryFieldValueTest; #3755 |
| TexturedShape → PredefinedPaint | Constructor copies the source mask, keeping later recoloring independent of the caller's array. Retain this operation. | ShapeRegistryTest; #3752 |
| MenuManager/ExtMenuFactory → MenuFactory | Menu construction validates the accelerator tokens and uses Swing's parser for conversion. Do not reimplement the parser. | MenuKeyStrokeParsingTest; #3759 |
| PageSetup paper controls → fixedMarginArea | Both fixed-margin callers use one normalization. Keep fixed-size margin editing distinct. Only print-service option tests were rerun here; field editing needs its GUI suite. | PageSetupPrintServiceOptionTest; #3767 |
| Month selection → CalendarRanges | Keep the established distinction between individual closed-range merges and bulk snapshots. This decision is scoped to those two operations. | ContribIntervalsTest; #3718 |

Direct JDK 25 test execution against this source snapshot: 6/6 tests in
the three detached-owner suites and 24/24 in the other five named suites,
no skips. For the contracts module, the [Windows](https://github.com/tetsuji16/microProject/actions/runs/53211967060/artifacts/18430654828)
and [Ubuntu](https://github.com/tetsuji16/microProject/actions/runs/53211967060/artifacts/18429914421)
Gradle XML for the same production source confirmed the five value contracts, one
architecture boundary and one jqwik property (300 tries, 300 checks, seed 4145).
No Windows installation, physical input or native application
comparison was run for this inventory update. The remaining changed
ResourceImpl and SpreadSheetParamsImpl entries retain a pending decision:
recheck attached resource ownership and print snapshots at their live
entry points rather than applying the old findings by filename.

## Historical operation notes

The following table records the **original** checkpoint's findings and
pre-fix behavior, not today's defect status. The decisions above supersede
the corresponding rows. See the linked issues for the individual fixes.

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

## Remaining work and order

1. Start with unreviewed command/transaction owners in application, the
   scheduling and resource model in core, and the boundary for loaded vs
   published projects in exchange. For each select an actual call route,
   inputs, prohibited side effects, and a falsifiable regression example.
2. Continue through UI gesture, sheet and print owners; distinguish model
   changes from selection, dirty flags, preview and physical output.
3. Classify the remaining adapters, static catalogs, contracts and interfaces
   by their callers and persistence obligations. Link newly needed fixes
   from #2283 and preserve notices. Do not re-open finished work simply
   because a lexical match remains.
4. Close #3717 only after each pending operation has an evidence-based
   decision. #2283 has separate implementation and installed-distribution
   exit gates.
