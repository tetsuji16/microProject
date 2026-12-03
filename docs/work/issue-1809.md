# Issue 1809 work packet

- Goal: make the Windows GUI reconversion journey branch on native IME reconversion capability, not only the active Japanese keyboard layout.
- Scope: `CanonicalProjectWindowGuiAcceptanceTest.robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes`; `ImeTextInputSupport`; Windows IMM32 binding; GUI test strict-mode property.
- Out of scope: changing reconversion production behavior, IME choice/dictionaries, other operating systems, packaging.
- Baseline: `fa503b502` (latest master at rebase); branch `issue-1809-ime-reconversion`.
- Cause evidence: hosted run 47104206781 (diagnostic parent report): both routes reached editor, hook, post, HIMC and open-status; native `SCS_QUERYRECONVERTSTRING` refused; both explicit unsupported paths pass. Active Japanese HKL had been treated as reconversion capability.
- Capability source: Windows SDK 10.0.26100.0 `um/imm.h`: `IGP_SETCOMPSTR=0x14`, `SCS_CAP_SETRECONVERTSTRING=0x4`; probe documented by Microsoft `ImmGetProperty(HKL, IGP_SETCOMPSTR)`.
- Implemented: focused Japanese HKL capability probe, EDT input-method selection and active-HKL wait, capability oracle diagnostic booleans, restore previous input locale; preserve composition/cancel/commit/Undo assertions when advertised, else exact unsupported status and unchanged editor/model/view on both routes. `-PguiTestRequireImeReconversion=true` requires advertised support and real compositions.
- Verification on candidate: `:microproject_ui:test` PASS (reused prior completed run; Gradle UP-TO-DATE on final check); `:microproject_ui:compileGuiTestJava -PguiTestRequireImeReconversion=true` PASS; `git diff --check` PASS.
- Remaining: targeted hosted prepared IME run after push; strict local capable Microsoft IME run when primary agent releases desktop. No desktop run or push/PR performed by this implementer.
