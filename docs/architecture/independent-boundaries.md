# microProject independent boundaries

The reports and import/export code are maintained as replaceable adapters around
the scheduling model. Their public boundary is the module dependency graph, not
the legacy package spelling.

## Reports

`microproject_reports` may depend on `microproject_core` and the bundled reporting
libraries in `microproject_contrib`. It must not depend on Swing UI classes,
application workflow classes, or the exchange module. The UI loads the report
view as an optional integration point.

Reports draw and print pages through the Java 2D and printing API
(`java.awt.Graphics2D`, `java.awt.Font`, `java.awt.print`); those references are
intentional. The Swing `ReportPreview` lives in `microproject_ui`; reports
contains no Swing UI. Existing rendering and printing references are recorded in
[`reports-presentation-debt.txt`](reports-presentation-debt.txt), and
`verifyArchitectureBoundaries` fails on a new one.

## Import/export

`microproject_exchange` may depend on `microproject_core`,
`microproject_contrib`, and format libraries such as MPXJ. It owns conversion
and round-trip behavior for MPP, POD, XML, XLSX, and related formats. It must
not depend on UI, application workflow, or report classes.

`MpoFileImporter` still dispatches merged MPO operations to the Swing event
thread; that is recorded in
[`exchange-presentation-debt.txt`](exchange-presentation-debt.txt) until the
caller supplies the dispatcher (#2569). Any other Swing/AWT reference in
exchange fails `verifyArchitectureBoundaries`.

## Package direction inside a module

`verifyArchitectureBoundaries` also checks the direction between packages of
one module, because a module boundary alone does not stop a package cycle:

- core `util`, `datatype` and `i18n` must not reach `model.*`, `schedule`,
  `field`, `node*` or `configuration` (#1869).
- reports `model` and `text` must not reach `reports.render`, and `text` must
  not reach `reports.adapter` or `reports.model`; exchange `mpxj` and
  `converter.type` must not reach `mpx.converter`, `serialize` or `xlsx`
  (#2023).

The measured cycles and the remaining edges are listed in
[`package-cycle-inventory.md`](package-cycle-inventory.md).

## Compatibility rule

Legacy package names (`com.projectlibre1.*`, `com.projectlibre.*`) and file-format
identifiers remain compatibility boundaries. This check does not rename them or
rewrite provenance headers. It only prevents new coupling that would make the
reports or exchange adapters inseparable from the desktop UI.

Run the guard with:

```powershell
.\gradlew.bat verifyIndependentBoundaries --console=plain
```
