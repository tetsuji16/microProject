## Summary

- Issue: #2377
- What changed and why: Added MPOF 2.0 checksummed exact dependency lag metadata, restored exact values before recalculation and merge checks, retained 1.x reads, and preflighted grouped MPO saves before replacement to prevent partial parent-only saves.

Closes #2377

## Verification

- [x] `.\gradlew.bat :microproject_exchange:test --tests "*MpoFileImporterTest" --tests "*MpxExportTrackingTest" --console=plain` → BUILD SUCCESSFUL
- [x] `JAVA_TOOL_OPTIONS=-Duser.timezone=UTC` and `JAVA_TOOL_OPTIONS=-Duser.timezone=Asia/Tokyo`; `:microproject_exchange:test --tests "*MpoFileImporterTest.mpoRoundTripPreservesSubSecondDependencyLagAndRecalculatedStart" --console=plain` → both BUILD SUCCESSFUL
- [x] `MpoHistoricalFixtureTest`, `MpoFormatVersionTest`, and `MpoFileImporterTest` legacy format cases → passed in the exchange test run
- [x] `.\gradlew.bat :microproject_exchange:test --console=plain` → BUILD SUCCESSFUL
- [x] `.\gradlew.bat :microproject_exchange:test --tests "*PodRoundTripTest.fixedPodFixturesPreserveLiteralSelectedSemanticsThroughCurrentMpoReload" --tests "*MpoMspdiConsolidationGoldenTest.mpoAndMspdiBytesAreDeterministicAndMatchGolden" --console=plain` → BUILD SUCCESSFUL
- [x] `.\gradlew.bat :microproject_exchange:test --tests "*MpoFileImporterTest.mpoRoundTripPreservesNegativeAndElapsedSubsecondDependencyLags" --console=plain` → BUILD SUCCESSFUL
- [x] `py -3 scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` → exit 0
- [x] `git diff --check` → no output

## Completion criteria

- [x] 新規・上書き・別名保存後に、同一文書の正確なラグと再計算後の後続開始時刻が期待値に一致する。 → `MpoFileImporterTest.mpoRoundTripPreservesSubSecondDependencyLagAndRecalculatedStart` passed for new save, overwrite, Save As, reload and recalculate in UTC and Asia/Tokyo; `MpoFileImporterTest.mpoRoundTripPreservesNegativeAndElapsedSubsecondDependencyLags` passed for negative and elapsed lags.
- [x] 旧MPOはインポートでき、開くだけでは原本を変更しない。新しい精度を扱えない旧版はそのファイルを安全に拒否し、丸めて上書きしない。 → `MpoFileImporterTest` legacy import/no-rewrite and invalid-version cases, `MpoHistoricalFixtureTest`, and `MpoFormatVersionTest` passed; the version contract allows current 2.x to read 1.x and makes 1.x readers reject 2.x.
- [x] 標準MSP XML出力と従来の精度で表現できるラグの動作を維持し、BuildとGUI acceptanceが通る。 → full `:microproject_exchange:test` passed, including `MpxExportTrackingTest`, standard integer-lag XML cases, POD fixtures, and MPO golden bytes; required PR build and GUI acceptance checks are pending.
- [ ] PR の `build` と `GUI acceptance` が通る

## Risk / remaining work

- Required PR build, GUI acceptance, and cross-platform jobs have not run yet; they will be checked before merge.
