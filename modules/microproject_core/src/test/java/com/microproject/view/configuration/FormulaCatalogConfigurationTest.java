/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.view.configuration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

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
import com.microproject.field.InvalidFormulaException;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

/**
 * ActionLists and CellStyles share FormulaCatalog.  The XML digester binds id/name/add* by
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
		void formulaCatalogLoadsBuiltinTaskFormulasByFqcnPart2() {
				// Verify each builtin task formula FQCN from view.xml loads as a Formula subclass
				Formula nonCritical = FormulaFactory.addNormal("com.microproject.formula.builtin.NonCriticalTaskFormula", "test");
				Formula normal = FormulaFactory.addNormal("com.microproject.formula.builtin.NormalTaskFormula", "test");
				Formula subproject = FormulaFactory.addNormal("com.microproject.formula.builtin.SubprojectTaskFormula", "test");
				Formula summary = FormulaFactory.addNormal("com.microproject.formula.builtin.SummaryTaskFormula", "test");
				Formula trueFormula = FormulaFactory.addNormal("com.microproject.formula.builtin.TrueFormula", "test");

				assertNotNull(nonCritical, "NonCriticalTaskFormula must load");
				assertNotNull(normal, "NormalTaskFormula must load");
				assertNotNull(subproject, "SubprojectTaskFormula must load");
				assertNotNull(summary, "SummaryTaskFormula must load");
				assertNotNull(trueFormula, "TrueFormula must load");

				// Verify concrete types
				assertEquals(NonCriticalTaskFormula.class, nonCritical.getClass());
				assertEquals(NormalTaskFormula.class, normal.getClass());
				assertEquals(SubprojectTaskFormula.class, subproject.getClass());
				assertEquals(SummaryTaskFormula.class, summary.getClass());
				assertEquals(TrueFormula.class, trueFormula.getClass());
					}

					@Test
						void nonCriticalTaskFormulaPredicateMatchesNormalAndNotCritical() {
							NonCriticalTaskFormula formula = new NonCriticalTaskFormula();

							// Normal task (not critical, not summary) - ensure slack > threshold
							com.microproject.options.CalculationOption.getInstance().setCriticalSlackThreshold(-1L);
							NormalTask normalTask = createNormalTask();
							assertTrue(formula.evaluateTask(normalTask), "normal non-critical task matches");

							// Summary task (not normal) - should not match
							NormalTask summaryTask = createNormalTask();
							NormalTask child = createNormalTask();
							summaryTask.setWbsChildrenNodes(java.util.Collections.singletonList(com.microproject.node.NodeFactory.getInstance().createNode(child)));
							assertTrue(!formula.evaluateTask(summaryTask), "summary task does not match");
						}

					@Test
					void normalTaskFormulaPredicateMatchesNormal() {
						NormalTaskFormula formula = new NormalTaskFormula();

						// Normal task (not summary, not milestone, not external)
						NormalTask normalTask = createNormalTask();
						assertTrue(formula.evaluateTask(normalTask), "normal task matches");

						// Summary task (not normal) - should not match
						NormalTask summaryTask = createNormalTask();
						NormalTask child = createNormalTask();
						summaryTask.setWbsChildrenNodes(java.util.Collections.singletonList(com.microproject.node.NodeFactory.getInstance().createNode(child)));
						assertTrue(!formula.evaluateTask(summaryTask), "summary task does not match");
					}

					@Test
					void subprojectTaskFormulaPredicateMatchesSubproject() {
						SubprojectTaskFormula formula = new SubprojectTaskFormula();

						// Normal task (not subproject) - should not match
						NormalTask normalTask = createNormalTask();
						assertTrue(!formula.evaluateTask(normalTask), "normal task does not match");
					}

					@Test
						void summaryTaskFormulaPredicateMatchesSummaryAndProject() {
							SummaryTaskFormula formula = new SummaryTaskFormula();

							// Summary task (has children)
							NormalTask summaryTask = createNormalTask();
							NormalTask child = createNormalTask();
							summaryTask.setWbsChildrenNodes(java.util.Collections.singletonList(com.microproject.node.NodeFactory.getInstance().createNode(child)));
							assertTrue(formula.evaluateTask(summaryTask), "summary task matches");

							// Project instance - should match (handled by evaluate method)
							Project project = createProject();
							assertEquals(Boolean.TRUE, evaluateSilently(formula, project), "project instance matches");

							// Normal task (not summary) - should not match
							NormalTask normalTask = createNormalTask();
							assertTrue(!formula.evaluateTask(normalTask), "normal task does not match");
						}

						@Test
						void trueFormulaPredicateAlwaysReturnsTrue() {
							TrueFormula formula = new TrueFormula();

							// Any task returns true
							NormalTask normalTask = createNormalTask();
							assertEquals(Boolean.TRUE, evaluateSilently(formula, normalTask), "normal task returns true");

							// Project returns true
							Project project = createProject();
							assertEquals(Boolean.TRUE, evaluateSilently(formula, project), "project returns true");

							// Null returns true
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

					private Project createProject() {
						DataFactoryUndoController undoController = new DataFactoryUndoController();
						ResourcePool pool = ResourcePool.createRourcePool("test", undoController);
						Project project = Project.createProject(pool, undoController);
						NormalTask task = project.newNormalTaskInstance();
						task.setName("Task 1");
						project.getTaskOutlines().addToAll(task, null);
						project.recalculate();
						return project;
					}
				}
