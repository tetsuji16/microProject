## Summary
Addresses 5 issues related to dark mode visibility:

1. **#2042** (CI): Added skip reason for 125% visual test to `$allowedSkipReasons` in `run-gui-acceptance.ps1`
2. **#2043** (UI): Fixed dark mode contrast for folder/date text in recent projects list (BackstageOpenPage, WelcomeDialog)
3. **#2044** (UI): Fixed dark mode visibility of resource graph availability line (ChartHelper, ResourceGraphChart)
4. **#2045** (UI): Fixed dark mode visibility of spreadsheet diagnostic underlines (SimpleRenderer)
5. **#2046** (UI): Fixed dark mode readability of ChangeWorkingTimeDialogBox messages

## Changes

### #2042 - CI skip reason
- `.github/scripts/run-gui-acceptance.ps1`: Added `'Reference widths are defined for the Windows 100% display scale.'` to `$allowedSkipReasons`

### #2043 - Recent projects list contrast
- `BackstageOpenPage.java`: Replaced hardcoded `#6e6e6e` with `FlatUiSupport.disabledForeground()` (theme-aware)
- `WelcomeDialog.java`: Replaced hardcoded `#6e6e6e` with `FlatUiSupport.disabledForeground()` (theme-aware)

### #2044 - Resource graph availability line
- `ChartHelper.java`: Removed hardcoded `AVAILABILITY` color from map; added `getAvailabilityColor()` returning lighter color (`0xA0A0A0`) in dark mode, original (`0x404040`) in light mode
- `ResourceGraphChart.java`: Removed `AVAILABILITY_COLOR` constant; now uses `ChartHelper.getColorForField(TimeDistributedConstants.AVAILABILITY)`

### #2045 - Spreadsheet diagnostic underlines
- `SimpleRenderer.java`: Warning underline uses `0xE86C6C` (dark) / `0xD13438` (light); Suggestion underline uses `0x60B060` (dark) / `0x107C10` (light)

### #2046 - ChangeWorkingTimeDialogBox messages
- `ChangeWorkingTimeDialogBox.java`: Added `replaceFixedFontColors()` replacing hardcoded `<font color="blue">` / `<font color="red">` with theme-aware `FlatUiSupport.infoForeground()` / `FlatUiSupport.errorForeground()`

## Verification
- All module tests pass (`microproject_core`, `microproject_application`, `microproject_exchange`, `microproject_reports`, `microproject_ui`)
- Specific test classes from issues pass:
  - `BackstageOpenPageTest`, `WelcomeDialogRecentProjectRendererTest`
  - `ChartHelperColorTest`, `ResourceGraphDataTest`
  - `SimpleRendererDiagnosticTest`
  - `ChangeWorkingTimeDialogLayoutTest`
- Hardcoded color checks pass:
  - `git grep "6e6e6e"` returns 0 matches in BackstageOpenPage.java and WelcomeDialog.java
  - `git grep "AVAILABILITY_COLOR"` returns 0 matches in ResourceGraphChart.java

Closes #2042, #2043, #2044, #2045, #2046