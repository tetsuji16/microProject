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
import java.util.Set;
import com.microproject.model.resource.ResourcePool;
import com.microproject.transaction.ProjectMutationState;

/** Removes live resource-side projections belonging to a retired direct-share document. */
final class DirectSharedPoolClose {
    private DirectSharedPoolClose() { }

    static void retireAssignments(Project retired) {
        var pool = retired.getResourcePool();
        if (pool == null || !isDirectOwner(retired)) return;
        // An explicitly saved resource pool can show allocations from closed sharer files.
        // Do not decide that file-backed contract here or retire a still-owned pool.
        List<Project> survivors = pool.getProjects();
        if (survivors.isEmpty() || survivors.stream().anyMatch(project -> project == retired || !isDirectOwner(project))) return;

        for (var resource : pool.getResourceList()) {
            var assignments = resource.getAssignments();
            List<Assignment> retiring = assignments.stream()
                .filter(Assignment.class::isInstance).map(Assignment.class::cast)
                .filter(assignment -> !assignment.isDefault()
                    && assignment.getTask() != null && assignment.getTask().getProject() == retired)
                .toList();
            for (Assignment assignment : retiring) {
                // This is a projection retirement after accepted close, not deleting a task assignment.
                // The closed document's task-side model/file and the other owners' histories are untouched.
                if (assignments.removeIf(candidate -> candidate == assignment)) {
                    pool.advanceCoordinationRevision();
                    retireOutlineProjection(pool, assignment);
                    ProjectMutationState.publishAfterAllScopes(() ->
                        pool.getObjectEventManager().fireUpdateEvent(pool, resource));
                }
            }
        }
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

    private static boolean isDirectOwner(Project project) {
        return !project.isResourcePoolProject() && project.getSharedResourcePoolFile() == null
            && project.getSharedResourcePoolProjectId() == 0L && !project.isSharedResourcePoolUnresolved()
            && !project.isOpenedAsSubproject() && project.getContainingSubprojectTask() == null
            && project.getReferringSubprojectTasks().isEmpty();
    }
}
