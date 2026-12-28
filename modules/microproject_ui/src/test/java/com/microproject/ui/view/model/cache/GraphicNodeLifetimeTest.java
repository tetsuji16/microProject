/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.model.cache;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.node.NodeFactory;
import com.microproject.schedule.ScheduleInterval;
import com.microproject.schedule.ScheduleService;
import com.microproject.undo.DataFactoryUndoController;

class GraphicNodeLifetimeTest {
    record Fixture(Project project, GraphicNode retained, WeakReference<GraphicNode> discarded) {}

    private static Fixture create() {
        var undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool("graphic node lifetime", undo), undo);
        project.initialize(false, false);
        var task = project.createScriptedTask();
        task.setName("Schedule");
        project.recalculate();

        var live = new GraphicNode(NodeFactory.getInstance().createNode(task), 1);
        live.setScheduleCaching(true);
        live.updateScheduleCache();
        var expected = new ArrayList<ScheduleInterval>();
        ScheduleService.getInstance().consumeIntervals(task, expected::add);
        assertFalse(expected.isEmpty());
        assertEquals(Math.max(expected.size(), 1), live.getIntervalCount());
        assertEquals(expected.getFirst().getStart(), live.getStart());
        assertEquals(expected.getLast().getEnd(), live.getEnd());
        assertEquals(expected.size(), live.intervals.size());

        // A second refresh replaces, not appends, cached intervals.
        live.updateScheduleCache();
        assertEquals(expected.size(), live.intervals.size());
        assertEquals(expected.getFirst().getStart(), live.getStart());
        assertEquals(expected.getLast().getEnd(), live.getEnd());

        var abandoned = new GraphicNode(NodeFactory.getInstance().createNode(task), 1);
        abandoned.setScheduleCaching(true);
        abandoned.updateScheduleCache();
        assertEquals(expected.size(), abandoned.intervals.size());
        return new Fixture(project, live, new WeakReference<>(abandoned));
    }

    @Test
    void updatingAnAbandonedNodeDoesNotTransferOwnershipToTheScheduleConsumer() throws Exception {
        var fixture = create();
        for (int i = 0; i < 40 && !fixture.discarded().refersTo(null); i++) {
            System.gc();
            Thread.sleep(25);
        }
        assertTrue(fixture.discarded().refersTo(null), "last cache update must not keep its GraphicNode alive");
        assertFalse(fixture.retained().intervals.isEmpty());
        Reference.reachabilityFence(fixture);
    }
}
