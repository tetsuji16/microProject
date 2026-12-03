# Issue 1809 work packet

- Goal: make the Windows GUI reconversion journey branch on native IME reconversion capability, not only the active Japanese keyboard layout.
- Scope: `CanonicalProjectWindowGuiAcceptanceTest.robotConvertReconvertsOrReportsUnsupportedImeOnBothSpreadsheetRoutes`; `ImeTextInputSupport`; Windows IMM32 binding; GUI test property forwarding for a strict real-reconversion run.
- Out of scope: changing reconversion production behavior, IME choice/dictionaries, other operating systems, packaging.
- Baseline: `e47bdb67fd2cbb96e0d1839778279bc372a29488` (`origin/master`); branch `issue-1809-ime-reconversion`.
- Evidence: hosted run 47104206781 (parent report): both input routes reached editor, hook, post, HIMC and open-status; native `SCS_QUERYRECONVERTSTRING` refused; two explicit unsupported pathways pass. Full active-Japanese suite incorrectly assumes active HKL implies capability.
- Capability source: Windows SDK 10.0.26100.0 `um/imm.h`: `IGP_SETCOMPSTR=0x14`, `SCS_CAP_SETRECONVERTSTRING=0x4`; Microsoft ImmGetProperty documentation identifies IME properties queried by HKL.
- Acceptance: capability-advertising Japanese IME must actually compose on both routes and preserve cancel/commit/Undo assertions; non-advertising IME must show exact unsupported status and preserve editor/model/rendered value on both routes; strict GUI property forces actual composition for local supported-device acceptance.
- Next slice: implement the capability probe and adapt the one existing physical journey; run compile, UI tests and exact GUI journey if environment is available. Desktop run is reserved by parent.
- Blocker: exact physical strict-mode proof on a known-supported local Microsoft IME remains pending; no desktop use in this worktree.
