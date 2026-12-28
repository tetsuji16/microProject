/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.model.resource;

import java.util.Objects;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CannotRedoException;
import javax.swing.undo.CannotUndoException;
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
import com.microproject.undo.EditSupport;
import com.microproject.undo.UndoEditTargets;

/** An existing direct-share resource rename belongs to the document whose sheet receives the edit,
 * not to a retired resource-pool history owner. Old histories stay where they were. */
public final class ResourceNameCommand {
    private ResourceNameCommand() { }

    /** Intercepts only the confirmed retired-pool route; unsupported file-backed ownership is refused. */
    public static boolean requiresDocumentHistory(Node node, Field field) {
        return node != null && node.getImpl() instanceof ResourceImpl resource
            && "Field.name".equals(field.getId()) && resource.getResourcePool() != null
            && resource.getResourcePool().hasRetiredHistoryOwner();
    }

    public static void rename(Project owner, NodeModel model, Node node, Field field,
            Object source, Object value, FieldContext context) throws FieldParseException {
        if (!requiresDocumentHistory(node, field)) throw refused();
        var resource = (ResourceImpl) node.getImpl();
        var pool = resource.getResourcePool();
        var captured = context == null ? new FieldContext() : context.copy();
        var support = owner == null || owner.getUndoController() == null ? null : owner.getUndoController().getEditSupport();
        if (support == null || !support.mayStartGuardedCommand() || captured.isRound()
                || !pool.getUndoController().getEditSupport().mayStartGuardedCommand()) throw refused();
        ResourceFieldMutationService.getInstance().execute(resource, support, () -> State.capture(resource), () -> {
            if (!admitted(owner, pool, model, node, resource)) throw refused();
            State before = State.capture(resource);
            field.setValue(node, model, source, value, captured);
            State after = State.capture(resource);
            if (before.matches(after)) return;
            pool.setGroupDirty(true); // authored resource name is saved by every live direct sharer
            support.postEdit(new RenameEdit(owner, pool, model, node, resource, field, captured, before, after));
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
            && former.getDataFactory() instanceof Project closed
            && SharedResourcePoolService.isDirectShareOwner(closed)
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
    private static final class RenameEdit extends AbstractUndoableEdit implements EditSupport.ReplayPreflight, UndoEditTargets.Targeted {
        private static final long serialVersionUID = 1L;
        private final Project owner;
        private final ResourcePool pool;
        private final NodeModel model;
        private final Node node;
        private final ResourceImpl resource;
        private final Field name;
        private final FieldContext context;
        private final State before, after;

        RenameEdit(Project owner, ResourcePool pool, NodeModel model, Node node, ResourceImpl resource,
                Field name, FieldContext context, State before, State after) {
            this.owner = owner; this.pool = pool; this.model = model; this.node = node;
            this.resource = resource; this.name = name; this.context = context;
            this.before = before; this.after = after;
        }

        @Override public java.util.Collection<?> editTargets() { return java.util.List.of(node); }
        @Override public String getPresentationName() { return name.toString(); }

        @Override public String refusalMessageKey() { return "Message.sharedResourceHistoryChanged"; }

        @Override public boolean permitsReplay(boolean undo) {
            return ProjectMutationState.coordinated(() -> admitted(owner, pool, model, node, resource)
                && State.capture(resource).matches(undo ? after : before));
        }

        private void apply(State expected, State target) throws FieldParseException {
            ResourceFieldMutationService.getInstance().execute(resource, null, () -> State.capture(resource), () -> {
                if (!admitted(owner, pool, model, node, resource) || !expected.matches(State.capture(resource))) throw refused();
                name.restoreValue(resource, resource, target.name(), context);
                Configuration.getFieldFromId("Field.initials").restoreValue(resource, resource, target.initials(), context);
                if (target.calendar() != null && target.calendar() == resource.getWorkCalendar())
                    target.calendar().setName(target.calendarName());
                if (!target.matches(State.capture(resource))) throw refused();
                pool.setGroupDirty(true);
            }, resource);
        }

        @Override public void undo() {
            if (!canUndo()) throw new CannotUndoException();
            try { apply(after, before); }
            catch (FieldParseException failure) { var error = new CannotUndoException(); error.initCause(failure); throw error; }
            super.undo();
        }

        @Override public void redo() {
            if (!canRedo()) throw new CannotRedoException();
            try { apply(before, after); }
            catch (FieldParseException failure) { var error = new CannotRedoException(); error.initCause(failure); throw error; }
            super.redo();
        }
    }
}
