## Summary

- Issue: Closes #1975
- What changed and why: HTML label escaping had four separate implementations (`MarkupEscape.escape`, `Hyperlink.escapeHtml`, `ShortcutHints.escapeHtml`, `TaskBarScreenTip.escape`) with different rules. They now use one `MarkupEscape.escapeHtml`, backed by commons-text `StringEscapeUtils.escapeHtml3`. HTML 3.2 entities are used because Swing does not render HTML4-only entities (`&ndash;`, `&hellip;`) and does not interpret `&apos;`; `escapeHtml4` broke the Backstage tests for that reason. `MarkupEscape.escape` stays as the XML attribute escape (its callers are the MPO XML code covered by the separate StAX/DOM issue). `LocaleDialog` already uses only `StringEscapeUtils.unescapeJava` (no deprecated escape call); that import is out of scope here.

## Verification

- [x] `.\gradlew.bat :microproject_core:test --tests *CoreHelpersTest --tests *Hyperlink* --console=plain` → BUILD SUCCESSFUL
- [x] `.\gradlew.bat :microproject_core:test :microproject_ui:test --console=plain` → BUILD SUCCESSFUL, exit 0 (an earlier run using escapeHtml4 failed two Backstage tests; fixed by escapeHtml3)
- [x] `python scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` → exit 0, no output
- [x] `git diff --check` is empty. → only the line-ending notice, no errors

## Completion criteria

- [x] エスケープ実装が用途ごとに 1 つに統一されている → HTML: `MarkupEscape.escapeHtml` only (Hyperlink, ShortcutHints, TaskBarScreenTip, CriticalChainReportService and the Backstage/Welcome/TeamPlanner dialogs call it); XML: `MarkupEscape.escape`
- [x] 表示が従来と変わらないことがテストで示されている → `CoreHelpersTest.markupEscapeHtmlEscapesForSwingLabelsAndKeepsApostrophe`, `TaskBarScreenTipTest`, `ShortcutHintsTest`, `BackstageInfoPageTest`, `BackstageOpenPageTest`
- [x] 検証コマンドが成功する → see Verification
- [ ] PR の `build` と `GUI acceptance` が通る

## Risk / remaining work

- Latin-1 letters (for example an accented letter) are now written as HTML 3.2 entities; Swing renders them as the same character.
- Apostrophes in `Hyperlink.toString()` are no longer written as `&#39;`; they sit inside a double-quoted attribute, so display is unchanged.
