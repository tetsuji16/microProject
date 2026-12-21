/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.transform.ViewTransformer;
import com.microproject.ui.view.model.transform.NodeCacheTransformer;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Task;
import com.microproject.formula.builtin.SummaryTaskFormula;
import com.microproject.undo.DataFactoryUndoController;

class NodeCacheTransformerTest {
    @Test
    void chartCachesWithTheSameViewNameKeepIndependentOrdinaryFilters() {
        var first = com.microproject.node.transform.ViewConfiguration.createLocalView("Histogram");
        var second = com.microproject.node.transform.ViewConfiguration.createLocalView("Histogram");
        var cacheA = new ViewNodeModelCache(createRefCache(createTestProject()), "Histogram", null, first);
        var cacheB = new ViewNodeModelCache(createRefCache(createTestProject()), "Histogram", null, second);
        assertTrue(first.getTransform() == cacheA.getViewTransformer());
        assertTrue(second.getTransform() == cacheB.getViewTransformer());
        cacheA.getViewTransformer().setUserFilterId("Filter.ResourcesWork");
        cacheB.getViewTransformer().setUserFilterId("Filter.ResourcesMaterial");
        first.getTransform().setUserFilterId(ViewTransformer.FILTER_NONE_ID);
        assertEquals(ViewTransformer.FILTER_NONE_ID, cacheA.getViewTransformer().getUserFilterId());
        assertEquals("Filter.ResourcesMaterial", cacheB.getViewTransformer().getUserFilterId());
    }


    @Test
    void projectSummaryTaskNotShownWhenFlagOff() {
        Project project = createTestProject();
        ReferenceNodeModelCache refCache = createRefCache(project);

        NodeCacheTransformer transformer = new NodeCacheTransformer("test", refCache, null);
        transformer.setShowProjectSummaryTask(false);

        VisibleNodes view = new VisibleNodes("test", transformer);
        VisibleDependencies deps = new VisibleDependencies("test-dependencies");
        view.setVisibleDependencies(deps);
        deps.setVisibleNodes(view);
        refCache.updateVisibleElements(view);

        List<GraphicNode> nodes = view.getElements();
        // Should not have project summary row at index 0
        assertFalse(nodes.isEmpty());
        // First node should be a task, not the project
        assertFalse(nodes.get(0).getNode().getImpl() instanceof Project);
    }

    @Test
    void projectSummaryTaskShownWhenFlagOn() {
        Project project = createTestProject();
        ReferenceNodeModelCache refCache = createRefCache(project);

        NodeCacheTransformer transformer = new NodeCacheTransformer("test", refCache, null);
        transformer.setShowProjectSummaryTask(true);

        VisibleNodes view = new VisibleNodes("test", transformer);
        VisibleDependencies deps = new VisibleDependencies("test-dependencies");
        view.setVisibleDependencies(deps);
        deps.setVisibleNodes(view);
        refCache.updateVisibleElements(view);

        List<GraphicNode> nodes = view.getElements();
        // Should have project summary row at index 0
        assertFalse(nodes.isEmpty());
        GraphicNode firstNode = nodes.get(0);
        assertTrue(firstNode.getNode().getImpl() instanceof Project, "First node should be Project");
        assertEquals(0, firstNode.getLevel(), "Project summary row should have level 0");
        assertTrue(firstNode.isSummary(), "Project summary row should be marked as summary");
        assertTrue(firstNode.isComposite(), "Project summary row should be marked as composite");
    }

    @Test
    void levelOffsetIncreasedWhenProjectSummaryTaskShown() {
        Project project = createTestProject();
        ReferenceNodeModelCache refCache = createRefCache(project);

        NodeCacheTransformer transformer = new NodeCacheTransformer("test", refCache, null);
        transformer.setShowProjectSummaryTask(true);

        VisibleNodes view = new VisibleNodes("test", transformer);
        VisibleDependencies deps = new VisibleDependencies("test-dependencies");
        view.setVisibleDependencies(deps);
        deps.setVisibleNodes(view);
        refCache.updateVisibleElements(view);

        List<GraphicNode> nodes = view.getElements();
        // Find a task node (should be at level 1 now instead of 0)
        boolean foundTask = false;
        for (GraphicNode node : nodes) {
            if (node.getNode().getImpl() instanceof NormalTask) {
                foundTask = true;
                assertEquals(1, transformer.getDisplayLevel(node), "Task display levels should be offset by 1");
            }
        }
        assertTrue(foundTask, "Should have at least one task node");
    }

    @Test
    void projectSummaryRowRemainsFirstWhenFilteredSortedAndGrouped() {
        Project project = createTestProject();
        ReferenceNodeModelCache refCache = createRefCache(project);
        NodeCacheTransformer transformer = new NodeCacheTransformer("test-filter-summary", refCache, value -> {
            ViewTransformer viewTransformer = (ViewTransformer) value;
            viewTransformer.setUserFilterId("Filter.Gantt");
            viewTransformer.setUserSorter("Sorter.Name", false);
            viewTransformer.setUserGrouperId("Grouper.Duration");
        });
        transformer.setShowProjectSummaryTask(true);

        VisibleNodes view = new VisibleNodes("test-filter-summary", transformer);
        VisibleDependencies deps = new VisibleDependencies("test-filter-summary-dependencies");
        view.setVisibleDependencies(deps);
        deps.setVisibleNodes(view);
        refCache.updateVisibleElements(view);

        List<GraphicNode> nodes = view.getElements();
        assertFalse(nodes.isEmpty(), "filtered tasks should leave a project summary row");
        assertTrue(nodes.get(0).getNode().getImpl() instanceof Project);
        assertEquals(0, transformer.getDisplayLevel(nodes.get(0)));
        assertTrue(nodes.stream().filter(GraphicNode::isGroup).allMatch(node -> transformer.getDisplayLevel(node) > 0),
                "group levels should be shifted below the project summary row");
    }

    @Test
    void projectSummaryTaskEndDateMatchesProjectEnd() {
        Project project = createTestProject();
        ReferenceNodeModelCache refCache = createRefCache(project);

        NodeCacheTransformer transformer = new NodeCacheTransformer("test", refCache, null);
        transformer.setShowProjectSummaryTask(true);

        VisibleNodes view = new VisibleNodes("test", transformer);
        VisibleDependencies deps = new VisibleDependencies("test-dependencies");
        view.setVisibleDependencies(deps);
        deps.setVisibleNodes(view);
        refCache.updateVisibleElements(view);

        List<GraphicNode> nodes = view.getElements();
        GraphicNode projectSummaryNode = nodes.get(0);
        long projectEnd = project.getEnd();
        long summaryEnd = projectSummaryNode.getEnd();
        assertEquals(projectEnd, summaryEnd, "Project summary row end should match project end");
    }

    @Test
    void projectSummaryRowUsesSummaryBarStyleFormula() throws Exception {
        Project project = createTestProject();
        assertEquals(Boolean.TRUE, new SummaryTaskFormula().evaluate(project),
                "the whole-project row should qualify for the existing summary task bar style");
    }

    // Issue #1844: a Duration group heading uses the owning project's day length.
    @org.junit.jupiter.params.ParameterizedTest(name = "{0}-hour day")
    @org.junit.jupiter.params.provider.CsvSource({ "6", "8" })
    void durationGroupNameUsesTheProjectDayLength(int hoursPerDay) {
        DataFactoryUndoController undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool("duration-group", undo), undo);
        project.setDurationDefaults(new com.microproject.datatype.DurationDefaults(hoursPerDay * 60.0D,
            hoursPerDay * 300.0D, 20.0D, com.microproject.datatype.TimeUnit.HOURS, com.microproject.datatype.TimeUnit.HOURS));
        NormalTask task = project.newNormalTaskInstance();
        task.setName("One project day");
        project.getTaskOutlines().addToAll(task, null);
        task.setDuration(com.microproject.datatype.Duration.getInstance(1.0D, com.microproject.datatype.TimeUnit.DAYS,
            project.getDurationDefaults()));
        project.recalculate();
        ReferenceNodeModelCache refCache = createRefCache(project);
        NodeCacheTransformer transformer = new NodeCacheTransformer("test-duration-group", refCache, value -> {
            ViewTransformer viewTransformer = (ViewTransformer) value;
            viewTransformer.setUserGrouperId("Grouper.Duration");
        });
        VisibleNodes view = new VisibleNodes("test-duration-group", transformer);
        VisibleDependencies deps = new VisibleDependencies("test-duration-group-dependencies");
        view.setVisibleDependencies(deps);
        deps.setVisibleNodes(view);
        refCache.updateVisibleElements(view);

        List<String> groups = view.getElements().stream().filter(GraphicNode::isGroup)
            .map(node -> ((Task) node.getNode().getImpl()).getName()).toList();
        assertEquals(List.of(com.microproject.i18n.Messages.getString("Field.duration") + ": 1 day"), groups);
    }

    private Project createTestProject() {
        DataFactoryUndoController undo = new DataFactoryUndoController();
        ResourcePool pool = ResourcePool.createRourcePool("test", undo);
        Project project = Project.createProject(pool, undo);
        // Add a couple of tasks
        NormalTask task1 = project.newNormalTaskInstance();
        task1.setName("Task 1");
        NormalTask task2 = project.newNormalTaskInstance();
        task2.setName("Task 2");
        // Add tasks to all outlines so they appear in the hierarchy
        project.getTaskOutlines().addToAll(task1, null);
        project.getTaskOutlines().addToAll(task2, null);
        project.recalculate();
        return project;
    }

    private ReferenceNodeModelCache createRefCache(Project project) {
        ReferenceNodeModelCache refCache = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
        refCache.update();
        return refCache;
    }
}
