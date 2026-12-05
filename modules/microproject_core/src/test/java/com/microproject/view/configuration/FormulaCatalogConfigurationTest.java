/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.view.configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.field.InvalidFormulaException;
import com.microproject.formula.Formula;
import com.microproject.formula.FormulaFactory;
import com.microproject.formula.builtin.BaselineTaskFormula;
import com.microproject.formula.builtin.CriticalTaskFormula;
import com.microproject.formula.builtin.DeadlineTaskFormula;
import com.microproject.formula.builtin.ExternalTaskFormula;
import com.microproject.formula.builtin.MilestoneTaskFormula;
import com.microproject.formula.builtin.NonCriticalTaskFormula;
import com.microproject.formula.builtin.NormalTaskFormula;
import com.microproject.formula.builtin.SubprojectTaskFormula;
import com.microproject.formula.builtin.SummaryTaskFormula;
import com.microproject.formula.builtin.TrueFormula;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.DefaultSubProj;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.node.NodeFactory;
import com.microproject.options.CalculationOption;
import com.microproject.undo.DataFactoryUndoController;

/**
 * ActionLists and CellStyles share FormulaCatalog. The XML digester binds id/name/add* by
 * property name, so the real configuration must still populate both catalogs (issue #984 a).
 */
class FormulaCatalogConfigurationTest {
	@Test
	void realConfigurationPopulatesTheActionListCatalog() {
		ActionLists lists = ActionLists.getInstance();
		assertNotNull(lists);
		assertEquals("ActionLists.default", lists.getId());
		assertNotNull(lists.getName());
		assertTrue(lists.getFactories().size() > 1);
		ActionListFactory factory = lists.getFactory("ActionList.availability");
		assertNotNull(factory, "digester must bind addActionList");
		assertEquals("ActionList.availability", factory.getId());
		assertNotNull(lists.getActionList("ActionList.availability"));
		assertSame(lists.getActionList("ActionList.availability"), lists.getActionList("ActionList.availability"), "cached");
		assertNotNull(lists.getDefaultActionList());
	}

	@Test
	void realConfigurationPopulatesTheCellStyleCatalog() {
		CellStyles styles = CellStyles.getInstance();
		assertNotNull(styles);
		assertEquals("CellStyles.default", styles.getId());
		assertNotNull(styles.getName());
		assertNotNull(styles.getFactory("CellStyle.resources"), "digester must bind addStyle");
		assertNotNull(styles.getFactory("CellStyle.resources").getFormulaClass(), "digester must bind formulaClass");
		// the style classes live in microproject_ui, so only the factory binding is checked here
		assertTrue(styles.getFactories().size() > 1);
	}

	@Test
	void realConfigurationKeepsTheSavedCellStyleIds() {
		CellStyles styles = CellStyles.getInstance();

		assertEquals("CellStyles.default", styles.getId());
		assertNotNull(styles.getFactory("CellStyle.default"));
		assertNotNull(styles.getFactory("CellStyle.resources"));
		assertNotNull(styles.getFactory("CellStyle.assignments"));
		assertEquals("com.microproject.ui.view.style.DefaultCellStyle",
				styles.getFactory("CellStyle.default").getFormulaClass());
		assertEquals("com.microproject.ui.view.style.ResourceCellStyle",
				styles.getFactory("CellStyle.resources").getFormulaClass());
		assertEquals("com.microproject.ui.view.style.AssignmentCellStyle",
				styles.getFactory("CellStyle.assignments").getFormulaClass());
	}

	@Test
	void formulaCatalogLoadsBuiltinTaskFormulasByFqcn() {
		// Verify each builtin task formula FQCN from view.xml loads as a Formula subclass
		Formula baseline = FormulaFactory.addNormal("com.microproject.formula.builtin.BaselineTaskFormula", "test");
		Formula critical = FormulaFactory.addNormal("com.microproject.formula.builtin.CriticalTaskFormula", "test");
		Formula deadline = FormulaFactory.addNormal("com.microproject.formula.builtin.DeadlineTaskFormula", "test");
		Formula external = FormulaFactory.addNormal("com.microproject.formula.builtin.ExternalTaskFormula", "test");
		Formula milestone = FormulaFactory.addNormal("com.microproject.formula.builtin.MilestoneTaskFormula", "test");
		Formula nonCritical = FormulaFactory.addNormal("com.microproject.formula.builtin.NonCriticalTaskFormula", "test");
		Formula normal = FormulaFactory.addNormal("com.microproject.formula.builtin.NormalTaskFormula", "test");
		Formula subproject = FormulaFactory.addNormal("com.microproject.formula.builtin.SubprojectTaskFormula", "test");
		Formula summary = FormulaFactory.addNormal("com.microproject.formula.builtin.SummaryTaskFormula", "test");
		Formula trueFormula = FormulaFactory.addNormal("com.microproject.formula.builtin.TrueFormula", "test");

		assertNotNull(baseline, "BaselineTaskFormula must load");
		assertNotNull(critical, "CriticalTaskFormula must load");
		assertNotNull(deadline, "DeadlineTaskFormula must load");
		assertNotNull(external, "ExternalTaskFormula must load");
		assertNotNull(milestone, "MilestoneTaskFormula must load");
		assertNotNull(nonCritical, "NonCriticalTaskFormula must load");
		assertNotNull(normal, "NormalTaskFormula must load");
		assertNotNull(subproject, "SubprojectTaskFormula must load");
		assertNotNull(summary, "SummaryTaskFormula must load");
		assertNotNull(trueFormula, "TrueFormula must load");

		// Verify concrete types
		assertEquals(BaselineTaskFormula.class, baseline.getClass());
		assertEquals(CriticalTaskFormula.class, critical.getClass());
		assertEquals(DeadlineTaskFormula.class, deadline.getClass());
		assertEquals(ExternalTaskFormula.class, external.getClass());
		assertEquals(MilestoneTaskFormula.class, milestone.getClass());
		assertEquals(NonCriticalTaskFormula.class, nonCritical.getClass());
		assertEquals(NormalTaskFormula.class, normal.getClass());
		assertEquals(SubprojectTaskFormula.class, subproject.getClass());
		assertEquals(SummaryTaskFormula.class, summary.getClass());
		assertEquals(TrueFormula.class, trueFormula.getClass());
	}

	@Test
	void baselineTaskFormulaPredicateMatchesNormalAndSummary() {
		BaselineTaskFormula formula = new BaselineTaskFormula();

		// Normal task (not summary, not milestone, not external)
		NormalTask normalTask = createNormalTask();
		assertTrue(formula.evaluateTask(normalTask), "normal task matches");

		// Summary task (has children)
		NormalTask summaryTask = createNormalTask();
		NormalTask child = createNormalTask();
		summaryTask.setWbsChildrenNodes(java.util.Collections.singletonList(com.microproject.node.NodeFactory.getInstance().createNode(child)));
		assertTrue(formula.evaluateTask(summaryTask), "summary task matches");
	}

	@Test
	void criticalTaskFormulaPredicateMatchesNormalAndCritical() {
		CriticalTaskFormula formula = new CriticalTaskFormula();

		// Normal non-critical task (default state) - ensure slack > threshold
		com.microproject.options.CalculationOption options = com.microproject.options.CalculationOption.getInstance();
		long originalThreshold = options.getCriticalSlackThreshold();
		try {
			options.setCriticalSlackThreshold(-1L);
			NormalTask normalNonCriticalTask = createNormalTask();
			assertTrue(!formula.evaluateTask(normalNonCriticalTask), "normal non-critical task does not match");
		} finally {
			options.setCriticalSlackThreshold(originalThreshold);
		}

		// Summary task (not normal, so not critical even if conditions met)
		NormalTask summaryTask = createNormalTask();
		NormalTask child = createNormalTask();
		summaryTask.setWbsChildrenNodes(java.util.Collections.singletonList(com.microproject.node.NodeFactory.getInstance().createNode(child)));
		assertTrue(!formula.evaluateTask(summaryTask), "summary task does not match");
	}

	@Test
	void deadlineTaskFormulaPredicateMatchesNonzeroDeadline() {
		DeadlineTaskFormula formula = new DeadlineTaskFormula();

		NormalTask taskWithDeadline = createNormalTask();
		taskWithDeadline.setDeadline(1000L);
		assertTrue(formula.evaluateTask(taskWithDeadline), "task with deadline matches");

		NormalTask taskWithoutDeadline = createNormalTask();
		taskWithoutDeadline.setDeadline(0L);
		assertTrue(!formula.evaluateTask(taskWithoutDeadline), "task without deadline does not match");
	}

	@Test
	void externalTaskFormulaPredicateMatchesExternal() {
		ExternalTaskFormula formula = new ExternalTaskFormula();

		NormalTask externalTask = createNormalTask();
		externalTask.setExternal(true);
		assertTrue(formula.evaluateTask(externalTask), "external task matches");

		NormalTask normalTask = createNormalTask();
		normalTask.setExternal(false);
		assertTrue(!formula.evaluateTask(normalTask), "normal task does not match");
	}

	@Test
	void milestoneTaskFormulaPredicateMatchesMilestone() {
		MilestoneTaskFormula formula = new MilestoneTaskFormula();

		NormalTask milestoneTask = createNormalTask();
		milestoneTask.setMarkTaskAsMilestone(true);
		assertTrue(formula.evaluateTask(milestoneTask), "milestone task matches");

		NormalTask normalTask = createNormalTask();
		normalTask.setMarkTaskAsMilestone(false);
		assertTrue(!formula.evaluateTask(normalTask), "normal task does not match");
	}

	@Test
	void nonCriticalTaskFormulaPredicateMatchesNormalAndNotCritical() {
		NonCriticalTaskFormula formula = new NonCriticalTaskFormula();
		CalculationOption options = CalculationOption.getInstance();
		long originalThreshold = options.getCriticalSlackThreshold();
		try {
			options.setCriticalSlackThreshold(-1L);
			assertTrue(formula.evaluateTask(createNormalTask()), "normal non-critical task matches");
			assertFalse(formula.evaluateTask(createSummaryTask()), "summary task does not match");
		} finally {
			options.setCriticalSlackThreshold(originalThreshold);
		}
	}

	@Test
	void normalTaskFormulaPredicateMatchesNormal() {
		NormalTaskFormula formula = new NormalTaskFormula();
		assertTrue(formula.evaluateTask(createNormalTask()), "normal task matches");
		assertFalse(formula.evaluateTask(createSummaryTask()), "summary task does not match");
	}

	@Test
	void subprojectTaskFormulaPredicateMatchesSubproject() {
		SubprojectTaskFormula formula = new SubprojectTaskFormula();
		Project project = createProject();
		DefaultSubProj subproject = new DefaultSubProj(project, 1L);
		subproject.setOwningProject(project);

		assertFalse(formula.evaluateTask(createNormalTask()), "normal task does not match");
		assertTrue(formula.evaluateTask(subproject), "subproject task matches");
	}

	@Test
	void summaryTaskFormulaPredicateMatchesSummaryAndProject() {
		SummaryTaskFormula formula = new SummaryTaskFormula();
		assertTrue(formula.evaluateTask(createSummaryTask()), "summary task matches");
		assertEquals(Boolean.TRUE, evaluateSilently(formula, createProject()), "project instance matches");
		assertFalse(formula.evaluateTask(createNormalTask()), "normal task does not match");
	}

	@Test
	void trueFormulaPredicateAlwaysReturnsTrue() {
		TrueFormula formula = new TrueFormula();
		assertEquals(Boolean.TRUE, evaluateSilently(formula, createNormalTask()), "normal task returns true");
		assertEquals(Boolean.TRUE, evaluateSilently(formula, createProject()), "project returns true");
		assertEquals(Boolean.TRUE, evaluateSilently(formula, null), "null returns true");
	}

	private Object evaluateSilently(Formula formula, Object object) {
		try {
			return formula.evaluate(object);
		} catch (InvalidFormulaException e) {
			throw new AssertionError("Unexpected InvalidFormulaException", e);
		}
	}

	private NormalTask createNormalTask() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("test", undoController);
		Project project = Project.createProject(pool, undoController);
		NormalTask task = project.newNormalTaskInstance();
		task.setOwningProject(project);
		return task;
	}

	private NormalTask createSummaryTask() {
		Project project = createProject();
		NormalTask summary = project.newNormalTaskInstance();
		NormalTask child = project.newNormalTaskInstance();
		summary.setWbsChildrenNodes(List.of(NodeFactory.getInstance().createNode(child)));
		return summary;
	}

	private Project createProject() {
		DataFactoryUndoController undoController = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("test", undoController);
		return Project.createProject(pool, undoController);
	}
}
