/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.resource;

import java.util.Objects;
import com.microproject.configuration.Configuration;
import com.microproject.field.Field;
import com.microproject.field.FieldContext;
import com.microproject.field.FieldParseException;
import com.microproject.i18n.Messages;
import com.microproject.model.task.Project;
import com.microproject.model.calendar.WorkCalendar;
import com.microproject.node.Node;
import com.microproject.node.model.NodeModel;
import com.microproject.transaction.ProjectMutationState;
import com.microproject.undo.FieldEdit;

/** An edit to an existing direct-share resource's name or initials belongs to the document whose sheet receives the edit,
 * not to a retired resource-pool history owner. Old histories stay where they were. */
public final class ResourceNameCommand {
    private ResourceNameCommand() { }

    /** Intercepts only the confirmed retired-pool route; unsupported file-backed ownership is refused. */
    public static boolean requiresDocumentHistory(Node node, Field field) {
        return node != null && node.getImpl() instanceof ResourceImpl resource
            && ("Field.name".equals(field.getId()) || "Field.initials".equals(field.getId()))
            && resource.getResourcePool() != null
            && resource.getResourcePool().hasRetiredHistoryOwner();
    }

    public static void edit(Project owner, NodeModel model, Node node, Field field,
            Object source, Object value, FieldContext context) throws FieldParseException {
        if (!requiresDocumentHistory(node, field)) throw refused();
        var resource = (ResourceImpl) node.getImpl();
        var pool = resource.getResourcePool();
        var captured = context == null ? new FieldContext() : context.copy();
        var support = owner == null || owner.getUndoController() == null ? null : owner.getUndoController().getEditSupport();
        if (support == null || !support.mayStartGuardedCommand() || captured.isRound()
                || !pool.getUndoController().getEditSupport().mayStartGuardedCommand()) throw refused();
        ResourceFieldMutationService.getInstance().execute(resource, support, () -> State.capture(resource), () -> {
            if (!admitted(owner, pool, model, node, resource)
                    || ("Field.initials".equals(field.getId()) && (resource.getName() == null || resource.getName().isBlank())))
                throw refused(); // the initials editor is not a resource-creation route
            State before = State.capture(resource);
            field.setValue(node, model, source, value, captured);
            State after = State.capture(resource);
            if (before.matches(after)) return;
            pool.setGroupDirty(true); // authored resource identity is saved by every live direct sharer
            FieldEdit.postGuardedReplay(support, new IdentityHistory(owner, pool, model, node, resource, field, captured, before, after));
        }, source);
    }

    private static boolean admitted(Project owner, ResourcePool pool, NodeModel model, Node node, ResourceImpl resource) {
        if (owner == null || pool == null || owner.isReadOnly() || owner.getUndoController() == null
                || owner.getUndoController().isOwnerRetired() || owner.getResourcePool() != pool
                || resource.getResourcePool() != pool || model != pool.getResourceOutline()
                || node.getImpl() != resource || model.search(resource) != node
                || pool.getProjects().stream().noneMatch(project -> project == owner)) return false;
        var former = pool.getUndoController();
        return former != null && former.isOwnerRetired()
            && former.hasRetiredDirectShareOwner()
            && pool.getProjects().stream().allMatch(project -> !project.isReadOnly()
                && SharedResourcePoolService.isDirectShareOwner(project));
    }

    private static FieldParseException refused() {
        return new FieldParseException(Messages.getString("Message.sharedResourceEditUnavailable"));
    }

    private record State(String name, String initials, WorkCalendar calendar, String calendarName) {
        static State capture(ResourceImpl resource) {
            WorkCalendar calendar = resource.getWorkCalendar();
            return new State(resource.getName(), resource.getInitials(), calendar, calendar == null ? null : calendar.getName());
        }
        boolean matches(State other) {
            return other != null && calendar == other.calendar && Objects.equals(name, other.name)
                && Objects.equals(initials, other.initials) && Objects.equals(calendarName, other.calendarName);
        }
    }

    /** Rename also fills blank initials and changes the resource calendar name;
     * stale values or a replacement calendar may not be overwritten. */
    private static final class IdentityHistory implements FieldEdit.GuardedReplay {
        private final Project owner;
        private final ResourcePool pool;
        private final NodeModel model;
        private final Node node;
        private final ResourceImpl resource;
        private final Field field;
        private final FieldContext context;
        private final State before, after;

        IdentityHistory(Project owner, ResourcePool pool, NodeModel model, Node node, ResourceImpl resource,
                Field field, FieldContext context, State before, State after) {
            this.owner = owner; this.pool = pool; this.model = model; this.node = node;
            this.resource = resource; this.field = field; this.context = context;
            this.before = before; this.after = after;
        }

        @Override public java.util.Collection<?> editTargets() { return java.util.List.of(node); }
        @Override public String presentationName() { return field.toString(); }

        @Override public String refusalMessageKey() { return "Message.sharedResourceHistoryChanged"; }

        @Override public boolean permitsReplay(boolean undo) {
            return ProjectMutationState.coordinated(() -> admitted(owner, pool, model, node, resource)
                && State.capture(resource).matches(undo ? after : before));
        }

        private void apply(State expected, State target) throws FieldParseException {
            ResourceFieldMutationService.getInstance().execute(resource, null, () -> State.capture(resource), () -> {
                if (!admitted(owner, pool, model, node, resource) || !expected.matches(State.capture(resource))) throw refused();
                if ("Field.initials".equals(field.getId())) {
                    field.restoreValue(resource, resource, target.initials(), context);
                } else {
                    // The rename may have given the resource a calendar of its own (#4120); only that one takes a name back.
                    new ResourceCalendarState.Replay(target.name(), target.calendar(),
                        target.calendar() == expected.calendar() ? target.calendarName() : null)
                        .apply(resource, name -> field.restoreValue(resource, resource, name, context));
                    Configuration.getFieldFromId("Field.initials").restoreValue(resource, resource, target.initials(), context);
                }
                if (!target.matches(State.capture(resource))) throw refused();
                pool.setGroupDirty(true);
            }, resource);
        }

        @Override public void replay(boolean undo) throws FieldParseException {
            apply(undo ? after : before, undo ? before : after);
        }
    }
}
