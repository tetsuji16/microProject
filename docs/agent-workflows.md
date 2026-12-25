# Task-specific notes

Facts and decisions that the code does not show. Read the section that matches
the task. General rules are in [`AGENTS.md`](../AGENTS.md).

## Microsoft compatibility decisions

- The source is documentation Microsoft has published. Record the exact source
  in the issue and in the rationale of the regression test.
- When the documentation leaves a detail open, choose the narrowest rule
  consistent with Office: keep the selection scope, leave unrelated data
  untouched, navigate by visible view coordinates, and let modifier keys extend
  or toggle a selection only where documented. Call it a *document-derived
  compatibility decision*, not a measured result.
- A feature Microsoft Project does not have is a *product extension*. Give it a
  deterministic contract with the same selection, Undo/Redo, and persistence
  principles, and do not claim parity.
- Not having Microsoft Project at hand is no reason to leave behavior
  unspecified.

## Ribbon

`ModernRibbonPanel` (Swing) is the only ribbon renderer. Do not bring back
Flamingo or add a parallel renderer; [ADR-0002](architecture/ADR-0002-swing-ribbon-renderer.md)
records why.

## Keyboard shortcuts

Global shortcuts are registered in one place: the document root pane, through
`GraphicManager.applyMicrosoftShortcuts` (`putCtrlAccel` / `putShortcut`). A
second registration on `SpreadSheet`, by `KeyListener` or by a component
`InputMap`, makes the command fire twice. Bind each `KeyStroke` to one action;
the last binding silently wins. An active cell editor may own only its
documented editing keys. Sheets inside dialogs use `DialogSpreadSheetShortcuts`.

Resolve the modifier with `menuShortcutMask()`:
`Toolkit.getMenuShortcutKeyMaskEx()` throws in headless tests.

## Verification

`TEST_PLAN.md` section 1.3 lists the commands for each kind of change, and
[`test-strategy.md`](test-strategy.md) says which layer to test. Go from narrow
to wide:

```powershell
.\gradlew.bat :microproject_ui:test --tests "com.example.MyTest" --console=plain
.\gradlew.bat :microproject_ui:test --console=plain
```

Leave `clean build` to the pull request's `build` check unless you change the build
itself or a contract between modules.

- Dates, calendars, scheduling: also run the covering tests with `-PtestTimeZone=Asia/Tokyo`. CI
  runs UTC on Linux, Asia/Tokyo on Windows, and America/Los_Angeles on macOS.
- When a test fails on one OS, check the same assumption on the others before
  pushing a fix.
- Cell editing, IME, or field conversion: cover U-26 in `TEST_PLAN.md`.
  `setText` or a single key does not reproduce these defects.
- Scheduling, Gantt, progress: cover zero and empty values, boundaries, partial
  and 100% progress, hierarchy and dependency changes, and save/reload where
  they apply.
- Import, export, collaboration: cover malformed or missing data, round trips,
  conflicts, and preservation of existing data. Check POD against its fixed
  fixtures.
- Extend a shared fixture instead of adding a near-copy of a test.
- Before investigating a known failure or fixture problem, check
  [`regression-investigation-notes.md`](testing/regression-investigation-notes.md).
  Add a short, sourced note when new evidence would save someone the same search.

## Dependencies

`gradle/verification-metadata.xml` pins the SHA-256 of every downloaded
artifact, and a missing or different hash fails the build. When a dependency or
plugin version changes, including in Dependabot pull requests, regenerate the
entries in the same change:

```text
.\gradlew.bat --write-verification-metadata sha256 build installDist guiTest --dry-run
```

This writes `gradle/verification-metadata.dryrun.xml`. Copy the new `.jar`
components into `gradle/verification-metadata.xml`, remove versions no longer
used, keep `<verify-metadata>false</verify-metadata>`, and compare each new
hash with the value the upstream repository publishes. A new dependency must
also pass `verifyDependencyAllowlist`. After any added, removed or updated library,
update `packaging/licenses/third-party/index.html`; `verifyThirdPartyNotices` fails
when its modules or versions differ from what ships.

## Running the desktop app

`build` does not refresh the runnable layout in
`modules\microproject_ui\build\install\microproject_ui`. Run `installDist`
first, or you will be testing an old copy:

```powershell
.\gradlew.bat clean build installDist --console=plain
.\scripts\run_microproject_clean.bat
```

`scripts\run_microproject.ps1` is the faster incremental launch; see
[`build-and-run.md`](build-and-run.md). Without a usable desktop session,
continue with headless work, record the physical check as pending, and use the
Windows GUI workflow for it. A passing build is not GUI evidence.

For GUI stabilization work, follow the phase order in
[`gui-recovery-sequence.md`](gui-recovery-sequence.md).

## Packaging and release

- Releases stay on the 0.1 series. The owner validates release candidates and
  publishes them. The alpha label covers MPP import and export
  only; it changes neither the product version nor the release channel.
- Run packaging only when the change affects distribution, runtime modules,
  dependencies, icons, licenses, file associations, or release behavior. Tasks:
  `stageAppDist`, `verifyPackagedFileImports`, `packageWindowsAppImage`,
  `packageWindowsMsi`, `packageWindowsExe`.
- `jpackage` needs a full JDK; MSI and EXE also need WiX. Output goes to
  `build/releases/v<version>/`.
- `website/index.html` is the canonical documentation page. `docs/*.html` and
  `pages-redirect/` only redirect. Binaries are published as GitHub Release
  assets, never committed.
