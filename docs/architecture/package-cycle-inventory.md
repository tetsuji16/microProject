# Package cycle inventory

Module dependencies are checked by `verifyArchitectureBoundaries`, but the
packages inside a module have no direction check, so a package cycle can grow
back after an edge is cut (parent issue #1868). This file records the cycles
measured in `master f5b1cd12`, the decision for every edge, and the gate that
keeps a cut edge cut.

Edges are counted by package-level imports (an `import` statement or a fully
qualified name in production code). Comments and string literals are not edges.
Regenerate the counts with the package rule below rather than by reading this
table only: parse each `package` declaration, resolve every
`com.microproject.*` reference to the longest declared package prefix, and keep
the edges where both ends are the same module.

## microproject_exchange

Nine packages, 26 internal edges. Eight of them (`exchange`, `exchange.mpx`,
`exchange.mpx.converter`, `exchange.mpx.converter.type`, `exchange.mpxj`,
`exchange.serialize`, `exchange.serialize.linker`, `exchange.xlsx`) form one
strongly connected component and 23 edges stay inside it; three edges leave it
for the leaf package `exchange.converter.type`. After the cut below, the
component is six packages with 15 internal edges, and `exchange.mpxj` and
`exchange.converter.type` are leaves.

| From | To | Count | Decision |
|---|---|---|---|
| `exchange` | `exchange.mpx.converter` | 1 | Keep. `MicrosoftImporter` is the module entry point and selects a format; the cycle closes only because `exchange.mpx.converter` imports back (see the `exchange` rows below). |
| `exchange` | `exchange.mpxj` | 1 | Keep. Same facade direction. |
| `exchange` | `exchange.serialize` | 5 | Keep. Same facade direction. |
| `exchange` | `exchange.xlsx` | 2 | Keep. Same facade direction. |
| `exchange` | `exchange.mpx` | 1 | Keep. Same facade direction. |
| `mpx` | `exchange` | 3 | Keep for now. `MspImporter` uses `ImportedCalendarService`, `BoundedInput` and `MspdiProjectBoundary`, which live in the root package. The destination package for the import-time calendar service has to be decided with the format-adapter normalization design (#1874). |
| `mpx` | `exchange.mpx.converter` | 10 | Keep. Import pipeline order. |
| `mpx` | `exchange.mpx.converter.type` | 1 | Keep. Value converter use. |
| `mpx` | `exchange.mpxj` | 1 | Keep. MPXJ version boundary. |
| `mpx` | `exchange.xlsx` | 1 | Keep. `MspImporter` detects an XLSX container. |
| `mpx.converter` | `exchange` | 3 | Keep for now. `MpxCalendarConverter` and `MpxImportState` use `ImportedCalendarService`; same decision as the `mpx` row. |
| `mpx.converter` | `exchange.mpx.converter.type` | 4 | Keep. Value converter use. |
| `mpx.converter` | `exchange.mpxj` | 1 | Keep. MPXJ version boundary. |
| `mpx.converter` | `exchange.serialize` | 3 | Keep for now. `MpxCustomFieldsConverter` uses `serialize.CustomFieldsMapper`; the serializer split is decided in #1874. |
| `mpx.converter.type` | `exchange.mpxj` | 1 | Keep. `MpxSchedulingTypeConverter` maps an MPXJ scheduling type id through `MpxjApi`. |
| `mpxj` | `exchange.xlsx` | 1 | **Cut.** `ProjectWriterFactory` selected the XLSX writer; it moved to the root `exchange` package, so the MPXJ wrapper package now names no format package. |
| `serialize` | `exchange` | 4 | Keep for now. `MPXConverter` and `MSPDISerializer` use `ImportedCalendarService` and `MspdiProjectBoundary`; same decision as the `mpx` row. |
| `serialize` | `exchange.mpx.converter` | 9 | Keep for now. The legacy MPX/MSPDI serializer constructs format converter classes; splitting the serializer is decided in #1874. |
| `serialize` | `exchange.mpxj` | 1 | Keep. MPXJ version boundary. |
| `serialize` | `exchange.serialize.linker` | 7 | Keep. Linker use. |
| `serialize.linker` | `exchange.serialize` | 1 | Keep for now. `TaskLinker` uses `SerializeOptions`; the option holder is part of the serializer API used outside the module, so its move is decided in #1874. |
| `xlsx` | `exchange.mpx.converter` | 1 | Keep for now. XLSX reading reuses a format converter helper. |
| `xlsx` | `exchange.serialize` | 3 | Keep for now. `MicroProjectXlsxReader` and `MicroProjectXlsxWriter` use `Serializer`; the split is decided in #1874. |

| `mpx` | `exchange.converter.type` | 2 | Leaves the component; the target is a leaf. |
| `mpx.converter` | `exchange.converter.type` | 6 | Leaves the component; the target is a leaf. |
| `serialize` | `exchange.converter.type` | 1 | Leaves the component; the target is a leaf. |

Gate: `exchange.mpxj` and `exchange.converter.type` must not name
`exchange.mpx.converter`, `exchange.serialize` or `exchange.xlsx`. The edges
marked "Keep for now" need #1874 and stay out of the gate; adding one of them
to a leaf package fails `verifyArchitectureBoundaries`.

## microproject_reports

Three packages, four internal edges, and one two-package cycle.

| From | To | Count | Decision |
|---|---|---|---|
| `model` | `render` | 1 | **Cut.** `ReportTextLayout` used `ReportFontProvider` for font metrics. Both moved to the new leaf package `reports.text`, which measures and wraps text without painting. |
| `model` | `adapter` | 3 | Keep. Layout reads adapter data sources. |
| `render` | `adapter` | 1 | Keep. Rendering reads adapter data sources. |
| `render` | `model` | 3 | Keep. `ReportPrintable` paints `ReportLayout`, `ReportModel` and the text layout, which is the downward direction. |

Gate: `reports.model` and `reports.text` must not name `reports.render`, and
`reports.text` must not name `reports.adapter` or `reports.model`.

## microproject_ui: popup text

`dialog.InformationDialog` uses `util.FlatUiSupport`. Keep that direction.
`util.PopupDialogSupport` now reads localized confirmation labels through
`i18n.UsabilityText`, not `dialog.UsabilityStrings`; the dialog facade still
uses the same lookup and resource bundles.

Gate: `ui.util` must not refer to `ui.dialog`. The shared `ui.i18n` package
must not refer to either. This cuts one reciprocal edge, not every UI cycle.

## microproject_ui: shared utilities and theme

Measured by imports in `master 42114c945`: 58 packages, 46 of them in one
strongly connected component. `ui.util` (224 incoming imports) and `ui.theme`
were in it only because of the edges below. After the cuts the component has
42 packages; `ui.util`, `ui.theme`, `ui.view.collaboration` and
`ui.ribbon.backstage` left it.

| From | To | Count | Decision |
|---|---|---|---|
| `util` | `frame` | 4 | **Cut.** `DesktopBrowserLauncher`, `SwingAlertPresenter` and `SwingJobQueueUiProvider` ask `GraphicManager` for the current window or document and are registered by `frame.StartupFactory` only. They moved to `ui.frame`, with the package-private `SwingJobProgressMonitor`. |
| `theme` | `view` | 1 | **Cut.** `ThemeManager` cleared the icon cache. `view.IconManager` now compares `ThemeManager.getThemeRevision()` and drops the icons of the previous theme itself. |
| `util` | `theme` | 4 | Keep for now. `FlatLafSupport`, `FlatUiSupport` and `FlatUiTheme` read the theme tokens. |
| `theme` | `util` | 7 | Keep for now. The theme installs the look and feel through `FlatLafSupport` and `FlatUiSupport`. Decide where the color tokens live before cutting one side. |

The other 42 packages need their own decisions: `ui.frame`, `ui.dialog` and
the `ui.view.*` packages refer to each other in both directions.

Gate: `ui.util` must not refer to `ui.dialog`, `ui.frame` or `ui.view`, and
`ui.theme` must not refer to `ui.frame` or `ui.view`.
