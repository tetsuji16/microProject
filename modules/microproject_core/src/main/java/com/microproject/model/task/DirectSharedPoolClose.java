/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.task;

import java.util.List;
import com.microproject.model.assignment.Assignment;
import com.microproject.configuration.Settings;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.node.model.AssignmentNodeModel;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;

/** Removes live resource-side projections belonging to a retired direct-share document. */
final class DirectSharedPoolClose {
    private DirectSharedPoolClose() { }

    static void retireAssignments(Project retired) {
        var pool = retired.getResourcePool();
        if (pool == null) return;
        List<Project> survivors = pool.getProjects();
        if (survivors.isEmpty()) return;
        boolean directOnly = SharedResourcePoolService.isDirectShareOwner(retired)
            && survivors.stream().allMatch(SharedResourcePoolService::isDirectShareOwner);
        Project reservationOwner = null;
        Map<Task, Task> reservationTasks = new IdentityHashMap<>();

        for (var resource : pool.getResourceList()) {
            var assignments = resource.getAssignments();
            List<Assignment> retiring = assignments.stream()
                .filter(Assignment.class::isInstance).map(Assignment.class::cast)
                .filter(assignment -> !assignment.isDefault()
                    && assignment.getTask() != null && assignment.getTask().getProject() == retired)
                .toList();
            for (Assignment assignment : retiring) {
                if (directOnly) {
                    // Direct sharing has no saved reservation contract. Retire only its live projection.
                    if (assignments.removeIf(candidate -> candidate == assignment)) {
                        pool.advanceCoordinationRevision();
                        retireOutlineProjection(pool, assignment);
                        ProjectMutationState.publishAfterAllScopes(() ->
                            pool.getObjectEventManager().fireUpdateEvent(pool, resource));
                    }
                } else {
                    // A saved pool must keep the booking, but its assignment can no longer retain the
                    // full closed document. Rebind its task snapshot to one read-only owner shell per document.
                    if (reservationOwner == null) reservationOwner = createReservationOwner(retired, pool);
                    Task reservationTask = reservationTasks.get(assignment.getTask());
                    if (reservationTask == null) {
                        Task sourceTask = assignment.getTask();
                        reservationTask = detachedTaskSnapshot(sourceTask);
                        reservationTasks.put(sourceTask, reservationTask);
                    }
                    assignment.retainAsPoolReservation(retired, reservationOwner, reservationTask);
                    pool.advanceCoordinationRevision();
                    ProjectMutationState.publishAfterAllScopes(() ->
                        pool.getObjectEventManager().fireUpdateEvent(pool, resource));
                }
            }
        }
    }

    private static Task detachedTaskSnapshot(Task source) {
        return ProjectMutationState.coordinated(() -> {
            Project sourceProject = source.getProject();
            Project sourceOwner = source.getOwningProject();
            source.setProject(null);
            source.setOwningProject(null);
            try {
                Task snapshot = (Task) source.clone();
                snapshot.setId(source.getId());
                snapshot.setUniqueId(source.getUniqueId());
                return snapshot;
            } finally {
                source.setProject(sourceProject);
                source.setOwningProject(sourceOwner);
            }
        });
    }

    private static Project createReservationOwner(Project closed, ResourcePool pool) {
        Project reservation = Project.createProject(pool, new DataFactoryUndoController());
        reservation.setWorkCalendar(closed.getWorkCalendar());
        reservation.setName(closed.getName());
        reservation.setFileName(closed.getFileName());
        reservation.setId(closed.getId());
        reservation.setUniqueId(closed.getUniqueId());
        reservation.setStatusDate(closed.getStatusDate());
        reservation.initialize(false, false);
        reservation.setForward(closed.isForward());
        reservation.setStart(closed.getStart());
        reservation.disconnect();
        reservation.setReadOnly(true);
        reservation.setGroupDirty(false);
        return reservation;
    }

    private static void retireOutlineProjection(ResourcePool pool, Assignment assignment) {
        Set<NodeModel> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < Settings.numHierarchies(); i++) {
            NodeModel outline = pool.getResourceOutline(i);
            if (!(outline instanceof AssignmentNodeModel projection) || !seen.add(outline)) continue;
            Node node = outline.search(assignment);
            if (node == null || node.getImpl() != assignment || node.getParent() == null) continue;
            // Projection-only removal: EVENT would invoke AssignmentService and mutate the retired task.
            projection.remove(node, NodeModel.SILENT, false, false);
            ProjectMutationState.publishAfterAllScopes(() -> outline.getHierarchy().fireRemoval(new Node[]{node}));
        }
    }

}
