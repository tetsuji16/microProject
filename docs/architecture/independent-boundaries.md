# microProject independent boundaries

The reports and import/export code are maintained as replaceable adapters around
the scheduling model. Their public boundary is the module dependency graph, not
the legacy package spelling.

## Reports

`microproject_reports` may depend on `microproject_core` and the bundled reporting
libraries in `microproject_contrib`. It must not depend on Swing UI classes,
application workflow classes, or the exchange module. The UI loads the report
view as an optional integration point.

## Import/export

`microproject_exchange` may depend on `microproject_core`,
`microproject_contrib`, and format libraries such as MPXJ. It owns conversion
and round-trip behavior for MPP, POD, XML, XLSX, and related formats. It must
not depend on UI, application workflow, or report classes.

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
