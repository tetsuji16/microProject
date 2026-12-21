## Summary

Closes #2187

- What changed and why: Investigation of MPP export feasibility. Determined that no standalone, freely distributable Java library exists for writing MPP files. MPXJ (current dependency) explicitly does not support MPP export and recommends MSPDI XML instead. Commercial alternatives (Aspose.Tasks) require paid licenses. Open-source template-based approach (pymppwriter) requires Python and a licensed MS Project template file, unsuitable for standalone Java desktop distribution. Decision: No-Go for MPP export; document MSPDI XML as the supported interoperability format.

## Verification

- [x] Web research on MPXJ capabilities (official FAQ, docs, changes report) → MPXJ FAQ confirms "Not at present" for MPP write, recommends MSPDI XML
- [x] Web research on Aspose.Tasks → Commercial only, FOSS version "coming soon" not released
- [x] Web research on pymppwriter → Alpha Python library, requires licensed Project template, not suitable for standalone Java app
- [x] Web research on Apache POI → No MPP support
- [x] Documentation of findings in `docs/work/issue-2187.md`
- [x] `git diff --check` is empty.

## Completion criteria

- [x] スタンドアロンの実装候補、ライセンスと制約、Go/No-Go判断、残る検証要件を記録した → Investigation documented in `docs/work/issue-2187.md` with all findings
- [x] 実装に進まない判断とし、実験扱いとしないことを記録した → Decision recorded as No-Go with rationale
- [x] MPO の独自機能、旧MPOの読込と保存時のみの移行、および既存のMPP読込/MSPDIの振る舞いを損なわない → No code changes made; existing behavior preserved

## Risk / remaining work

- This is an investigation-only issue with no code changes. The PR documents the No-Go decision.
- No GUI acceptance test needed as no user-visible changes were made.
- MPP export remains "unsupported · feasibility confirmed unavailable" per #796 boundary.
- Future re-evaluation only if MPXJ adds MPPWriter or a suitable LGPL/MIT Java library emerges.
- Pre-existing test failure in `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite()` on master (unrelated to this issue); build verification pending CI on clean master.