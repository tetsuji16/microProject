/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.view.views;

import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.Container;
import java.util.concurrent.FutureTask;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.*;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.node.Node;

class TaskFormDraftTest {
    record F(Project project, NormalTask task, TaskFormView form, Node row, DataFactoryUndoController undo) {
        JTextField name() { return find(form, JTextField.class, "Field.name"); }
        JTextField duration() { return find(form, JTextField.class, "Field.duration"); }
        JButton button(String key) { return find(form, JButton.class, "TaskForm.button." + key); }
    }
    static <T extends Component> T find(Container c, Class<T> type, String id) {
        for (Component p : c.getComponents()) {
            if (type.isInstance(p) && (id.equals(p.getName()) || (p.getName()==null && p instanceof JButton b && b.getText().equals(com.microproject.i18n.Messages.getString(id))))) return type.cast(p);
            if (p instanceof Container child) {
                T found = find(child, type, id);
                if (found != null) return found;
            }
        }
        return null;
    }
    static void run(java.util.function.Consumer<F> check) throws Exception {
        var body = new FutureTask<Void>(() -> {
            var undo = new DataFactoryUndoController();
            Project p = Project.createProject(ResourcePool.createRourcePool("task-form-draft",undo),undo);
            p.initialize(false,false);
            var task = p.createScriptedTask(); task.setName("Before");
            p.connectTask(task); p.getTaskOutlines().addToAll(task,null); p.recalculate();
            Node node=p.getTaskModel().search(task);
            var form = new TaskFormView(p,null);
            form.showSelection(node);
            undo.discardAllEdits();
            check.accept(new F(p,task,form,node,undo));
            return null;
        });
        SwingUtilities.invokeAndWait(body);
        body.get();
    }
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(longs = {1234567890L, -1234567890L})
    void yearlessDeadlineUsesPrecedingTaskAndIsUndoable(long sourceUid) throws Exception { run(f -> {
        long june3 = java.time.Instant.parse("2030-06-03T17:00:00Z").toEpochMilli();
        f.task().setDeadline(june3);
        NormalTask second = new NormalTask(f.project());
        second.setUniqueId(sourceUid);
        f.project().initializeId(second);
        second.setName("Second"); f.project().connectTask(second);
        f.project().getTaskOutlines().addToAll(second,null); f.project().recalculate();
        assertEquals(sourceUid, second.getUniqueId(), "deterministic source identity");
        var details = new TaskFormView(f.project(), null, true); details.showSelection(f.project().getTaskModel().search(second));
        f.undo().discardAllEdits();
        long before = second.getDeadline();
        find(details, JTextField.class, "Field.deadline").setText("６／６");
        find(details, JButton.class, "TaskForm.button.ok").doClick(0);
        var local = java.time.Instant.ofEpochMilli(second.getDeadline()).atZone(
            com.microproject.util.DateTime.calendarInstance().getTimeZone().toZoneId());
        assertEquals(java.time.LocalDate.of(2030,6,6), local.toLocalDate());
        long after = second.getDeadline();
        f.undo().undo(); assertEquals(before, second.getDeadline());
        f.undo().redo(); assertEquals(after, second.getDeadline());
        assertDoesNotThrow(() -> {
            var bytes = new java.io.ByteArrayOutputStream();
            var importer = new com.microproject.exchange.MpoFileImporter();
            assertTrue(importer.saveProject(f.project(), bytes));
            // Generated local UIDs can be negative after earlier loads. The native archive maps
            // them to stable positive MSPDI UIDs; follow that exact identity rather than assuming
            // that a freshly minted in-memory UID is also the serialized one.
            byte[] archive = bytes.toByteArray();
            tools.jackson.databind.JsonNode identities = null;
            try (var zip = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(archive))) {
                for (var entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                    if ("changes/task-identities.json".equals(entry.getName())) {
                        identities = new tools.jackson.databind.ObjectMapper().readTree(zip.readAllBytes());
                        break;
                    }
                }
            }
            assertNotNull(identities, "saved task identity map");
            var serialized = identities.get(Long.toString(second.getUniqueId()));
            assertNotNull(serialized, "second task mapped in archive");
            assertTrue(serialized.isIntegralNumber() && serialized.canConvertToLong(), "serialized UID");
            assertTrue(serialized.longValue() > 0, "source UID mapped to positive serialized UID");
            var reopened = importer.loadProject(new java.io.ByteArrayInputStream(archive));
            var reloaded = reopened.findByUniqueId(serialized.longValue());
            assertNotNull(reloaded, "second task resolves by serialized identity");
            assertEquals("Second", reloaded.getName());
            assertEquals(after, reloaded.getDeadline());
        });
    }); }

    @Test void focusIsNotOk() throws Exception { run(f -> {
        f.name().setText("Draft");
        var v=f.name().getInputVerifier();
        if (v!=null) assertTrue(v.verify(f.name()));
        assertEquals("Before",f.task().getName());
        assertFalse(f.undo().canUndo());
    }); }
    @Test void cancelDoesNotSave() throws Exception { run(f -> {
        f.name().setText("Draft");
        var v=f.name().getInputVerifier(); if(v!=null) assertTrue(v.verify(f.name()));
        f.button("cancel").doClick(0);
        assertEquals("Before",f.task().getName());
        assertEquals("Before",f.name().getText());
        assertFalse(f.undo().canUndo());
    }); }
    @Test void nextDoesNotSave() throws Exception { run(f -> {
        f.name().setText("Draft"); f.button("next").doClick(0);
        assertEquals("Before",f.task().getName());
        assertEquals("Draft",f.name().getText());
        assertFalse(f.undo().canUndo());
    }); }
    @Test void invalidLaterFieldDoesNotWriteName() throws Exception { run(f -> {
        f.name().setText("Draft"); f.duration().setText("NOT_A_DURATION");
        f.button("ok").doClick(0);
        assertEquals("Before",f.task().getName()); assertFalse(f.undo().canUndo());
        assertEquals("Draft",f.name().getText());
    }); }
    @Test void okAndUndo() throws Exception { run(f -> {
        f.name().setText("Committed"); f.button("ok").doClick(0);
        assertEquals("Committed",f.task().getName()); assertTrue(f.undo().canUndo());
        f.undo().undo(); assertEquals("Before",f.task().getName()); assertFalse(f.undo().canUndo());
        f.undo().redo(); assertEquals("Committed",f.task().getName());
    }); }
    @Test void sameSelectionRefreshPreservesDraft() throws Exception { run(f -> {
        f.name().setText("Draft"); f.form().showSelection(f.row());
        assertEquals("Draft",f.name().getText()); assertEquals("Before",f.task().getName());
    }); }
    @Test void noopDoesNotStartAnEdit() throws Exception { run(f -> {
        f.name().setText("Draft"); f.name().setText("Before");
        assertFalse(f.button("ok").isEnabled()); assertFalse(f.undo().canUndo());
    }); }
    @Test void invalidDateDoesNotWriteNameOrRevision() throws Exception { run(f -> {
        long r = f.project().getMutationState().revision();
        f.name().setText("Draft");
        find(f.form(), JTextField.class, "Field.start").setText("INVALID DATE");
        f.button("ok").doClick(0);
        assertEquals("Before", f.task().getName());
        assertEquals(r, f.project().getMutationState().revision());
        assertFalse(f.undo().canUndo());
    }); }
    @Test void dateInAnotherLocalesOrderStaysTypedAndDoesNotChangeTheTask() throws Exception {
        java.util.Locale previousLocale = java.util.Locale.getDefault();
        var option = com.microproject.options.EditOption.getInstance();
        var previousFormat = option.getShortDateFormat();
        java.util.Locale.setDefault(java.util.Locale.JAPAN);
        com.microproject.i18n.Messages.reset();
        option.setShortDateFormat(com.microproject.util.DateTime.utcShortDateFormatInstance());
        try {
            run(f -> {
                long start = f.task().getStart(), revision = f.project().getMutationState().revision();
                JTextField date = find(f.form(), JTextField.class, "Field.start");
                date.setText("12/28/2026");
                f.button("ok").doClick(0);
                assertEquals("12/28/2026", date.getText());
                assertEquals(start, f.task().getStart());
                assertEquals(revision, f.project().getMutationState().revision());
                assertFalse(f.undo().canUndo());
            });
        } finally {
            option.setShortDateFormat(previousFormat);
            java.util.Locale.setDefault(previousLocale);
            com.microproject.i18n.Messages.reset();
        }
    }
    @Test void validDurationAndNameAreOneStep() throws Exception { run(f -> {
        long r = f.project().getMutationState().revision();
        long duration = f.task().getDuration();
        int unit = f.task().getDurationDisplayUnit();
        long start = f.task().getStart(), finish = f.task().getEnd();
        f.name().setText("After"); f.duration().setText("3d");
        f.button("ok").doClick(0);
        assertEquals("After", f.task().getName());
        long after = f.task().getDuration(), newEnd = f.task().getEnd();
        assertNotEquals(duration, after);
        assertEquals(r + 1, f.project().getMutationState().revision());
        f.undo().undo();
        assertEquals("Before", f.task().getName()); assertFalse(f.undo().canUndo());
        assertEquals(duration, f.task().getDuration());
        assertEquals(unit, f.task().getDurationDisplayUnit());
        assertEquals(start, f.task().getStart(),"undo start"); assertEquals(finish, f.task().getEnd(),"undo finish");
        f.undo().redo();
        assertEquals("After", f.task().getName()); assertEquals(after, f.task().getDuration());
        assertEquals(newEnd, f.task().getEnd(),"redo end");
    }); }
    @Test void staleNameDoesNotOverwriteExternalChange() throws Exception { run(f -> {
        f.name().setText("Draft"); f.task().setName("External");
        f.button("ok").doClick(0);
        assertEquals("External", f.task().getName()); assertFalse(f.undo().canUndo());
        assertEquals("Draft", f.name().getText());
        f.button("cancel").doClick(0);
        assertEquals("External", f.name().getText());
    }); }
    @Test void readOnlyAfterDraftDoesNotCommit() throws Exception { run(f -> {
        f.name().setText("Draft"); f.project().setReadOnly(true);
        f.button("ok").doClick(0);
        assertEquals("Before", f.task().getName()); assertFalse(f.undo().canUndo());
        assertEquals("Draft", f.name().getText());
    }); }
    @Test void cancelDoesNotEraseAnUnrelatedEdit() throws Exception { run(f -> {
        f.name().setText("Draft");
        try {
            f.project().getTaskModel().setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.name"),
                f.row(), this, "External", new com.microproject.field.FieldContext(), com.microproject.node.model.NodeModel.NORMAL);
        } catch (Exception e) { throw new AssertionError(e); }
        f.button("cancel").doClick(0);
        assertEquals("External", f.task().getName()); assertTrue(f.undo().canUndo());
        f.undo().undo(); assertEquals("Before", f.task().getName());
    }); }

    @Test void equivalentDurationDoesNotCreateHistory() throws Exception { run(f -> {
        f.duration().setText("3d");
        f.button("ok").doClick(0);
        f.undo().discardAllEdits();
        long revision = f.project().getMutationState().revision();
        f.duration().setText("3.0d");
        f.button("ok").doClick(0);
        assertEquals(revision, f.project().getMutationState().revision());
        assertFalse(f.undo().canUndo());
    }); }

    @Test void equivalentDateDoesNotCreateHistory() throws Exception { run(f -> {
        long revision = f.project().getMutationState().revision();
        long start = f.task().getStart(), finish = f.task().getEnd();
        for (String id : new String[] {"Field.start", "Field.finish"}) {
            JTextField date = find(f.form(), JTextField.class, id);
            date.setText(" " + date.getText() + " ");
        }
        f.button("ok").doClick(0);
        assertEquals(start, f.task().getStart());
        assertEquals(finish, f.task().getEnd());
        assertEquals(revision, f.project().getMutationState().revision());
        assertFalse(f.undo().canUndo());
        assertFalse(f.button("ok").isEnabled(), "no invalid draft left behind");
    }); }

    @Test void suspendedCalculationRefusesTheEntireDraft() throws Exception { run(f -> {
        long revision = f.project().getMutationState().revision();
        long finish = f.task().getEnd();
        f.name().setText("Draft");
        f.duration().setText("3d");
        int id = f.project().fireMultipleTransaction(0, true);
        try {
            f.button("ok").doClick(0);
            assertEquals(revision, f.project().getMutationState().revision());
        }
        finally { f.project().fireMultipleTransaction(id, false); }
        assertEquals("Before", f.task().getName());
        assertEquals(finish, f.task().getEnd());
        assertEquals("Draft", f.name().getText());
        assertFalse(f.undo().canUndo());
        f.button("ok").doClick(0);
        assertEquals("Draft", f.task().getName());
        assertTrue(f.undo().canUndo());
    }); }

    @Test void failedCalculationDoesNotPublishAnyOfTheEdit() throws Exception { run(f -> {
        var p = f.project();
        var second = p.createScriptedTask();
        second.setName("Successor");
        p.connectTask(second);
        p.getTaskOutlines().addToAll(second,null);
        try {
            com.microproject.model.dependency.DependencyService.getInstance().newDependency(
                f.task(), second, com.microproject.model.dependency.DependencyType.FS, 0L, this);
        } catch (Exception e) { throw new AssertionError(e); }
        p.recalculate();
        f.form().showSelection(f.row());
        f.undo().discardAllEdits();
        f.task().setDirty(false);
        p.setDirty(false);
        long revision = p.getMutationState().revision();
        long start = f.task().getStart(), finish = f.task().getEnd(), duration = f.task().getDuration();
        long nextStart = second.getStart(), nextFinish = second.getEnd();
        boolean effort = f.task().isEffortDriven();
        var scheduler = p.getSchedulingAlgorithm();
        var fired = new java.util.concurrent.atomic.AtomicBoolean();
        var notifications = new java.util.concurrent.atomic.AtomicInteger();
        p.addObjectListener(event -> notifications.incrementAndGet());
        p.addScheduleListener(event -> notifications.incrementAndGet());
        var type = com.microproject.schedule.criticalpath.SchedulingAlgorithm.class;
        p.setSchedulingAlgorithm(type.cast(java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(),
            new Class<?>[] {type}, (proxy, method, args) -> {
                if (method.getName().equals("equals")) return proxy == args[0];
                Object result = method.invoke(scheduler, args);
                if (method.getName().equals("calculate") && fired.compareAndSet(false,true))
                    throw new IllegalStateException("after real calculation");
                return result;
            })));
        try {
            f.name().setText("Draft");
            f.duration().setText("5h");
            f.button("ok").doClick(0);
        } finally { p.setSchedulingAlgorithm(scheduler); }
        assertTrue(fired.get());
        assertAll(
            () -> assertEquals("Before", f.task().getName()),
            () -> assertEquals("Draft", f.name().getText()),
            () -> assertEquals(effort, f.task().isEffortDriven()),
            () -> assertEquals(duration, f.task().getDuration(), "duration"),
            () -> assertEquals(start, f.task().getStart(), "start"),
            () -> assertEquals(finish, f.task().getEnd(), "finish"),
            () -> assertEquals(nextStart, second.getStart(), "successor start"),
            () -> assertEquals(nextFinish, second.getEnd(), "successor finish"),
            () -> assertFalse(f.undo().canUndo(), "undo"),
            () -> assertEquals(revision, p.getMutationState().revision(), "revision"),
            () -> assertEquals(0, notifications.get(), "notifications"),
            () -> assertFalse(f.task().isDirty(), "task dirty"),
            () -> assertFalse(p.isDirty(), "project dirty"));
    }); }
}
