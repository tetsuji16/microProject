# Issue #953: unused and commented-out code

Scope: `modules/*/src/main` without `microproject_contrib`. POD/MPO readers and compatibility adapters are not edited.

## Detection

1. Commented-out lines (the expression from the issue comment): 9 before, 3 after.

```
git grep -nE "^\s*//\s*[A-Za-z_][A-Za-z0-9_.<>\[\]]*[ (=].*;\s*$" -- "modules/*/src/main/*" ":!modules/microproject_contrib"
```

2. The wider scan below (also `/* */` blocks and trailing comments): full lines 191 before, 80 after; trailing 32 before, 7 after; blocks 41 before, 17 after. It only flags candidates; prose matches it too.

```python
import subprocess,re
files=[f for f in subprocess.check_output(['git','ls-files','modules/*/src/main/*.java']).decode().split('\n') if f and not f.startswith('modules/microproject_contrib')]
codeline=re.compile(r'(;\s*(//.*)?$)|([{}]\s*$)|^\s*(if|for|while|switch|catch|else|return|public|private|protected)\b.*[\)\{]\s*$')
strong=re.compile(r';\s*$|^\s*[})]+\s*$|\b(if|for|while|catch)\s*\(.*\)\s*\{?\s*$|^\s*(public|private|protected)\b.*\(')
for f in files:
    s=open(f,'rb').read().decode('utf-8','replace')
    # tokenise comments, skipping strings
    out=[];i=0
    for m in re.finditer(r'"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|/\*.*?\*/|//[^\n]*',s,re.S):
        t=m.group()
        line=s.count('\n',0,m.start())+1
        if t.startswith('/*'):
            body=t[2:-2]
            if 'MIT License' in body or 'Apache Software License' in body or 'Common Public' in body: continue
            ls=[re.sub(r'^\s*\*+','',l).rstrip() for l in body.split('\n')]
            if t.startswith('/**'):
                if '<pre>' in body or '{@code' in body: continue
            hits=[l for l in ls if strong.search(l) and re.search(r'[;(){}=]',l)]
            if hits: print('BLOCK',f,line,t.count('\n')+1,len(hits),'|',hits[0].strip()[:80])
        elif t.startswith('//') and not t.startswith('//$NON'):
            c=t[2:].strip()
            pre=s[s.rfind('\n',0,m.start())+1:m.start()]
            if strong.search(c) and re.search(r'[;(){}]',c) and not c.startswith('$'):
                print('LINE ',f,line,'T' if pre.strip() else 'F','|',c[:90])
```

3. Unused private members (name occurs once in its file, comments removed): 45 candidates, listed below.

```python
import subprocess,re
files=[f for f in subprocess.check_output(['git','ls-files','modules/*/src/main/*.java']).decode().split('\n') if f and 'microproject_contrib' not in f]
skip={'serialVersionUID','readObject','writeObject','readResolve','writeReplace','readObjectNoData','serialPersistentFields'}
decl=re.compile(r'^[ \t]*(?:@\w+[ \t]+)*private[ \t]+(?:(?:static|final|synchronized|volatile|transient|abstract)[ \t]+)*(?:<[^>]*>[ \t]+)?(?:(?:class|interface|enum|record)[ \t]+(\w+)|[\w.<>\[\], ?]+?[ \t]+(\w+)[ \t]*[\(=;,])',re.M)
for f in files:
    s=open(f,'rb').read().decode('utf-8','replace')
    code=re.sub(r'("(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\')|/\*.*?\*/|//[^\n]*',lambda m:m.group(1) or '',s,flags=re.S)
    for m in decl.finditer(code):
        n=m.group(1) or m.group(2)
        if n in skip: continue
        if len(re.findall(r'(?<![\w$])%s(?![\w$])'%re.escape(n),code))==1:
            print(f.split('/com/microproject/')[-1],code.count('\n',0,m.start(2 if m.group(2) else 1))+1,n)
```

4. Classes used only by tests: every word of `modules`, `packaging` and the build files (Java comments and imports removed) is matched against each main class name, then repeated for classes used only by those classes. A static import of a member does not count as a use of its class by itself; `IdentityCollections` was such a false match and is production code.

## What remains, and why

### Commented-out code

- `exchange/serialize/Serializer.java` and `DataObjectImpl.java` (all 3 matches of item 1, 59 of the 80 lines of item 2): the POD reading layer, excluded by the scope.
- The other full-line, trailing and block matches of item 2 are explanations written as prose.
- `Resource.java` and `Task.java`, `/*# ... lnkAssignment; */`: modeling-tool association markers next to their `@link` Javadoc, not disabled code.

### Members that stay

- `MenuFactory.createJMenuItem`, `ExtMenuFactory.setDocumentShortcuts` and `getMenuItemFromId`: no menu bar is built any more, so only tests create menu items and the map behind `getMenuItemFromId` is empty in the application. Tests cover shortcut ownership through them. Decide whether to remove the classic menu item support together with those tests.
- `DefaultFrameManager.getProjectComboPanel`: the panel is never added to a window, but it holds the only "Windows..." menu (Arrange Horizontally, Vertically, Cascade, Show Active Project Only) and `DefaultFrameManagerGuiAcceptanceTest` drives it. Decide between putting these commands on the ribbon and removing the panel, the menu and that test part.
- `nativeCodePage/*`: nothing reads these source files. Only the `SFTracking` block was removed. Their `ToolTeamFilter.icon` still names the removed small icon.

### Classes used only by tests (not deleted)

| Class | Reason to stay, or decision needed |
|---|---|
| `ExternalTaskFormula`, `SubprojectTaskFormula` | Public formulas a custom view can name by full class name; #1519 kept them on purpose. |
| `LiteResourcePool`, `ValueBar` | Script DTOs whose serialized form is pinned by `ScriptDtoResourceSerializationCompatibilityTest`. |
| `TimeTypeBridge` | Declared by `core/time/package-info.java` as the conversion boundary of ADR-0003; call sites are converted later. |
| `LegacyCcpmArchiveDialog` | Added by #2321 to inspect legacy MPO samples; decide whether to add a route to it or delete it. |
| `FieldUtil`, `HasFields`, `AbstractNode`, `ResourceUtil` | Old `core.*` types (`FieldUtil` and `ResourceUtil` build class names by reflection); decide with the `core.*` consolidation. |
| `DefaultTimeIntervals`, `DefaultTimeInterval` | Equality and consolidation contracts are tested; decide whether to delete with the tests. |
| `CalendarCatalog`, `TaskFinder`, `NumericMinimum`, `GanttOption`, `PdfExportUtil`, `ClassicMSProjectPalette` | No product use found; decide whether to delete with the tests. |
| `MenuActionMapSupport`, `QuitCompletionAwaiter` | Support code used by tests; decide whether to move it to the test sources. |

### Unused private members (not yet handled)

These were detected but not removed in this change. Serializable classes and importers among them need a check of each.

- `AutoRecoveryStore.java`: `belongsToLease`
- `Init.java`: `logger`
- `Field.java`: `EMPTY_STRING`
- `Field.java`: `NON_IMPLEMENTED`
- `Messages.java`: `bundleArray`
- `AssignmentEntry.java`: `addAssignment`
- `ResourceLevelingService.java`: `overlaps`
- `NormalTask.java`: `setStopNoExtend`
- `Task.java`: `logger`
- `MutableNodeHierarchy.java`: `searchPrevious`
- `NodeGrouper.java`: `count`
- `CriticalPath.java`: `getOrClearUpdater`
- `TaskSchedule.java`: `isLate`
- `MicrosoftImporter.java`: `importProjectFields`
- `MicrosoftImporter.java`: `importTasks`
- `MpoFileImporter.java`: `ccpmJson`
- `MspImporter.java`: `getAssignmentBaselineStart`
- `MspImporter.java`: `getAssignmentBaselineFinish`
- `MspImporter.java`: `getAssignmentBaselineWork`
- `MPXConverter.java`: `autoId`
- `MPXConverter.java`: `truncName`
- `DecoratedField.java`: `setSubField`
- `DecoratedField.java`: `setClazz`
- `FieldDialog.java`: `undoableEditSupport`
- `ResourceInformationDialog.java`: `availabilityLabel`
- `GraphicManager.java`: `viewBarFrame`
- `GraphicManager.java`: `getLoadClosure`
- `GraphicManager.java`: `toggleGridlines`
- `ButtonFactory.java`: `TITLE_SUFFIX`
- `ReportView.java`: `xmlFile`
- `ChartModel.java`: `chartModel`
- `ChartModel.java`: `findTrace`
- `GanttRenderer.java`: `getScheduleForObject`
- `GanttRenderer.java`: `extraPoints`
- `Graph.java`: `getStringValue`
- `ViewNodeModelCache.java`: `getLastNormalRow`
- `SpreadSheetUtils.java`: `olddmain`
- `CommonSpreadSheetModel.java`: `objectToNode`
- `NodeListTransferable.java`: `NODE_LIST`
- `NodeListTransferable.java`: `STRING`
- `NodeListTransferable.java`: `PLAIN_TEXT`
- `SpreadSheetCellEditorAdapter.java`: `NAME_UNDO_ACTION`
- `SpreadSheetCellEditorAdapter.java`: `NAME_REDO_ACTION`
- `CoordinatesConverter.java`: `logger`
- `ResourceView.java`: `getEntryInRow`
