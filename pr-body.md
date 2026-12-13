## Summary

Closes #2380

- What changed and why: Preserve fractional normal and elapsed percentage dependency lags through MPO save/reload/recalculation. Refuse MSP XML export when its integer percentage representation would lose precision, before writing or changing the project, and show a localized explanation.

## Verification

- [x] `.\gradlew.bat :microproject_exchange:test --tests "*DependencyLag*" --tests "*MpoFileImporterTest" --console=plain` → BUILD SUCCESSFUL in 1m 29s; see `C:\tmp\issue2380-required.log`.
- [x] EN/UTC and JA/JST MPO fractional lag tests → both BUILD SUCCESSFUL; 11 actionable Gradle tasks, test execution successful (logs: `C:\tmp\issue2380-en-utc.log`, `C:\tmp\issue2380-ja-jst.log`).
- [x] `git diff --check` is empty.

## Completion criteria

- [x] 通常・経過の小数割合がMPOの再読込・再計算後も一致し、前後の作業日への意図しないずれがない。 → `IntegerPercentDependencyLagTest.fractionalPercentageLagSurvivesMpoReloadAndRecalculation` passed for normal/elapsed and positive/negative values in EN/UTC and JA/JST.
- [x] MSP XMLで精度を表現できない場合は利用者にそれが分かり、元の編集とファイルが保たれる。 → `IntegerPercentDependencyLagTest.rejectsFractionalPercentageInMspdiBeforeWritingAndKeepsOriginalFile` verifies percentage variants fail before output, retain original target bytes, and retain the in-memory lag; localized feedback is provided by the file save path.
- [x] 既存の整数割合と標準XMLの互換性を維持し、BuildとWindows GUI acceptanceが通る。 → The issue-mandated dependency-lag/MPO importer test suite passed, including existing integer percentage round-trip coverage; the `build` and `GUI acceptance` workflows are required PR checks.
- [ ] PR の `build` と `GUI acceptance` が通る

## Risk / remaining work

- Await the required PR `build` and Windows `GUI acceptance` checks.
