# Issue #1519 Work Packet

## Issue Reference
- **Issue**: #1519 - core: built-in task formulas の FQCN と predicate を維持して整理 (1/2)
- **URL**: https://github.com/tetsuji16/microProject/issues/1519
- **Labels**: area: core, priority: low, status: ready
- **Commit at intake**: a983c9895 (origin/master)

## Acceptance Criteria (from issue)

- [ ] 指定5 formula の class FQCN が維持され、view.xml の formula catalog が全件ロードされる。
- [ ] BaselineTaskFormula の normal/summary、CriticalTaskFormula の normal-and-critical、DeadlineTaskFormula の nonzero-deadline、ExternalTaskFormula の external、MilestoneTaskFormula の milestone 判定が既存結果と一致する。
- [ ] ExternalTaskFormula は custom view から参照できる public class として残る。
- [ ] FormulaCatalogConfigurationTest と core module 全体が成功する。
- [ ] 変更対象が上記5 production files と指定 test file 以内、差分400行未満で、git diff --check が空。

## Files to Modify (from issue)

### Production Files (5):
1. `modules/microproject_core/src/main/java/com/microproject/formula/builtin/BaselineTaskFormula.java`
2. `modules/microproject_core/src/main/java/com/microproject/formula/builtin/CriticalTaskFormula.java`
3. `modules/microproject_core/src/main/java/com/microproject/formula/builtin/DeadlineTaskFormula.java`
4. `modules/microproject_core/src/main/java/com/microproject/formula/builtin/ExternalTaskFormula.java`
5. `modules/microproject_core/src/main/java/com/microproject/formula/builtin/MilestoneTaskFormula.java`

### Test File (1):
- `modules/microproject_core/src/test/java/com/microproject/view/configuration/FormulaCatalogConfigurationTest.java`

## Work Plan

### Phase 1: Baseline Recording
- Run FormulaCatalogConfigurationTest to record current behavior
- Examine current implementation of the 5 formula classes

### Phase 2: Implementation
- Refactor each of the 5 formula classes while maintaining:
  - FQCN (fully qualified class name)
  - Public class visibility (for ExternalTaskFormula)
  - Existing predicate logic/behavior
- Update FormulaCatalogConfigurationTest with necessary regression assertions

### Phase 3: Verification
- Run FormulaCatalogConfigurationTest
- Run full core module tests
- Verify git diff --check passes
- Verify diff is under 400 lines and only touches specified files

## Verification Commands

```powershell
# Record baseline
.\gradlew.bat :microproject_core:test --tests "com.microproject.view.configuration.FormulaCatalogConfigurationTest" --console=plain

# Run after changes
.\gradlew.bat :microproject_core:test --tests "com.microproject.view.configuration.FormulaCatalogConfigurationTest" --console=plain
.\gradlew.bat :microproject_core:test --console=plain
git diff --check
git diff --stat
```

## Scope Boundaries
- **In scope**: Refactoring the 5 specified formula classes, updating FormulaCatalogConfigurationTest
- **Out of scope**: Formula predicate specification changes, FQCN or view.xml name changes, other formulas (NonCritical, Normal, Subproject, Summary, True - covered in #1521), Gantt rendering design changes

## Next Slice
Start with Phase 1: Run baseline test and examine current formula implementations.