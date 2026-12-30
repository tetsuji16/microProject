/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.task;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.DataFactoryUndoController;

/** Removes live resource-side projections belonging to a retired direct-share document. */
final class DirectSharedPoolClose {
    private DirectSharedPoolClose() { }

    static void retireAssignments(Project retired) {
        Set<ResourcePool> affectedPools = Collections.newSetFromMap(new IdentityHashMap<>());
        if (retired.getResourcePool() != null) affectedPools.add(retired.getResourcePool());
        // Consolidated tasks live in their displaying master's task list, but their bookings
        // stay in the child's resource pool. When the child retired first, the second close
        // must visit that pool even if the master does not share it. Only follow actual
        // retired owners displayed by this project; no unrelated pool or live owner is added.
        for (Task task : retired.getTaskList()) {
            Project owner = task.getOwningProject();
            if (task.getProject() != retired || owner == null || owner == retired || !alreadyRetired(owner)) continue;
            affectedPools.add(owner.getResourcePool());
        }
        for (ResourcePool pool : affectedPools) retirePoolAssignments(retired, pool);
    }

    private static void retirePoolAssignments(Project retired, ResourcePool pool) {
        List<Project> survivors = pool.getProjects();
        if (survivors.isEmpty() || survivors.stream().anyMatch(project -> project == retired)) return;
        boolean directOnly = SharedResourcePoolService.isDirectShareOwner(retired)
            && survivors.stream().allMatch(SharedResourcePoolService::isDirectShareOwner);
        Map<Project, Project> reservationOwners = new IdentityHashMap<>();
        Map<Task, Task> reservationTasks = new IdentityHashMap<>();

        for (var resource : pool.getResourceList()) {
            var assignments = resource.getAssignments();
            List<Assignment> retiring = assignments.stream()
                .filter(Assignment.class::isInstance).map(Assignment.class::cast)
                .filter(assignment -> belongsToClosingDocument(assignment, retired))
                .toList();
            for (Assignment assignment : retiring) {
                Project owner = assignment.getOwningProject();
                if (owner == retired && directOnly) {
                    // Direct sharing has no saved reservation contract. Retire only its live projection.
                    if (assignments.removeIf(candidate -> candidate == assignment)) {
                        pool.advanceCoordinationRevision();
                        pool.retireAssignmentProjection(assignment, true);
                        ProjectMutationState.publishAfterAllScopes(() ->
                            pool.getObjectEventManager().fireUpdateEvent(pool, resource));
                    }
                } else {
                    // A saved pool must keep the booking, but its assignment can no longer retain the
                    // full closed document. Rebind its task snapshot to one read-only owner shell per document.
                    Project reservationOwner = reservationOwners.computeIfAbsent(owner, closed -> createReservationOwner(closed, pool));
                    Task reservationTask = reservationTasks.get(assignment.getTask());
                    if (reservationTask == null) {
                        Task sourceTask = assignment.getTask();
                        reservationTask = sourceTask.detachedReservationSnapshot();
                        reservationTasks.put(sourceTask, reservationTask);
                    }
                    assignment.retainAsPoolReservation(owner, reservationOwner, reservationTask);
                    pool.advanceCoordinationRevision();
                    ProjectMutationState.publishAfterAllScopes(() ->
                        pool.getObjectEventManager().fireUpdateEvent(pool, resource));
                }
            }
        }
    }

    private static boolean belongsToClosingDocument(Assignment assignment, Project retiring) {
        if (assignment.isDefault() || assignment.getTask() == null
                || assignment.getRetainedPoolReservationIdentity() != null) return false;
        Task task = assignment.getTask();
        Project owner = assignment.getOwningProject();
        Project display = task.getProject();
        if (owner == null || display == null || owner != retiring && display != retiring) return false;
        boolean linked = owner.isOpenedAsSubproject() || owner.getContainingSubprojectTask() != null
                || !owner.getReferringSubprojectTasks().isEmpty();
        if (!linked) return owner == retiring && display == retiring;
        if (owner.getSharedResourcePoolFile() == null || owner.getSharedResourcePoolFile().isBlank()
                || owner.isSharedResourcePoolUnresolved() || task.getOwningProject() != owner) return false;
        // The explicit saved booking belongs to the child but is rendered in the master.
        // Leave both identities intact while either document is open. The second close,
        // regardless of order, transfers the booking to its actual owner's snapshot.
        return owner == display || alreadyRetired(owner == retiring ? display : owner);
    }

    private static boolean alreadyRetired(Project project) {
        return project.getUndoController() != null && project.getUndoController().isOwnerRetired()
                && project.getResourcePool() != null
                && project.getResourcePool().getProjects().stream().noneMatch(live -> live == project);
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
        // Work and duration conversions of the booking keep the units of its own document.
        if (closed.getCalendarOption() != null) reservation.setCalendarOption(closed.getCalendarOption().copy());
        reservation.setDurationDefaults(closed.getDurationDefaults());
        reservation.disconnect();
        reservation.setReadOnly(true);
        reservation.setGroupDirty(false);
        return reservation;
    }
}
