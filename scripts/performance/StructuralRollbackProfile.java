/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.node.Node;
import com.microproject.node.NodeFactory;
import com.microproject.node.model.NodeModel;
import com.microproject.undo.DataFactoryUndoController;

/** Diagnostic process only; no changes to the shipping class or ordinary tests. */
public final class StructuralRollbackProfile {
    private static final com.sun.management.ThreadMXBean ALLOCATION =
            java.lang.management.ManagementFactory.getPlatformMXBean(com.sun.management.ThreadMXBean.class);
    static long allocated() {
        if (!ALLOCATION.isThreadAllocatedMemoryEnabled()) throw new IllegalStateException("Allocation counters disabled");
        return ALLOCATION.getCurrentThreadAllocatedBytes();
    }
    static long capturedBytes;
    static long capturedNanos;
    static int captureCalls;

    @FunctionalInterface
    private interface Operation {
        void run() throws Exception;
    }

    private static void measure(int round, String action, Operation operation) throws Exception {
        capturedNanos = 0;
        captureCalls = 0;
        capturedBytes = 0;
        long start = System.nanoTime();
        operation.run();
        long elapsed = System.nanoTime() - start;
        if (captureCalls != 1 || capturedNanos <= 0 || capturedNanos > elapsed)
            throw new AssertionError("Expected exactly one timed capture for " + action);
        System.out.printf(Locale.ROOT, "%d,%s,%d,%d,%.3f,%.3f,%.3f%n", round, action, captureCalls, capturedBytes,
                capturedNanos / 1e6, (elapsed - capturedNanos) / 1e6, elapsed / 1e6);
    }

    public static void main(String[] args) throws Exception {
        int size = Integer.parseInt(args[0]);
        int rounds = Integer.parseInt(args[1]);
        if (size < 12 || size % 2 != 0 || rounds < 1)
            throw new IllegalArgumentException("Expected an even task count >=12 and positive rounds");
        System.out.println("round,action,capture_calls,capture_bytes,capture_ms,other_ms,total_ms");
        for (int i = 1; i <= rounds; i++) run(i, size);
    }

    private static void run(int round, int size) throws Exception {
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool("profile", undo), undo);
        List<NormalTask> tasks = new ArrayList<>();
        List<Node> nodes = new ArrayList<>();
        for (int i = 0; i < size; i++) {
            var task = new NormalTask(project);
            project.connectTask(task);
            task.setName("Task " + i);
            task.setRawDuration(28_800_000L);
            tasks.add(task);
            nodes.add(NodeFactory.getInstance().createNode(task));
        }
        project.getTaskModel().add(null, nodes, NodeModel.NORMAL);
        // Only fixture assembly skips command publication. The timed calls below do not.
        int half = size / 2;
        for (int i = 0; i < half; i++) {
            for (int offset = 0; offset < 4; offset++) {
                var a = tasks.get(i);
                var b = tasks.get(half + (i + offset) % half);
                var link = Dependency.getInstance(a, b, DependencyType.FS, 0L);
                a.getSuccessorList().add(link);
                b.getPredecessorList().add(link);
            }
        }
        BulkScheduleBuilder.initialize(project, false, false);
        undo.clear();
        Set<Object> members = Collections.newSetFromMap(new IdentityHashMap<>());
        members.addAll(tasks);
        long links = tasks.stream().mapToLong(t -> t.getSuccessorList().stream()
                .filter(d -> members.contains(((Dependency) d).getSuccessor())).count()).sum();
        if (project.getTaskList().size() != size || links != 2L * size)
            throw new AssertionError("Unexpected task/dependency count");
        var first = tasks.get(0);
        var last = tasks.get(size - 1);
        Dependency[] edge = new Dependency[1];
        measure(round, "link", () -> edge[0] = DependencyService.getInstance()
                .newDependency(first, last, DependencyType.FS, 0L, project));
        if (!first.getSuccessorList().contains(edge[0]) || !last.getPredecessorList().contains(edge[0]))
            throw new AssertionError("Link missing");
        measure(round, "undo-link", undo::undo);
        if (first.getSuccessorList().contains(edge[0]) || last.getPredecessorList().contains(edge[0]))
            throw new AssertionError("Undo did not remove the link");
        Node parent = (Node) nodes.get(0).getParent();
        int before = parent.getChildCount();
        // Same insertion as ViewNodeModelCache.insertNode before the first visible row.
        measure(round, "insert-row", () -> project.getTaskModel().newNode(parent, 0, NodeModel.NORMAL));
        if (parent.getChildCount() != before + 1 || parent.getChildAt(1) != nodes.get(0))
            throw new AssertionError("Missing or misplaced inserted row");
    }
}
