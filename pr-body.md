## Summary

Refs #2300

- What changed and why: Share path admission between asynchronous opens and writes so a save cannot race with a document opening the target path, and the inverse race cannot read a path during a write.

## Verification

- [x] `.\gradlew.bat :microproject_exchange:test --tests "*SaveAsOpenDocumentTargetTest" --console=plain` → BUILD SUCCESSFUL; 9 tests passed, including the reverse-order real openAs-without-identity writer gate and failed-writer lease cleanup (`build/issue-2300-final-exchange-rerun.log`)
- [x] `.\gradlew.bat :microproject_exchange:test --tests "*SaveThenCloseCollaborationTest" --console=plain` → BUILD SUCCESSFUL; preSaving callback remains synchronous and ordered before job execution (`build/issue-2300-final-focused-tests.log`)
- [x] `.\gradlew.bat :microproject_core:test --console=plain` → executed; FAILED: 1997 tests, 1 unrelated failure in `CalendarDefaultPreferencesTest.emptyLegacyAndMalformedStoresOpenSafelyWithoutAnAutomaticWrite` at line 70; reproduced unchanged on detached `origin/master` e176217e4 (`build/issue-2300-final-core-rerun.log`; same failure reproduced unchanged on detached baseline e176217e4)
- [x] `.\gradlew.bat :microproject_ui:test --console=plain` → BUILD SUCCESSFUL (`build/issue-2300-final-ui-rerun.log`)
- [x] `.\gradlew.bat :microproject_ui:guiTest --tests "*SaveAsOpenDocumentTargetGuiAcceptanceTest" --console=plain` → BUILD SUCCESSFUL in 10m20s; 2 GUI cases passed; artifacts report status `passed`, 0 uncaught errors (`build/issue-2300-final-gui-rerun.log`)
- [x] `py -3 scripts/test_source_inventory.py --check --output build/audit/test-source-inventory.json` → PASS (`build/issue-2300-source-inventory.log`)
- [x] `git diff --check` is empty (only a line-ending conversion warning for this draft file).

## Completion criteria

- [x] 開いたままの別文書を保存先にすると書き込み前に停止する。両ファイルの内容、保存先の紐付け、未保存の編集を保持する。 → `SaveAsOpenDocumentTargetTest.saveAsTargetOpenedAfterJobAdmissionDoesNotOverwriteTheNewDocument` (9 tests passed on the latest code); Windows GUI case also verified both files, bindings, and dirty edits.
- [x] 自分自身への通常保存と、別のウィンドウで開いていない新規パスへの別名保存は従来どおり成功する。 → `SaveAsOpenDocumentTargetTest` ordinary-save and new-target Save As cases passed.
- [x] 2文書を実際の保存経路に通す回帰テストと、Windowsの「名前を付けて保存」からの検証で確認する。 → exchange regression tests and both Windows GUI acceptance cases passed.
- [ ] `build` と `GUI acceptance` が通る。

## Risk / remaining work

- Full core test command has one failure reproduced unchanged on `origin/master` e176217e4. Do not claim this run passed; the broader suite should be green before closing the issue.
- Full build and required CI remain pending. This PR is draft and references the issue; do not merge until the baseline-reproduced core failure is resolved or dispositioned and all required checks/reviews pass.
