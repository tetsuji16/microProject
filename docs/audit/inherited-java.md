# Production source comparison with 1.9.8

Run `py -3 scripts/audit/inherited_java.py` from the repository root. The
report in `build/reports/inherited-java.csv` pairs current Java source files
with the source at `ea2f9e6ed`. Each row gives the longest matching fragment
found for that pair and line numbers on both sides. To compare the unmodified
tree, use `--revision HEAD --output build/reports/inherited-java-before.csv`.

The scan ignores comments, package declarations, imports and whitespace. It
normalizes the old package token and looks for 50-token sequences sampled
every ten tokens in the baseline. A matching sample must be unique in the
baseline index. The scan extends each match in both directions and checks
the token text before reporting it.

Treat each match as a starting point for reading the callers and history.
Constants, generated definitions and bundled dependencies can match too.
Short methods and heavily edited code can escape detection. This scan cannot
distinguish earlier OpenProj work from changes introduced by the fork.
It does not change the provenance ledger or any license classification.

## Regression checks for the refactoring branches

| Area | Contract | Regression tests |
|---|---|---|
| Calendar selections | Single additions merge touching ranges. Snapshot copies retain separate ranges. Each view supplies its own calendar. | `ContribIntervalsTest`, `IntervalsTraversalTest`, `CalendarInstanceTest` |
| Time intervals | Interval union includes the right boundary. | `DefaultTimeIntervalsTest` |
| Field values and lookup | Numeric defaults and selection markers retain object identity. A missing lookup is cached. | `ClassUtilsValueTest`, `ConverterContextTest` |
| Drawing | Configured names resolve to the same instances. All nine paint masks retain their pixels. | `ShapeRegistryTest`, `PredefinedShapeCopyTest` |
| Exchange and reporting | MPXJ integer IDs round-trip. Encoded report names retain delimiter and error behavior. | `MpxIntegerValueConverterTest`, `DecoratedFieldTest` |
| File selection | Open, save and multi-select keep their original approval and extension rules. | `SwingFileChooserProviderTest` |
