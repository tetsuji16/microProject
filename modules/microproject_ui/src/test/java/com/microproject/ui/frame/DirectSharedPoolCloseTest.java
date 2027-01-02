/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import javax.swing.JPanel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceLevelingService;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.SharedResourcePoolService;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.session.SessionFactory;
import com.microproject.ui.frame.workspace.DefaultFrameManager;
import com.microproject.ui.menu.MenuActionConstants;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Environment;

@Isolated("headless document factory and process-wide Swing error capture")
class DirectSharedPoolCloseTest {
    private static final long DAY = 8L * 3_600_000;
    @TempDir Path folder;


    private enum CloseOrder {
        MASTER_FIRST, CHILD_FIRST, AS_BRANCH,
        DISTINCT_MASTER_FIRST, DISTINCT_CHILD_FIRST, DISTINCT_AS_BRANCH;

        boolean distinctPool() {
            return this == DISTINCT_MASTER_FIRST || this == DISTINCT_CHILD_FIRST || this == DISTINCT_AS_BRANCH;
        }

        boolean childFirst() { return this == CHILD_FIRST || this == DISTINCT_CHILD_FIRST; }
        boolean masterFirst() { return this == MASTER_FIRST || this == DISTINCT_MASTER_FIRST; }
        boolean asBranch() { return this == AS_BRANCH || this == DISTINCT_AS_BRANCH; }
    }

    private record ClosedBranch(List<java.lang.ref.WeakReference<?>> references, long childUid, long taskUid,
            long work, long revision, Object survivorUndoStep, byte[] childFile, byte[] masterFile) {}

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(CloseOrder.class)
    void closingAnInsertedSavedBookingKeepsCapacityButNotEitherDocument(CloseOrder order) throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            Path childPath = folder.resolve("inserted.mpo");
            ClosedBranch closed = insertSavedSharerAndClose(fixture, childPath, order);
            for (int i = 0; i < 40 && closed.references().stream().anyMatch(ref -> ref.get() != null); i++) {
                fixture.settle();
                System.gc();
                Thread.sleep(25L);
            }
            var booking = fixture.resource.getAssignments().stream().map(Assignment.class::cast)
                .filter(a -> a.getTask().getUniqueId() == closed.taskUid())
                .findFirst().orElseThrow();
            assertAll(() -> assertNull(closed.references().get(0).get(), "closed child"),
                () -> assertNull(closed.references().get(1).get(), "closed master"),
                () -> assertNull(closed.references().get(2).get(), "original child task"),
                () -> assertNotNull(booking.getRetainedPoolReservationIdentity()));
            var identity = booking.getRetainedPoolReservationIdentity();
            assertEquals(closed.childUid(), identity.projectUid());
            assertEquals(closed.taskUid(), identity.taskUid());
            assertEquals(fixture.resource.getUniqueId(), identity.resourceUid());
            assertEquals(com.microproject.util.FilePathUtils.canonicalPath(childPath.toString()), identity.canonicalFile());
            assertTrue(booking.isReadOnly());
            assertEquals(DAY, booking.getWork(null));
            assertEquals(closed.work(), fixture.resource.getWork(null));
            assertSame(fixture.second, fixture.secondAssignment.getOwningProject());
            assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertEquals(closed.revision(), fixture.second.getMutationState().revision());
            assertFalse(fixture.second.isGroupDirty());
            var history = fixture.second.getUndoController();
            assertSame(closed.survivorUndoStep(), history.nextEdit(true));
            HeadlessDocumentFixture.onEdt(history::undo);
            fixture.settle();
            assertFalse(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertTrue(fixture.resource.getAssignments().contains(booking));
            assertEquals(closed.work() - DAY, fixture.resource.getWork(null));
            HeadlessDocumentFixture.onEdt(history::redo);
            fixture.settle();
            assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertEquals(closed.work(), fixture.resource.getWork(null));
            assertEquals(identity, booking.getRetainedPoolReservationIdentity());
            var reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(
                fixture.save(fixture.second, fixture.secondFile)));
            try {
                assertNotNull(reopened.findByUniqueId(fixture.secondTask.getUniqueId()));
            } finally { reopened.dispose(); }
            assertArrayEquals(closed.childFile(), Files.readAllBytes(childPath));
            assertArrayEquals(closed.masterFile(), Files.readAllBytes(fixture.firstFile));
        }
    }

    private ClosedBranch insertSavedSharerAndClose(Fixture fixture, Path childPath, CloseOrder order) throws Exception {
        Project child, master;
        NormalTask childTask;
        Assignment childBooking;
        var policy = SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE;
        if (order.distinctPool()) {
            child = fixture.first;
            childTask = fixture.firstTask;
            childBooking = fixture.firstAssignment;
            var undo = new DataFactoryUndoController();
            var masterPool = ResourcePool.createRourcePool("Master-only", undo);
            master = Project.createProject(masterPool, undo);
            master.initialize(false, false);
            master.setLocal(true);
            master.setName("Separate-pool master");
            master.setFileName(fixture.firstFile.toString());
            SharedResourcePoolService.getInstance().share(child, fixture.second, policy);
            assertNotSame(master.getResourcePool(), child.getResourcePool());
        } else {
            child = fixture.project(new DataFactoryUndoController(), "Inserted owner");
            childTask = fixture.task(child, "Inserted booking", 500);
            childBooking = AssignmentService.getInstance().newAssignment(childTask, fixture.resource, 1D, 0L, this);
            child.recalculate();
            master = fixture.first;
            SharedResourcePoolService.getInstance().share(master, fixture.second, policy);
            SharedResourcePoolService.getInstance().share(child, fixture.second, policy);
        }
        child.setFileName(childPath.toString());
        byte[] savedChild = fixture.save(child, childPath);
        child.markSaved();
        child.setOpenedFileIdentity(com.microproject.util.OpenProjectFileIdentity.capture(childPath.toString()));
        HeadlessDocumentFixture.onEdt(() -> {
            master.setMaster(true);
            if (order.distinctPool())
                assertTrue(fixture.factory.addProject(master, false, false));
            else
                assertTrue(fixture.factory.addProject(child, false, false));
            var marker = new com.microproject.model.task.DefaultSubProj(master, child.getUniqueId());
            marker.setSubprojectFile(childPath.toString());
            var node = com.microproject.node.NodeFactory.getInstance().createNode(marker);
            master.connectTask(marker);
            master.addToDefaultOutline(null, node);
            assertSame(child, fixture.factory.openSubproject(master, node, true));
            assertSame(master, childTask.getProject());
            assertSame(child, childTask.getOwningProject());
            assertSame(child, childBooking.getOwningProject());
            assertTrue(child.isOpenedAsSubproject());
            if (order.asBranch())
                fixture.factory.getPortfolio().addSubproject(child, master, master);
        });
        fixture.settle();
        byte[] savedMaster = fixture.save(master, fixture.firstFile);
        master.markSaved();
        child.markSaved();
        fixture.second.markSaved();
        long work = fixture.resource.getWork(null);
        assertEquals((order.distinctPool() ? 2 : 3) * DAY, work);
        var step = fixture.second.getUndoController().nextEdit(true);
        assertNotNull(step);
        var result = new ClosedBranch(List.of(new java.lang.ref.WeakReference<>(child),
            new java.lang.ref.WeakReference<>(master), new java.lang.ref.WeakReference<>(childTask)),
            child.getUniqueId(), childTask.getUniqueId(), work, fixture.second.getMutationState().revision(),
            step, savedChild, savedMaster);
        if (order.childFirst()) {
            fixture.close(child);
            assertSame(master, fixture.factory.findFromId(master.getUniqueId()));
            assertSame(child, childBooking.getOwningProject(), "leave the live display's task alone");
            assertNull(childBooking.getRetainedPoolReservationIdentity());
            assertTrue(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertTrue(master.getTaskList().stream().anyMatch(task -> task == childTask),
                "the live display still holds the child's actual task");
        }
        fixture.close(master);
        if (order.masterFirst()) {
            assertSame(child, fixture.factory.findFromId(child.getUniqueId()));
            assertSame(child, childBooking.getOwningProject(), "leave the live child's own task alone");
            assertNull(childBooking.getRetainedPoolReservationIdentity());
            fixture.close(child);
        }
        assertNull(fixture.factory.findFromId(child.getUniqueId()));
        assertNull(fixture.factory.findFromId(master.getUniqueId()));
        assertEquals(List.of(fixture.second), fixture.pool.getProjects());
        fixture.first = null;
        fixture.firstTask = null;
        fixture.firstAssignment = null;
        return result;
    }

    @Test
    void persistedNonHistoryOwnerBookingCannotBeEditedInResourceUsage() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            SharedResourcePoolService.getInstance().share(fixture.second, fixture.first,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            fixture.save(fixture.second, fixture.secondFile);
            fixture.first.setGroupDirty(false); fixture.second.setGroupDirty(false);
            byte[] bytes = Files.readAllBytes(fixture.secondFile);
            fixture.close(fixture.second);
            assertTrue(fixture.second.getUndoController().isOwnerRetired());
            assertFalse(fixture.pool.getUndoController().isOwnerRetired());
            assertSame(fixture.first.getUndoController(), fixture.pool.getUndoController());
            long work = fixture.secondAssignment.getWork(null), start = fixture.secondAssignment.getStart(), end = fixture.secondAssignment.getEnd(),
                revision= fixture.second.getMutationState().revision();
            int undoBefore = fixture.first.getUndoController().getEditNames().size();
            HeadlessDocumentFixture.onEdt(() -> {
                var frame=fixture.manager.getFrameForProject(fixture.first);
                fixture.manager.setCurrentFrame(frame);
                assertTrue(frame.activateView(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL));
            });
            fixture.settle();
            HeadlessDocumentFixture.onEdt(() -> {
                var sheet=fixture.manager.getFrameForProject(fixture.first).getActiveSpreadSheet();
                sheet.expandAllOutlineLevels();
                int row=-1, col=-1;
                var model=(com.microproject.ui.view.spreadsheet.SpreadSheetModel)sheet.getModel();
                for(int r=0;r<sheet.getRowCount();r++) {var n=sheet.getNodeAtViewRow(r);if(n!=null&&n.getImpl()==fixture.secondAssignment) row=r;}
                for(int c=0;c<sheet.getColumnCount();c++){var f=model.getFieldInColumn(sheet.convertColumnIndexToModel(c));if(f!=null&&"Field.work".equals(f.getId())) col=c;}
                assertTrue(row>=0,"Closed persisted booking must remain visible");
                assertTrue(col>=0,"Resource Usage work column required");
                boolean editable = sheet.isCellEditable(row,col);
                if (sheet.editCellAt(row,col)) {
                    var editor = assertInstanceOf(javax.swing.text.JTextComponent.class, sheet.getEditorComponent());
                    editor.setText("4h");
                    sheet.getCellEditor().stopCellEditing();
                }
                assertEquals(work,fixture.secondAssignment.getWork(null),"actual user editor changed a closed booking");
                assertFalse(editable,"Closed booking must not be editable");
                assertTrue(fixture.secondAssignment.isReadOnly());
            });
            fixture.settle();
            assertEquals(work,fixture.secondAssignment.getWork(null));assertEquals(start,fixture.secondAssignment.getStart());assertEquals(end,fixture.secondAssignment.getEnd());assertEquals(revision,fixture.second.getMutationState().revision());
            assertEquals(undoBefore, fixture.first.getUndoController().getEditNames().size());
            assertFalse(fixture.second.isGroupDirty()); assertArrayEquals(bytes,Files.readAllBytes(fixture.secondFile));
        }
    }

    @Test
    void persistedNonHistoryOwnerDirectWorkWriteMustBeRejected() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            SharedResourcePoolService.getInstance().share(fixture.second, fixture.first, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            fixture.save(fixture.second, fixture.secondFile);
            fixture.first.setGroupDirty(false); fixture.second.setGroupDirty(false);
            byte[] bytes=Files.readAllBytes(fixture.secondFile);
            fixture.close(fixture.second);
            assertTrue(fixture.second.getUndoController().isOwnerRetired()); assertFalse(fixture.pool.getUndoController().isOwnerRetired());
            HeadlessDocumentFixture.onEdt(() -> {
                var assignment=fixture.secondAssignment;var m=fixture.first.getResourceModel();var row=m.search(assignment);assertNotNull(row);
                var workField=com.microproject.configuration.Configuration.getFieldFromId("Field.work");
                var remainingField=com.microproject.configuration.Configuration.getFieldFromId("Field.remainingWork");
                var ctx=new com.microproject.field.FieldContext();
                var period=ctx.copy();
                period.setInterval(new com.microproject.model.time.ImmutableInterval(assignment.getStart(),assignment.getEnd()));
                long work=assignment.getWork(null),rev=fixture.second.getMutationState().revision();int undo=fixture.first.getUndoController().getEditNames().size();
                assertThrows(com.microproject.field.FieldParseException.class, () -> m.setFieldValue(workField,row,this,"4h",ctx,com.microproject.node.model.NodeModel.NORMAL));
                assertThrows(com.microproject.field.FieldParseException.class, () -> m.setFieldValue(remainingField,row,this,"2h",period,com.microproject.node.model.NodeModel.NORMAL));
                assertThrows(com.microproject.application.AssignmentInformationEditService.AssignmentReadOnlyException.class,
                    () -> com.microproject.application.AssignmentInformationEditService.apply(assignment,.5,
                     assignment.getWorkContourTypeKind(),"closed booking note",this));
                assertEquals(work,assignment.getWork(null),"closed booking changed");
                assertEquals(rev,fixture.second.getMutationState().revision());assertEquals(undo,fixture.first.getUndoController().getEditNames().size());assertFalse(fixture.second.isGroupDirty());
            });
            assertArrayEquals(bytes,Files.readAllBytes(fixture.secondFile));
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void retiredNonHistoryOwnerRejectsPreviouslyRecordedScalarReplay(boolean redo) throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            SharedResourcePoolService.getInstance().share(fixture.second, fixture.first, SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            var owner=fixture.first.getUndoController();
            owner.clear();
            long original=fixture.secondAssignment.getWork(null);
            HeadlessDocumentFixture.onEdt(() -> {
                var m=fixture.first.getResourceModel();var row=m.search(fixture.secondAssignment);assertNotNull(row);
                var field=com.microproject.configuration.Configuration.getFieldFromId("Field.work");
                try{m.setFieldValue(field,row,this,"4h",new com.microproject.field.FieldContext(),com.microproject.node.model.NodeModel.NORMAL);}
                catch(com.microproject.field.FieldParseException unexpected){throw new AssertionError(unexpected);}
                assertEquals(4*3_600_000L,fixture.secondAssignment.getWork(null));
                assertTrue(owner.canUndo());
                if(redo) {owner.undo(); assertEquals(original,fixture.secondAssignment.getWork(null));assertTrue(owner.canRedo());}
            });
            fixture.save(fixture.second,fixture.secondFile); fixture.first.setGroupDirty(false); fixture.second.setGroupDirty(false);
            fixture.close(fixture.second);
            assertTrue(fixture.second.getUndoController().isOwnerRetired()); assertFalse(owner.isOwnerRetired());
            long expected=fixture.secondAssignment.getWork(null),rev=fixture.second.getMutationState().revision();
            byte[] bytes=Files.readAllBytes(fixture.secondFile);var step=owner.nextEdit(!redo);assertNotNull(step);
            HeadlessDocumentFixture.onEdt(() -> {
                if(redo)owner.redo();else owner.undo();
                assertEquals(expected,fixture.secondAssignment.getWork(null));
                assertSame(step,owner.nextEdit(!redo));
                assertEquals(rev,fixture.second.getMutationState().revision());
                assertFalse(fixture.second.isGroupDirty());
                // Live owner's own row continues to be editable with one exact history step.
                var live=fixture.firstAssignment;var m=fixture.first.getResourceModel();var row=m.search(live);assertNotNull(row);
                long before=live.getWork(null);
                var field=com.microproject.configuration.Configuration.getFieldFromId("Field.work");
                try{m.setFieldValue(field,row,this,"6h",new com.microproject.field.FieldContext(),com.microproject.node.model.NodeModel.NORMAL);}
                catch(com.microproject.field.FieldParseException unexpected){throw new AssertionError(unexpected);}
                assertEquals(6*3_600_000L,live.getWork(null));owner.undo();assertEquals(before,live.getWork(null));owner.redo();
                assertEquals(6*3_600_000L,live.getWork(null));assertEquals(expected,fixture.secondAssignment.getWork(null));assertEquals(rev,fixture.second.getMutationState().revision());
            });
            assertArrayEquals(bytes,Files.readAllBytes(fixture.secondFile));
        }
    }


    @Test
    void mixedScalarHistoryForLiveAndClosedOwnersRefusesAsOneStep() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            SharedResourcePoolService.getInstance().share(fixture.second,fixture.first,SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            var owner=fixture.first.getUndoController();owner.clear();
            HeadlessDocumentFixture.onEdt(() -> {
                var m=fixture.first.getResourceModel();
                var field=com.microproject.configuration.Configuration.getFieldFromId("Field.work");
                var c=new com.microproject.field.FieldContext();
                owner.getEditSupport().beginUpdate();
                try {
                    m.setFieldValue(field,m.search(fixture.secondAssignment),this,"4h",c,com.microproject.node.model.NodeModel.NORMAL);
                    m.setFieldValue(field,m.search(fixture.firstAssignment),this,"6h",c,com.microproject.node.model.NodeModel.NORMAL);
                } catch(com.microproject.field.FieldParseException unexpected){throw new AssertionError(unexpected);}
                finally {owner.getEditSupport().endUpdate();}
            });
            assertEquals(4*3_600_000L,fixture.secondAssignment.getWork(null));
            assertEquals(6*3_600_000L,fixture.firstAssignment.getWork(null));
            assertEquals(1,owner.getEditNames().size());
            fixture.save(fixture.second,fixture.secondFile);fixture.first.setGroupDirty(false);fixture.second.setGroupDirty(false);
            fixture.close(fixture.second);var step=owner.nextEdit(true);long rev=fixture.second.getMutationState().revision(),liveRev=fixture.first.getMutationState().revision();
            HeadlessDocumentFixture.onEdt(owner::undo);
            assertSame(step,owner.nextEdit(true));assertEquals(4*3_600_000L,fixture.secondAssignment.getWork(null));assertEquals(6*3_600_000L,fixture.firstAssignment.getWork(null));
            assertEquals(rev,fixture.second.getMutationState().revision());assertEquals(liveRev,fixture.first.getMutationState().revision());
            assertFalse(fixture.second.isGroupDirty());assertFalse(fixture.first.isGroupDirty());
        }
    }

    @Test
    void acceptedDirectCloseRetiresVisibleLoadWithoutDeletingSavedTaskOrLiveHistory() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            assertEquals(2 * DAY, fixture.resource.getWork(null));
            assertEquals(2, fixture.rows().size());
            assertTrue(fixture.rows().stream().anyMatch(row -> row == fixture.firstAssignment));
            assertTrue(fixture.rows().stream().anyMatch(row -> row == fixture.secondAssignment));
            assertTrue(fixture.plan().affectedTasks().stream().anyMatch(task -> task == fixture.firstTask),
                "higher-priority live task makes the overlapping first booking the leveling candidate");
            byte[] saved = Files.readAllBytes(fixture.firstFile);
            boolean dirty = fixture.second.isGroupDirty();
            long revision = fixture.second.getMutationState().revision();
            var undo = fixture.second.getUndoController();
            assertTrue(undo.canUndo());
            long liveStart = fixture.secondTask.getStart(), liveEnd = fixture.secondTask.getEnd();

            fixture.close(fixture.first);
            assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
            assertTrue(fixture.firstTask.getAssignments().contains(fixture.firstAssignment),
                "retiring the live pool projection must not delete the closed document's task");
            assertEquals(dirty, fixture.second.isGroupDirty());
            assertEquals(revision, fixture.second.getMutationState().revision());
            assertTrue(undo.canUndo());
            assertEquals(liveStart, fixture.secondTask.getStart());
            assertEquals(liveEnd, fixture.secondTask.getEnd());
            assertFalse(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertEquals(List.of(fixture.secondAssignment), fixture.rows());
            assertEquals(DAY, fixture.resource.getWork(null));

            HeadlessDocumentFixture.onEdt(undo::undo);
            fixture.settle();
            assertFalse(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertFalse(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertTrue(undo.canRedo());
            HeadlessDocumentFixture.onEdt(undo::redo);
            fixture.settle();
            assertFalse(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
            assertEquals(List.of(fixture.secondAssignment), fixture.rows());
            assertEquals(DAY, fixture.resource.getWork(null));

            var plan = fixture.plan();
            assertTrue(plan.affectedTasks().isEmpty());
            assertTrue(plan.isComplete());
            assertDoesNotThrow(() -> { plan.apply(); });
            byte[] bytes = fixture.save(fixture.second, fixture.secondFile);
            Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes));
            try {
                var reloaded = ResourcePool.findResourceByName("Shared Engineer", reopened.getResourcePool());
                assertNotNull(reloaded);
                assertEquals(DAY, reloaded.getWork(null));
                assertEquals(List.of("Live booking"), reloaded.getAssignments().stream()
                    .map(Assignment.class::cast).map(value -> value.getTask().getName()).toList());
                assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
            } finally { reopened.dispose(); }
        }
    }

    @Test
    void explicitlySavedPoolSharingRemainsOutsideDirectProjectionRetirement() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            var third = fixture.project(new DataFactoryUndoController(), "Third persisted sharer");
            try {
                third.setFileName(folder.resolve("third-persisted.mpo").toString());
                var thirdTask = fixture.task(third, "Third live booking", 500);
                var thirdAssignment = AssignmentService.getInstance().newAssignment(thirdTask, fixture.resource, 1D, 0L, this);
                third.recalculate();
                fixture.save(third, folder.resolve("third-persisted.mpo"));
                third.setGroupDirty(false);
                HeadlessDocumentFixture.onEdt(() -> assertTrue(fixture.factory.addProject(third, false, false)));
                fixture.settle();
                var secondHistory = fixture.second.getUndoController();
                var thirdHistory = third.getUndoController();
                var secondStep = secondHistory.nextEdit(true);
                var thirdStep = thirdHistory.nextEdit(true);
                assertNotNull(secondStep);
                assertNotNull(thirdStep);
                // Use the actual Share Resources service and save the sharer metadata.
                SharedResourcePoolService.getInstance().share(fixture.first, fixture.second,
                    SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
                fixture.save(fixture.first, fixture.firstFile);
                fixture.first.setGroupDirty(false);
                fixture.second.setGroupDirty(false);
                assertNotNull(fixture.first.getSharedResourcePoolFile());
                fixture.close(fixture.first);
                fixture.settle();
                // This is a scope guard, not an assertion that every existing persisted-pool behavior is correct.
                assertSame(fixture.second, fixture.factory.findFromId(fixture.second.getUniqueId()));
                assertSame(third, fixture.factory.findFromId(third.getUniqueId()));
                HeadlessDocumentFixture.onEdt(() -> {
                    assertSame(secondHistory, fixture.manager.getFrameForProject(fixture.second).getUndoController());
                    assertSame(thirdHistory, fixture.manager.getFrameForProject(third).getUndoController());
                });
                assertSame(secondStep, secondHistory.nextEdit(true));
                assertSame(thirdStep, thirdHistory.nextEdit(true));
                HeadlessDocumentFixture.onEdt(thirdHistory::undo);
                fixture.settle();
                assertFalse(fixture.resource.getAssignments().contains(thirdAssignment));
                assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
                assertTrue(fixture.resource.getAssignments().contains(fixture.firstAssignment));
                HeadlessDocumentFixture.onEdt(thirdHistory::redo);
                fixture.settle();
                assertTrue(fixture.resource.getAssignments().contains(thirdAssignment));
                assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
                assertTrue(fixture.resource.getAssignments().contains(fixture.firstAssignment));
                var boundary = fixture.pool.getUndoController();
                assertTrue(boundary.isRetiredPoolBoundary());
                assertFalse(boundary.hasRetiredDirectShareOwner(), "closed persisted sharer remains non-direct");
                assertNull(boundary.getDataFactory());
                assertTrue(boundary.getEditNames().isEmpty());
                assertTrue(fixture.resource.getAssignments().contains(fixture.firstAssignment));
                assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
                assertTrue(fixture.resource.getAssignments().contains(thirdAssignment));
                assertEquals(3 * DAY, fixture.resource.getWork(null));
                int retiredCount = fixture.first.getUndoController().getEditNames().size();
                int liveCount = fixture.second.getUndoController().getEditNames().size();
                String before = fixture.resource.getName();
                String beforeInitials = fixture.resource.getInitials();
                var refused = editResourceIdentityInSheet(fixture, fixture.second, "Field.name", "Unsupported persisted rename");
                assertNotNull(refused);
                assertEquals(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"), refused.getMessage());
                assertEquals(before, fixture.resource.getName());
                var refusedInitials = editResourceIdentityInSheet(fixture, fixture.second, "Field.initials", "XX");
                assertNotNull(refusedInitials);
                assertEquals(refused.getMessage(), refusedInitials.getMessage());
                assertEquals(beforeInitials, fixture.resource.getInitials());
                assertFalse(fixture.first.isGroupDirty());
                assertFalse(fixture.second.isGroupDirty());
                assertEquals(retiredCount, fixture.first.getUndoController().getEditNames().size());
                assertEquals(liveCount, fixture.second.getUndoController().getEditNames().size());
                // The actual sheet reports the requested refusal through Alert.error; no other severe log is allowed.
                assertEquals(List.of("error message {0}", "error message {0}"), fixture.severe);
                fixture.severe.clear();
            } finally {
                third.setGroupDirty(false);
                fixture.close(third);
            }
        }
    }

    @Test
    void resourceUsageReplacesTheClosedBookingWhenItsMpoIsReopened() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            SharedResourcePoolService.getInstance().share(fixture.first, fixture.second,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            byte[] saved = fixture.save(fixture.first, fixture.firstFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);
            fixture.close(fixture.first);
            assertEquals(2, fixture.rows().size());
            assertTrue(fixture.rows().contains(fixture.firstAssignment));
            var reader = new MpoFileImporter();
            reader.setProjectFactory(fixture.factory);
            reader.setFileName(fixture.firstFile.toString());
            Project reopened = reader.loadProject(new ByteArrayInputStream(saved));
            reopened.setFileName(fixture.firstFile.toString());
            try {
                HeadlessDocumentFixture.onEdt(() -> assertTrue(fixture.factory.addProject(reopened, false, false)));
                fixture.settle();
                var rows = fixture.rows();
                assertEquals(2, rows.size(), () -> "model count " + fixture.resource.getAssignments().size()
                    + " retired=" + fixture.firstAssignment.getRetainedPoolReservationIdentity()
                    + " reopened=" + reopened.getUniqueId() + " " + reopened.getFileName()
                    + " rows=" + rows.stream().map(row -> row.getTask().getUniqueId() + "/" + row.getResource().getUniqueId()
                        + "/" + row.getOwningProject().getUniqueId()).toList());
                assertTrue(rows.stream().anyMatch(row -> row == fixture.secondAssignment));
                assertTrue(rows.stream().noneMatch(row -> row == fixture.firstAssignment));
                assertEquals(1, rows.stream().filter(row -> row.getOwningProject() == reopened).count());
                assertEquals(2 * DAY, fixture.resource.getWork(null));
                assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
            } finally {
                reopened.setGroupDirty(false);
                fixture.close(reopened);
            }
        }
    }

    @Test
    void persistedReservationDoesNotRetainClosedProjectBody() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            SharedResourcePoolService.getInstance().share(fixture.first, fixture.second,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            var extraResource = (ResourceImpl) fixture.pool.createScriptedResource();
            extraResource.setName("Second closed booking resource");
            AssignmentService.getInstance().newAssignment(fixture.firstTask, extraResource, 1D, 0L, this);
            fixture.first.recalculate();
            var units = new com.microproject.datatype.DurationDefaults(360D, 1800D, 18D);
            fixture.first.restoreImportedDurationDefaults(units);
            fixture.save(fixture.first, fixture.firstFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);
            long projectUid = fixture.first.getUniqueId();
            long taskUid = fixture.firstTask.getUniqueId();
            long resourceUid = fixture.resource.getUniqueId();
            long extraResourceUid = extraResource.getUniqueId();
            long originalResourceWork = fixture.resource.getWork(null);
            long originalExtraResourceWork = extraResource.getWork(null);
            String canonicalFile = com.microproject.util.FilePathUtils.canonicalPath(fixture.firstFile.toString());
            byte[] savedOwner = Files.readAllBytes(fixture.firstFile);
            var closed = closeAndReleaseOriginal(fixture);
            for (int i = 0; i < 40 && closed.stream().anyMatch(reference -> reference.get() != null); i++) {
                fixture.settle();
                System.gc();
                Thread.sleep(25L);
            }
            assertNull(closed.get(0).get(), "persisted reservation must not own the closed project");
            assertNull(closed.get(1).get(), "persisted reservation must not own the closed history controller");
            assertNull(closed.get(2).get(), "persisted reservation must not own the closed frame");
            assertNull(closed.get(3).get(), "persisted reservation must not own the closed task");
            assertEquals(List.of(fixture.second), fixture.pool.getProjects());
            assertArrayEquals(savedOwner, Files.readAllBytes(fixture.firstFile));
            var reservation = fixture.resource.getAssignments().stream().filter(Assignment.class::isInstance)
                .map(Assignment.class::cast).filter(assignment -> assignment.getTask().getUniqueId() == taskUid)
                .findFirst().orElseThrow();
            var identity = reservation.getRetainedPoolReservationIdentity();
            assertNotNull(identity);
            assertEquals(canonicalFile, identity.canonicalFile());
            assertEquals(projectUid, identity.projectUid());
            assertEquals(taskUid, identity.taskUid());
            assertEquals(resourceUid, identity.resourceUid());
            var secondReservation = extraResource.getAssignments().stream().filter(Assignment.class::isInstance)
                .map(Assignment.class::cast).filter(assignment -> assignment.getTask().getUniqueId() == taskUid)
                .findFirst().orElseThrow();
            var secondIdentity = secondReservation.getRetainedPoolReservationIdentity();
            assertNotNull(secondIdentity);
            assertEquals(canonicalFile, secondIdentity.canonicalFile());
            assertEquals(projectUid, secondIdentity.projectUid());
            assertEquals(taskUid, secondIdentity.taskUid());
            assertEquals(extraResourceUid, secondIdentity.resourceUid());
            assertTrue(reservation.isReadOnly());
            assertEquals(originalResourceWork, fixture.resource.getWork(null));
            assertEquals(originalExtraResourceWork, extraResource.getWork(null));
            assertEquals(projectUid, reservation.getProject().getUniqueId());
            assertTrue(reservation.getProject().isReadOnly());
            assertNull(reservation.getProject().getSchedulingAlgorithm());
            assertEquals(units.minutesPerDay(), reservation.getProject().getDurationDefaults().minutesPerDay());
            assertEquals(units.minutesPerWeek(), reservation.getProject().getDurationDefaults().minutesPerWeek());
            assertEquals(units.daysPerMonth(), reservation.getProject().getDurationDefaults().daysPerMonth());
            assertEquals(6D, reservation.getProject().getCalendarOption().getHoursPerDay());
        }
    }

    @Test
    void sharingAnotherProjectDoesNotExpandResourceUsageSelectionAcrossRetiredAssignments() throws Exception {
        try (var fixture = new Fixture(folder)) {
            var selectionSheet = new java.util.concurrent.atomic.AtomicReference<com.microproject.ui.view.spreadsheet.SpreadSheet>();
            var monitorSelectionEvents = new java.util.concurrent.atomic.AtomicBoolean();
            var invalidSelectedRows = new java.util.concurrent.atomic.AtomicBoolean();
            var staleCurrentRowFailure = new java.util.concurrent.atomic.AtomicReference<RuntimeException>();
            var notifiedSelectionNodes = new CopyOnWriteArrayList<List<Object>>();
            fixture.open();
            fixture.pool.setResourceUniqueId(fixture.resource, 901L);
            fixture.save(fixture.first, fixture.firstFile);
            fixture.save(fixture.second, fixture.secondFile);
            SharedResourcePoolService.getInstance().share(fixture.first, fixture.second,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            fixture.save(fixture.first, fixture.firstFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);
            fixture.close(fixture.first);

            HeadlessDocumentFixture.onEdt(() -> {
                var frame = fixture.manager.getFrameForProject(fixture.second);
                fixture.manager.setCurrentFrame(frame);
                assertTrue(frame.activateView(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL));
                var sheet = frame.getActiveSpreadSheet();
                selectionSheet.set(sheet);
                sheet.addSelectionNodeListener(event -> {
                    if (!monitorSelectionEvents.get()) return;
                    int rowCount = sheet.getRowCount();
                    if (java.util.Arrays.stream(sheet.getSelectedRows())
                            .anyMatch(row -> row < 0 || row >= rowCount)) invalidSelectedRows.set(true);
                    try {
                        sheet.getCurrentRowImpl();
                    } catch (RuntimeException failure) {
                        staleCurrentRowFailure.compareAndSet(null, failure);
                    }
                    notifiedSelectionNodes.add(event.getNodes().stream().map(node -> node.getImpl()).toList());
                });
                sheet.expandAllOutlineLevels();
                var viewCache = (com.microproject.ui.view.model.cache.ViewNodeModelCache) sheet.getCache();
                viewCache.getViewTransformer().setUserFilterId("Filter.ResourcesWork");
                viewCache.getViewTransformer().setUserSorter("Sorter.AssignmentProjectName", false);
                viewCache.update();
                sheet.expandAllOutlineLevels();
                int liveRow = assignmentRow(sheet, fixture.secondAssignment);
                assertTrue(liveRow >= 0, "the live assignment must remain visible under Work Resources");
                int retiredRow = assignmentRow(sheet, fixture.firstAssignment);
                assertTrue(retiredRow >= 0,
                    "the retired booking must remain visible as a reservation");
                assertEquals("Sorter.AssignmentProjectName", viewCache.getViewTransformer().getUserSorterId());
                assertFalse(viewCache.getViewTransformer().isUserSorterAscending());
                sheet.setRowSelectionInterval(liveRow, liveRow);
                assertEquals(1, sheet.getSelectedRowCount());
            });

            var thirdUndo = new DataFactoryUndoController();
            var thirdPool = ResourcePool.createRourcePool("Independent pool", thirdUndo);
            var third = Project.createProject(thirdPool, thirdUndo);
            third.initialize(false, false);
            third.setLocal(true);
            third.setName("Zulu project");
            var thirdResource = thirdPool.createScriptedResource();
            thirdResource.setName("Independent engineer");
            thirdPool.setResourceUniqueId(thirdResource, 901L);
            var thirdTask = third.createScriptedTask();
            thirdTask.setName("Zulu booking");
            thirdTask.setDuration(DAY);
            var thirdAssignment = AssignmentService.getInstance().newAssignment(thirdTask, thirdResource, 1D, 0L, this);
            third.recalculate();
            var thirdFile = folder.resolve("independent.mpo");
            third.setFileName(thirdFile.toString());
            fixture.save(third, thirdFile);
            third.setGroupDirty(false);
            HeadlessDocumentFixture.onEdt(() -> assertTrue(fixture.factory.addProject(third, false, false)));
            fixture.settle();
            var ownerEditCountAfterShare = new java.util.concurrent.atomic.AtomicInteger();
            var ownerDirtyAfterShare = new java.util.concurrent.atomic.AtomicBoolean();
            var expectedResourceWork = new java.util.concurrent.atomic.AtomicLong();
            try {
                HeadlessDocumentFixture.onEdt(() -> {
                    var frame = fixture.manager.getFrameForProject(fixture.second);
                    fixture.manager.setCurrentFrame(frame);
                    expectedResourceWork.set(fixture.resource.getWork(null) + DAY);
                    monitorSelectionEvents.set(true);
                    SharedResourcePoolService.getInstance().share(third, fixture.second,
                        SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
                    assertSame(fixture.resource, thirdAssignment.getResource(),
                        "the incoming UID must resolve under the already displayed resource row");
                    ownerEditCountAfterShare.set(fixture.second.getUndoController().getEditNames().size());
                    ownerDirtyAfterShare.set(fixture.second.isGroupDirty());
                });
                fixture.settle();
                HeadlessDocumentFixture.onEdt(() -> {
                    monitorSelectionEvents.set(false);
                    var frame = fixture.manager.getFrameForProject(fixture.second);
                    var sheet = frame.getActiveSpreadSheet();
                    assertFalse(invalidSelectedRows.get(), "selection listeners must not observe an out-of-range selected view row");
                    assertNull(staleCurrentRowFailure.get(), "current-row synchronization must not fail during the projection update");
                    assertTrue(notifiedSelectionNodes.stream().flatMap(List::stream)
                            .allMatch(node -> node == fixture.secondAssignment),
                        "selection listeners must not receive a different assignment from the stale row position");
                    assertTrue(notifiedSelectionNodes.stream().anyMatch(nodes -> nodes.size() == 1
                            && nodes.get(0) == fixture.secondAssignment),
                        "selection listeners must receive the repaired live assignment after the projection settles");
                    assertSame(selectionSheet.get(), sheet, "the displayed Resource Usage sheet must remain the same projection owner");
                    assertEquals(1, sheet.getSelectedRowCount(),
                        "sharing a third project must keep exactly the selected live assignment row");
                    assertSame(fixture.secondAssignment, sheet.getNodeAtViewRow(sheet.getSelectedRow()).getImpl(),
                        "the row must still identify the live booking after the assignment projection changes");
                    assertTrue(assignmentRow(sheet, fixture.firstAssignment) >= 0,
                        "the retired reservation must remain present without entering the selection");
                    assertTrue(assignmentRow(sheet, thirdAssignment) >= 0,
                        "the incoming live assignment must be present after sharing");
                    assertEquals(expectedResourceWork.get(), fixture.resource.getWork(null),
                        "shared assignments and the retired reservation must each contribute work once");
                    assertEquals(ownerEditCountAfterShare.get(), fixture.second.getUndoController().getEditNames().size(),
                        "selection restoration must not add owner history");
                    assertEquals(ownerDirtyAfterShare.get(), fixture.second.isGroupDirty(),
                        "selection restoration must not change the owner's dirty state");
                });
            } finally {
                third.setGroupDirty(false);
                fixture.close(third);
            }
        }
    }

    private static int assignmentRow(com.microproject.ui.view.spreadsheet.SpreadSheet sheet, Assignment assignment) {
        for (int row = 0; row < sheet.getRowCount(); row++) {
            var node = sheet.getNodeAtViewRow(row);
            if (node != null && node.getImpl() == assignment) return row;
        }
        return -1;
    }

    @Test
    void closedPoolOriginCannotReplayHistoryFromSurvivingResourceView() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            var retiredUndo = fixture.first.getUndoController();
            var liveUndo = fixture.second.getUndoController();
            var stalePopup = new java.util.concurrent.atomic.AtomicReference<com.microproject.ui.ribbon.RibbonDropDownSource.PopupSnapshot>();
            HeadlessDocumentFixture.onEdt(() -> {
                assertSame(retiredUndo, fixture.manager.getCurrentFrame().getUndoController());
                stalePopup.set(new RibbonDropDownLists(fixture.manager).popupSnapshot("RibbonTopBarUndo"));
                assertFalse(stalePopup.get().labels().isEmpty());
                assertTrue(retiredUndo.canUndo());
                assertTrue(liveUndo.canUndo());
            });
            // The save prompt is a refusal path: history remains attached until accepted close.
            var presenterField = com.microproject.util.Alert.class.getDeclaredField("presenter");
            presenterField.setAccessible(true);
            var previous = (com.microproject.util.AlertPresenter) presenterField.get(null);
            var answered = new java.util.concurrent.CountDownLatch(1);
            boolean previousBatch = Environment.isBatchMode();
            try {
                Environment.setBatchMode(false);
                fixture.first.setGroupDirty(true);
                com.microproject.util.Alert.setPresenter(new com.microproject.util.AlertPresenter() {
                    @Override public void warn(Object m, Object p) { }
                    @Override public void error(Object m, Object p) { }
                    @Override public int confirmYesNo(Object m) { return confirm(m); }
                    @Override public int confirm(Object m) {
                        answered.countDown(); return com.microproject.util.Alert.CANCEL_OPTION;
                    }
                    @Override public boolean okCancel(Object m) { return false; }
                    @Override public void warnWithOnceOption(Object m, String p, Object a) { }
                });
                HeadlessDocumentFixture.onEdt(() -> fixture.manager.closeProject(fixture.first));
                assertTrue(answered.await(30, java.util.concurrent.TimeUnit.SECONDS));
                long deadline = System.nanoTime() + 30_000_000_000L;
                while (fixture.factory.hasPendingClose(fixture.first) && System.nanoTime() < deadline) {
                    fixture.settle(); Thread.sleep(10);
                }
                assertFalse(fixture.factory.hasPendingClose(fixture.first));
                fixture.settle();
                assertSame(fixture.first, fixture.factory.findFromId(fixture.first.getUniqueId()));
                assertTrue(retiredUndo.canUndo());
                HeadlessDocumentFixture.onEdt(() -> assertSame(retiredUndo,fixture.manager.getCurrentFrame().getUndoController()));
            } finally {
                com.microproject.util.Alert.setPresenter(previous);
                Environment.setBatchMode(previousBatch);
            }
            fixture.first.setGroupDirty(false);
            var oldNames = retiredUndo.getEditNames();
            var oldStep = retiredUndo.nextEdit(true);
            fixture.close(fixture.first);
            boolean closedDirty = fixture.first.isGroupDirty();
            boolean liveDirty = fixture.second.isGroupDirty();
            long closedRevision = fixture.first.getMutationState().revision();
            long liveRevision = fixture.second.getMutationState().revision();
            HeadlessDocumentFixture.onEdt(() -> {
                DocumentFrame active = fixture.manager.getCurrentFrame();
                assertSame(fixture.second, active.getProject());
                assertEquals(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, active.getTopViewId());
                assertSame(liveUndo, active.getUndoController(), "same resource view follows the live document's history");
                var boundary = fixture.pool.getUndoController();
                assertNotSame(retiredUndo, boundary, "the surviving pool releases the retired model history");
                assertTrue(boundary.isRetiredPoolBoundary());
                assertTrue(boundary.hasRetiredDirectShareOwner());
                assertNull(boundary.getDataFactory());
                assertTrue(boundary.getEditNames().isEmpty());
                assertSame(boundary, fixture.pool.getResourceOutline().getUndoController());
                assertSame(retiredUndo, fixture.first.getUndoController(), "closed controller is not rebound");
                assertSame(fixture.first, retiredUndo.getDataFactory());
                assertEquals(oldNames, retiredUndo.getEditNames(), "closed document retains its concrete history");
                assertSame(oldStep, retiredUndo.nextEdit(true));
                assertFalse(retiredUndo.canUndo());
                assertFalse(retiredUndo.canRedo());
                var undo = fixture.manager.getAction(MenuActionConstants.ACTION_UNDO);
                var redo = fixture.manager.getAction(MenuActionConstants.ACTION_REDO);
                assertTrue(undo.isEnabled());
                assertFalse(redo.isEnabled());
                var dropDown = new RibbonDropDownLists(fixture.manager);
                assertFalse(dropDown.popupSnapshot("RibbonTopBarUndo").labels().isEmpty());
                assertTrue(dropDown.popupSnapshot("RibbonTopBarRedo").labels().isEmpty());
                var next = liveUndo.nextEdit(true);
                stalePopup.get().choose().accept(0); // captured with the old pool controller before accepted close
                retiredUndo.undo(); retiredUndo.redo();
                assertSame(next, liveUndo.nextEdit(true));
                assertEquals(liveDirty, fixture.second.isGroupDirty());
                assertEquals(liveRevision, fixture.second.getMutationState().revision());
                assertNotEquals(com.microproject.i18n.Messages.getString("Message.sharedHistoryOwnerClosed"),
                    active.statusBar.historyFeedbackLabel().getText());
                undo.actionPerformed(new java.awt.event.ActionEvent(active, 0, "Undo"));
                assertFalse(fixture.secondTask.getAssignments().contains(fixture.secondAssignment));
                assertTrue(redo.isEnabled());
                assertEquals(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, active.getTopViewId());
            });
            fixture.settle();
            assertTrue(fixture.rows().isEmpty(), "visible direct pool booking was undone, not the closed one");
            HeadlessDocumentFixture.onEdt(() -> {
                var active = fixture.manager.getCurrentFrame();
                var dropDown = new RibbonDropDownLists(fixture.manager);
                assertFalse(dropDown.popupSnapshot("RibbonTopBarRedo").labels().isEmpty());
                dropDown.popupSnapshot("RibbonTopBarRedo").choose().accept(0);
                assertTrue(fixture.secondTask.getAssignments().contains(fixture.secondAssignment));
                assertEquals(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, active.getTopViewId());
                assertSame(liveUndo, active.getUndoController());
            });
            fixture.settle();
            assertEquals(List.of(fixture.secondAssignment), fixture.rows());
            assertEquals(closedDirty, fixture.first.isGroupDirty());
            assertEquals(closedRevision, fixture.first.getMutationState().revision());
            assertTrue(fixture.firstTask.getAssignments().contains(fixture.firstAssignment));
        }
    }

    @Test
    void closedOriginRetainsPersistedAllocationButCannotAcceptActualWork() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            // The active project is explicitly linked to the first project's saved pool.
            SharedResourcePoolService.getInstance().share(fixture.second, fixture.first,
                SharedResourcePoolService.ConflictPolicy.POOL_TAKES_PRECEDENCE);
            fixture.save(fixture.second, fixture.secondFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);
            assertNotNull(fixture.second.getSharedResourcePoolFile());
            var old = fixture.first.getUndoController();
            byte[] saved = Files.readAllBytes(fixture.firstFile);
            fixture.close(fixture.first);
            assertTrue(old.isOwnerRetired());
            long liveRevision = fixture.second.getMutationState().revision();
            boolean liveDirty = fixture.second.needsSaving();
            assertTrue(fixture.rows().stream().anyMatch(row -> row == fixture.firstAssignment),
                "persisted allocation remains visible in surviving Resource Usage");
            HeadlessDocumentFixture.onEdt(() -> {
                var model = fixture.second.getResourceModel();
                var boundary = fixture.pool.getUndoController();
                assertNotSame(old, boundary);
                assertTrue(boundary.isRetiredPoolBoundary());
                // The original target itself has no sharer metadata; the surviving saved
                // sharer still prevents direct editing, exactly as before retirement.
                assertTrue(boundary.hasRetiredDirectShareOwner());
                assertFalse(SharedResourcePoolService.isDirectShareOwner(fixture.second));
                assertNull(boundary.getDataFactory());
                assertTrue(boundary.getEditNames().isEmpty());
                assertSame(boundary, model.getUndoController(), "retired pool boundary at exact direct entry");
                assertSame(fixture.first, old.getDataFactory());
                var row = model.search(fixture.firstAssignment);
                assertNotNull(row);
                var assignment = fixture.firstAssignment;
                var context = new com.microproject.field.FieldContext();
                context.setInterval(new com.microproject.model.time.ImmutableInterval(assignment.getStart(), assignment.getEnd()));
                var field = com.microproject.configuration.Configuration.getFieldFromId("Field.actualWork");
                long before = assignment.getActualWork(context);
                long revision = fixture.first.getMutationState().revision();
                boolean dirty = fixture.first.needsSaving();
                Throwable refusal = null;
                try { model.setFieldValue(field, row, this, "1h", context, com.microproject.node.model.NodeModel.NORMAL); }
                catch (Throwable failure) { refusal = failure; }
                Throwable observed = refusal;
                assertAll(() -> {
                        var failure = assertInstanceOf(com.microproject.field.FieldParseException.class, observed);
                        assertEquals(com.microproject.i18n.Messages.getString("Message.actualWorkOwnerClosed"), failure.getMessage());
                    },
                    () -> assertEquals(before, assignment.getActualWork(context)),
                    () -> assertEquals(revision, fixture.first.getMutationState().revision()),
                    () -> assertEquals(dirty, fixture.first.needsSaving()),
                    () -> assertEquals(liveRevision, fixture.second.getMutationState().revision()),
                    () -> assertEquals(liveDirty, fixture.second.needsSaving()),
                    () -> assertFalse(old.canUndo()));
            });
            fixture.settle();
            assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
            long closedRevision = fixture.first.getMutationState().revision();
            boolean closedDirty = fixture.first.isGroupDirty();
            HeadlessDocumentFixture.onEdt(() -> {
                var active = fixture.manager.getCurrentFrame();
                assertEquals(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, active.getTopViewId());
                assertSame(fixture.second.getUndoController(), active.getUndoController());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).isEnabled());
                fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).actionPerformed(
                    new java.awt.event.ActionEvent(active, 0, "Undo"));
                assertFalse(fixture.secondTask.getAssignments().contains(fixture.secondAssignment));
                assertTrue(fixture.firstTask.getAssignments().contains(fixture.firstAssignment));
                assertTrue(fixture.resource.getAssignments().contains(fixture.firstAssignment));
            });
            fixture.settle();
            assertEquals(List.of(fixture.firstAssignment), fixture.rows(), "saved external booking remains visible");
            HeadlessDocumentFixture.onEdt(() -> {
                var active = fixture.manager.getCurrentFrame();
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_REDO).isEnabled());
                fixture.manager.getAction(MenuActionConstants.ACTION_REDO).actionPerformed(
                    new java.awt.event.ActionEvent(active, 0, "Redo"));
                assertTrue(fixture.secondTask.getAssignments().contains(fixture.secondAssignment));
                assertEquals(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL, active.getTopViewId());
            });
            fixture.settle();
            assertEquals(2, fixture.rows().size());
            assertEquals(closedRevision, fixture.first.getMutationState().revision());
            assertEquals(closedDirty, fixture.first.isGroupDirty());
            assertArrayEquals(saved, Files.readAllBytes(fixture.firstFile));
        }
    }

    @Test
    void liveResourceRenameAfterOriginCloseBelongsToSurvivingDocument() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            fixture.resource.setInitials("");
            fixture.resource.getWorkCalendar().setName("Independent calendar name");
            fixture.close(fixture.first);
            var old = fixture.first.getUndoController();
            var live = fixture.second.getUndoController();
            var before = old.getEditNames().size();
            var liveBefore = live.getEditNames().size();
            byte[] oldFile = Files.readAllBytes(fixture.firstFile);
            boolean firstDirty = fixture.first.isGroupDirty();
            long firstRevision = fixture.first.getMutationState().revision();
            HeadlessDocumentFixture.onEdt(() -> assertTrue(fixture.manager.getCurrentFrame()
                .activateView(MenuActionConstants.ACTION_RESOURCES)));
            fixture.settle();
            HeadlessDocumentFixture.onEdt(() -> {
                var frame = fixture.manager.getCurrentFrame();
                assertSame(live, frame.getUndoController());
                var sheet = frame.getActiveSpreadSheet();
                int row = -1, col = -1;
                for (int r = 0; r < sheet.getRowCount(); r++) {
                    var node = sheet.getNodeAtViewRow(r);
                    if (node != null && node.getImpl() == fixture.resource) row = r;
                }
                var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
                for (int c = 0; c < sheet.getColumnCount(); c++) {
                    var field = model.getFieldInColumn(sheet.convertColumnIndexToModel(c));
                    if (field != null && "Field.name".equals(field.getId())) col = c;
                }
                assertTrue(row >= 0 && col >= 0, "actual resource name cell");
                assertTrue(sheet.editCellAt(row, col), "resource name editor");
                var editor = sheet.getEditorComponent();
                assertInstanceOf(com.microproject.ui.view.spreadsheet.renderer.NameCellComponent.class, editor);
                ((com.microproject.ui.view.spreadsheet.renderer.NameCellComponent)editor).setText("Renamed live engineer");
                assertTrue(sheet.getCellEditor().stopCellEditing());
            });
            fixture.settle();
            assertEquals("Renamed live engineer", fixture.resource.getName());
            String renamedInitials = fixture.resource.getInitials();
            assertFalse(renamedInitials.isEmpty());
            assertEquals("Renamed live engineer", fixture.resource.getWorkCalendar().getName());
            assertEquals(firstDirty, fixture.first.isGroupDirty());
            assertEquals(firstRevision, fixture.first.getMutationState().revision());
            assertEquals(before, old.getEditNames().size(), "retired history must not receive a new edit");
            assertEquals(liveBefore + 1, live.getEditNames().size());
            assertTrue(fixture.second.isGroupDirty());
            assertTrue(fixture.second.needsSaving());
            HeadlessDocumentFixture.onEdt(() -> {
                var outline = fixture.pool.getResourceOutline();
                var refused = assertThrows(com.microproject.field.FieldParseException.class,
                    () -> outline.setFieldValue(com.microproject.configuration.Configuration.getFieldFromId("Field.name"),
                        outline.search(fixture.resource), this, "Unsupported grouped rename",
                        new com.microproject.field.FieldContext(), com.microproject.node.model.NodeModel.NORMAL));
                assertEquals(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"), refused.getMessage());
                assertEquals("Renamed live engineer", fixture.resource.getName());
            });
            assertEquals(liveBefore + 1, live.getEditNames().size());
            assertArrayEquals(oldFile, Files.readAllBytes(fixture.firstFile));
            byte[] bytes = fixture.save(fixture.second, fixture.secondFile);
            var reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes));
            try {
                assertNotNull(ResourcePool.findResourceByName("Renamed live engineer", reopened.getResourcePool()));
            } finally { reopened.dispose(); }
            HeadlessDocumentFixture.onEdt(() -> {
                assertEquals(MenuActionConstants.ACTION_RESOURCES, fixture.manager.getCurrentFrame().getTopViewId());
                assertSame(live, fixture.manager.getCurrentFrame().getUndoController());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).isEnabled());
                fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).actionPerformed(
                    new java.awt.event.ActionEvent(fixture.manager.getCurrentFrame(),0,"Undo"));
                assertEquals("Shared Engineer", fixture.resource.getName());
                assertEquals("", fixture.resource.getInitials());
                assertEquals("Independent calendar name", fixture.resource.getWorkCalendar().getName());
                assertTrue(fixture.manager.getAction(MenuActionConstants.ACTION_REDO).isEnabled());
                fixture.manager.getAction(MenuActionConstants.ACTION_REDO).actionPerformed(
                    new java.awt.event.ActionEvent(fixture.manager.getCurrentFrame(),0,"Redo"));
                assertEquals("Renamed live engineer", fixture.resource.getName());
                assertEquals(renamedInitials, fixture.resource.getInitials());
                assertEquals("Renamed live engineer", fixture.resource.getWorkCalendar().getName());
                assertEquals(MenuActionConstants.ACTION_RESOURCES, fixture.manager.getCurrentFrame().getTopViewId());
            });
            fixture.settle();
            assertArrayEquals(bytes, Files.readAllBytes(fixture.secondFile));
            assertArrayEquals(oldFile, Files.readAllBytes(fixture.firstFile));
            assertEquals(firstDirty, fixture.first.isGroupDirty());
            assertEquals(before, old.getEditNames().size());
        }
    }

    @Test
    void renameAfterOriginCloseLeavesTheCalendarOfTheSurvivingProjectAlone() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            var shared = (com.microproject.model.calendar.WorkingCalendar) fixture.second.getWorkCalendar();
            String sharedName = shared.getName();
            fixture.resource.setWorkCalendar(shared);
            fixture.close(fixture.first);
            assertNull(editResourceIdentityInSheet(fixture, fixture.second, "Field.name", "Renamed sharer"));
            var own = fixture.resource.getWorkCalendar();
            assertNotSame(shared, own);
            assertEquals("Renamed sharer", own.getName());
            assertEquals(sharedName, shared.getName());
            HeadlessDocumentFixture.onEdt(() -> fixture.second.getUndoController().undo());
            assertEquals("Shared Engineer", fixture.resource.getName());
            assertSame(shared, fixture.resource.getWorkCalendar());
            assertEquals(sharedName, shared.getName());
            HeadlessDocumentFixture.onEdt(() -> fixture.second.getUndoController().redo());
            assertSame(own, fixture.resource.getWorkCalendar());
            assertEquals("Renamed sharer", own.getName());
            assertEquals(sharedName, shared.getName());
        }
    }

    @Test
    void survivingResourceSheetInitialsEditorAfterRetirement() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            String name = fixture.resource.getName(), initials = fixture.resource.getInitials();
            var originalHistory = fixture.first.getUndoController();
            int priorOrigin = originalHistory.getEditNames().size(), priorSurvivor = fixture.second.getUndoController().getEditNames().size();
            assertNull(editResourceIdentityInSheet(fixture, fixture.second, "Field.initials", "Before close"));
            assertEquals("Before close", fixture.resource.getInitials());
            assertEquals(priorOrigin + 1, originalHistory.getEditNames().size());
            assertEquals(priorSurvivor, fixture.second.getUndoController().getEditNames().size());
            HeadlessDocumentFixture.onEdt(originalHistory::undo);
            assertEquals(initials, fixture.resource.getInitials());
            var calendar = fixture.resource.getWorkCalendar();
            HeadlessDocumentFixture.onEdt(() -> calendar.setName("Independent calendar"));
            fixture.save(fixture.first, fixture.firstFile);
            fixture.save(fixture.second, fixture.secondFile);
            HeadlessDocumentFixture.onEdt(() -> {
                fixture.first.setGroupDirty(false);
                fixture.second.setGroupDirty(false);
            });
            fixture.close(fixture.first);
            var retired = fixture.first.getUndoController();
            var live = fixture.second.getUndoController();
            int retiredCount = retired.getEditNames().size(), before = live.getEditNames().size();
            var oldFile = Files.readAllBytes(fixture.firstFile);
            var priorSurvivorFile = Files.readAllBytes(fixture.secondFile);

            assertNull(editResourceIdentityInSheet(fixture, fixture.second, "Field.initials", "IJ"));
            assertEquals("IJ", fixture.resource.getInitials());
            assertEquals(before + 1, live.getEditNames().size());
            assertEquals(retiredCount, retired.getEditNames().size());
            assertTrue(fixture.second.needsSaving());
            HeadlessDocumentFixture.onEdt(() -> {
                live.undo();
                assertEquals(initials, fixture.resource.getInitials());
                assertEquals(name, fixture.resource.getName());
                live.redo();
                assertEquals("IJ", fixture.resource.getInitials());
            });
            assertSame(fixture.resource, fixture.secondAssignment.getResource());
            assertEquals(name, fixture.resource.getName());
            assertSame(calendar, fixture.resource.getWorkCalendar());
            assertEquals("Independent calendar", calendar.getName());
            var bytes = fixture.save(fixture.second, fixture.secondFile);
            var control = new MpoFileImporter().loadProject(new ByteArrayInputStream(priorSurvivorFile));
            try {
                var reloaded = new MpoFileImporter().loadProject(new ByteArrayInputStream(bytes));
                try {
                    var savedResource = ResourcePool.findResourceByName(name, reloaded.getResourcePool());
                    var priorResource = ResourcePool.findResourceByName(name, control.getResourcePool());
                    assertEquals(initials, priorResource.getInitials());
                    assertEquals("IJ", savedResource.getInitials());
                    assertEquals(fixture.resource.getUniqueId(), savedResource.getUniqueId());
                    // Compare native to native: the writer assigns its own serialized assignment UID.
                    var assignments = savedResource.getAssignments().stream().map(Assignment.class::cast).toList();
                    var priorAssignments = priorResource.getAssignments().stream().map(Assignment.class::cast).toList();
                    assertEquals(1, priorAssignments.size());
                    assertEquals(1, assignments.size());
                    assertEquals(priorAssignments.getFirst().getUniqueId(), assignments.getFirst().getUniqueId());
                    assertEquals(fixture.secondTask.getUniqueId(), assignments.getFirst().getTask().getUniqueId());
                    assertEquals(fixture.secondAssignment.getWork(null), assignments.getFirst().getWork(null));
                } finally { reloaded.dispose(); }
            } finally { control.dispose(); }
            assertArrayEquals(oldFile, Files.readAllBytes(fixture.firstFile));
            assertFalse(fixture.first.isGroupDirty());
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"Field.name", "Field.initials"})
    void laterLiveSharerIdentityEditCannotBeOverwrittenByEarlierDocumentUndo(String fieldId) throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            var third = fixture.project(new DataFactoryUndoController(), "Third sharer");
            third.setFileName(folder.resolve("third.mpo").toString());
            fixture.save(third, folder.resolve("third.mpo"));
            third.setGroupDirty(false);
            HeadlessDocumentFixture.onEdt(() -> assertTrue(fixture.factory.addProject(third, false, false)));
            fixture.settle();
            try {
                HeadlessDocumentFixture.onEdt(() -> {
                    var thirdFrame = fixture.manager.getFrameForProject(third);
                    fixture.manager.setCurrentFrame(thirdFrame);
                    assertTrue(thirdFrame.activateView(MenuActionConstants.ACTION_RESOURCES));
                });
                fixture.settle();
                HeadlessDocumentFixture.onEdt(() -> {
                    var secondFrame = fixture.manager.getFrameForProject(fixture.second);
                    fixture.manager.setCurrentFrame(secondFrame);
                    assertTrue(secondFrame.activateView(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL));
                    assertSame(fixture.first.getUndoController(), fixture.manager.getFrameForProject(third).getUndoController());
                });
                fixture.settle();
                fixture.close(fixture.first);
                HeadlessDocumentFixture.onEdt(() -> {
                    assertSame(fixture.second.getUndoController(), fixture.manager.getCurrentFrame().getUndoController());
                    assertSame(third.getUndoController(), fixture.manager.getFrameForProject(third).getUndoController(),
                        "inactive same-pool frame detaches the old history too");
                });
                var firstHistory = fixture.first.getUndoController();
                var secondHistory = fixture.second.getUndoController();
                var thirdHistory = third.getUndoController();
                int firstCount = firstHistory.getEditNames().size(), secondCount = secondHistory.getEditNames().size(),
                    thirdCount = thirdHistory.getEditNames().size();
                String original = sharedIdentity(fixture, fieldId);
                assertNull(editResourceIdentityInSheet(fixture, fixture.second, fieldId, "First live rename"));
                assertEquals(secondCount + 1, secondHistory.getEditNames().size());
                assertEquals(thirdCount, thirdHistory.getEditNames().size());
                assertTrue(third.isGroupDirty(), "all direct sharers must save shared data");
                assertNull(editResourceIdentityInSheet(fixture, third, fieldId, "Newer live rename"));
                assertEquals(thirdCount + 1, thirdHistory.getEditNames().size());
                assertEquals(secondCount + 1, secondHistory.getEditNames().size());
                assertEquals(firstCount, firstHistory.getEditNames().size());
                var earlier = secondHistory.nextEdit(true);
                long secondRevision = fixture.second.getMutationState().revision();
                long thirdRevision = third.getMutationState().revision();
                HeadlessDocumentFixture.onEdt(() -> {
                    fixture.manager.setCurrentFrame(fixture.manager.getFrameForProject(fixture.second));
                    assertEquals(MenuActionConstants.ACTION_RESOURCES, fixture.manager.getCurrentFrame().getTopViewId());
                });
                fixture.settle();
                HeadlessDocumentFixture.onEdt(() -> fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).actionPerformed(
                    new java.awt.event.ActionEvent(fixture.manager.getCurrentFrame(),0,"Undo")));
                fixture.settle();
                assertEquals("Newer live rename", sharedIdentity(fixture, fieldId));
                assertSame(earlier, secondHistory.nextEdit(true), "refusal leaves the original history cursor");
                HeadlessDocumentFixture.onEdt(() -> assertEquals(
                    java.util.Locale.getDefault().getLanguage().equals("ja")
                        ? "共有リソースは別の文書で変更されています。先に新しい編集を元に戻してください。"
                        : "This shared resource has changed in another document. Undo the newer edit first.",
                    fixture.manager.getCurrentFrame().statusBar.historyFeedbackLabel().getText()));
                assertEquals(secondRevision, fixture.second.getMutationState().revision());
                assertEquals(thirdRevision, third.getMutationState().revision());
                HeadlessDocumentFixture.onEdt(() -> {
                    fixture.manager.setCurrentFrame(fixture.manager.getFrameForProject(third));
                    assertEquals(MenuActionConstants.ACTION_RESOURCES, fixture.manager.getCurrentFrame().getTopViewId());
                });
                fixture.settle();
                HeadlessDocumentFixture.onEdt(() -> fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).actionPerformed(
                    new java.awt.event.ActionEvent(fixture.manager.getCurrentFrame(),0,"Undo")));
                fixture.settle();
                assertEquals("First live rename", sharedIdentity(fixture, fieldId));
                HeadlessDocumentFixture.onEdt(() -> {
                    fixture.manager.setCurrentFrame(fixture.manager.getFrameForProject(fixture.second));
                    fixture.manager.getAction(MenuActionConstants.ACTION_UNDO).actionPerformed(
                        new java.awt.event.ActionEvent(fixture.manager.getCurrentFrame(),0,"Undo"));
                });
                fixture.settle();
                assertEquals(original, sharedIdentity(fixture, fieldId));
                assertTrue(secondHistory.canRedo());
                assertFalse(fixture.first.isGroupDirty());
            } finally { third.setGroupDirty(false); fixture.close(third); }
        }
    }

    private static String sharedIdentity(Fixture fixture, String fieldId) {
        return "Field.name".equals(fieldId) ? fixture.resource.getName() : fixture.resource.getInitials();
    }

    private static Exception editResourceIdentityInSheet(Fixture fixture, Project project, String fieldId, String value) throws Exception {
        var refusal = new java.util.concurrent.atomic.AtomicReference<Exception>();
        HeadlessDocumentFixture.onEdt(() -> {
            fixture.manager.setCurrentFrame(fixture.manager.getFrameForProject(project));
            assertTrue(fixture.manager.getCurrentFrame().activateView(MenuActionConstants.ACTION_RESOURCES));
        });
        fixture.settle();
        HeadlessDocumentFixture.onEdt(() -> {
            var sheet = fixture.manager.getCurrentFrame().getActiveSpreadSheet();
            var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel) sheet.getModel();
            int row = -1, col = -1;
            for (int r = 0; r < sheet.getRowCount(); r++) {
                var node = sheet.getNodeAtViewRow(r);
                if (node != null && node.getImpl() == fixture.resource) row = r;
            }
            for (int c = 0; c < sheet.getColumnCount(); c++) {
                var field = model.getFieldInColumn(sheet.convertColumnIndexToModel(c));
                if (field != null && fieldId.equals(field.getId())) col = c;
            }
            assertTrue(row >= 0 && col >= 0);
            assertTrue(sheet.editCellAt(row, col));
            if ("Field.name".equals(fieldId)) {
                assertInstanceOf(com.microproject.ui.view.spreadsheet.renderer.NameCellComponent.class,
                    sheet.getEditorComponent()).setText(value);
            } else {
                assertInstanceOf(javax.swing.text.JTextComponent.class, sheet.getEditorComponent()).setText(value);
            }
            boolean accepted = sheet.getCellEditor().stopCellEditing();
            refusal.set(sheet.getLastException());
            assertEquals(refusal.get() == null, accepted);
            if (refusal.get() != null && sheet.isEditing()) sheet.getCellEditor().cancelCellEditing();
        });
        fixture.settle();
        return refusal.get();
    }

    @Test
    void retiredPoolRejectsBlankCreationAndStructuralCommandsBeforeMutation() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            fixture.close(fixture.first);
            var old = fixture.first.getUndoController();
            int oldCount = old.getEditNames().size();
            int resources = fixture.pool.getResourceList().size();
            int liveCount = fixture.second.getUndoController().getEditNames().size();
            long firstRevision = fixture.first.getMutationState().revision(), liveRevision = fixture.second.getMutationState().revision();
            HeadlessDocumentFixture.onEdt(() -> assertTrue(fixture.manager.getCurrentFrame()
                .activateView(MenuActionConstants.ACTION_RESOURCES)));
            fixture.settle();
            HeadlessDocumentFixture.onEdt(() -> {
                var sheet = fixture.manager.getCurrentFrame().getActiveSpreadSheet();
                var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel)sheet.getModel();
                int row = -1, col = -1;
                for (int r=0; r<sheet.getRowCount(); r++) {
                    var n=sheet.getNodeAtViewRow(r);
                    if (n!=null && n.isVoid()) { row=r; break; }
                }
                for (int c=0; c<sheet.getColumnCount(); c++) {
                    var field=model.getFieldInColumn(sheet.convertColumnIndexToModel(c));
                    if (field!=null && "Field.name".equals(field.getId())) { col=c; break; }
                }
                assertTrue(row>=0 && col>=0);
                assertTrue(sheet.editCellAt(row,col));
                var editor=assertInstanceOf(com.microproject.ui.view.spreadsheet.renderer.NameCellComponent.class,sheet.getEditorComponent());
                editor.setText("New resource after owner close");
                assertFalse(sheet.getCellEditor().stopCellEditing());
                assertNotNull(sheet.getLastException());
                assertEquals(com.microproject.i18n.Messages.getString("Message.sharedResourceEditUnavailable"),
                    sheet.getLastException().getMessage());
                if (sheet.isEditing()) sheet.getCellEditor().cancelCellEditing();
                assertEquals(List.of("error message {0}"), fixture.severe);
                fixture.severe.clear();

                var outline = fixture.pool.getResourceOutline();
                var resourceNode = outline.search(fixture.resource);
                assertNotNull(resourceNode);
                int resourceRow = -1;
                for (int r=0; r<sheet.getRowCount(); r++)
                    if (sheet.getNodeAtViewRow(r) == resourceNode) resourceRow = r;
                assertTrue(resourceRow >= 0);
                sheet.setRowSelectionInterval(resourceRow, resourceRow);
                fixture.manager.getAction(MenuActionConstants.ACTION_INSERT_RESOURCE).actionPerformed(
                    new java.awt.event.ActionEvent(sheet, 0, "Insert resource"));
                fixture.manager.getAction(MenuActionConstants.ACTION_DELETE).actionPerformed(
                    new java.awt.event.ActionEvent(sheet, 0, "Delete resource"));
                sheet.executeAction(MenuActionConstants.ACTION_DELETE); // same contextual popup command


                var clipboard = new java.awt.datatransfer.Clipboard("retired pool test");
                clipboard.setContents(new java.awt.datatransfer.StringSelection("unchanged"), null);
                sheet.getTransferHandler().exportToClipboard(sheet, clipboard, javax.swing.TransferHandler.MOVE);
                assertEquals("unchanged", clipboard.getData(java.awt.datatransfer.DataFlavor.stringFlavor));
                assertFalse(sheet.getTransferHandler().importData(sheet, new java.awt.datatransfer.StringSelection("Pasted resource")));
                assertFalse(sheet.clearSelectedCellValues(new int[]{resourceRow},new int[]{col}));

                var normal = com.microproject.node.model.NodeModel.NORMAL;
                var root = (com.microproject.node.Node) outline.getHierarchy().getRoot();
                var blank = com.microproject.node.NodeFactory.getInstance().createVoidNode();
                assertThrows(IllegalStateException.class, () -> outline.add(root, blank, normal));
                assertThrows(IllegalStateException.class, () -> outline.paste(root, List.of(blank), 0, normal));
                assertThrows(IllegalStateException.class, () -> outline.remove(resourceNode, normal));
                assertThrows(IllegalStateException.class, () -> outline.relocate(List.of(resourceNode),root,0,normal));
                assertSame(resourceNode, outline.search(fixture.resource));
                assertNull(blank.getParent());
            });
            fixture.settle();
            assertNull(ResourcePool.findResourceByName("New resource after owner close",fixture.pool));
            assertEquals(resources, fixture.pool.getResourceList().size());
            assertEquals(oldCount, old.getEditNames().size());
            assertEquals(liveCount, fixture.second.getUndoController().getEditNames().size());
            assertEquals(firstRevision,fixture.first.getMutationState().revision());
            assertEquals(liveRevision,fixture.second.getMutationState().revision());
            assertFalse(fixture.first.isGroupDirty());
            assertFalse(fixture.second.isGroupDirty());
        }
    }

    @Test
    void liveOriginStillMaterializesResourceRowsNormally() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            int resources = fixture.pool.getResourceList().size();
            int before = fixture.first.getUndoController().getEditNames().size();
            HeadlessDocumentFixture.onEdt(() -> {
                fixture.manager.setCurrentFrame(fixture.manager.getFrameForProject(fixture.first));
                assertTrue(fixture.manager.getCurrentFrame().activateView(MenuActionConstants.ACTION_RESOURCES));
            });
            fixture.settle();
            HeadlessDocumentFixture.onEdt(() -> {
                var sheet = fixture.manager.getCurrentFrame().getActiveSpreadSheet();
                var model = (com.microproject.ui.view.spreadsheet.SpreadSheetModel)sheet.getModel();
                int row = -1, col = -1;
                for (int r=0; r<sheet.getRowCount(); r++) {
                    var n=sheet.getNodeAtViewRow(r);
                    if (n!=null && n.isVoid()) { row=r; break; }
                }
                for (int c=0; c<sheet.getColumnCount(); c++) {
                    var field=model.getFieldInColumn(sheet.convertColumnIndexToModel(c));
                    if (field!=null && "Field.name".equals(field.getId())) { col=c; break; }
                }
                assertTrue(row>=0 && col>=0);
                assertTrue(sheet.editCellAt(row,col));
                var editor=assertInstanceOf(com.microproject.ui.view.spreadsheet.renderer.NameCellComponent.class,sheet.getEditorComponent());
                editor.setText("New resource while history owner is live");
                assertTrue(sheet.getCellEditor().stopCellEditing());
                assertNull(sheet.getLastException());
            });
            fixture.settle();
            assertEquals(resources+1,fixture.pool.getResourceList().size());
            assertNotNull(ResourcePool.findResourceByName("New resource while history owner is live",fixture.pool));
            assertTrue(fixture.first.getUndoController().getEditNames().size()>before);
            assertTrue(fixture.first.isGroupDirty());
        }
    }

    @Test
    void twoLiveSharersDoNotOwnClosedOriginalProjectOrItsHistory() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            var third = fixture.project(new DataFactoryUndoController(), "Third live sharer");
            try {
                third.setFileName(folder.resolve("third-live.mpo").toString());
                var thirdTask = fixture.task(third, "Third booking", 500);
                var thirdAssignment = AssignmentService.getInstance().newAssignment(thirdTask, fixture.resource, 1D, 0L, this);
                third.recalculate();
                fixture.save(third, folder.resolve("third-live.mpo"));
                third.setGroupDirty(false);
                HeadlessDocumentFixture.onEdt(() -> assertTrue(fixture.factory.addProject(third, false, false)));
                fixture.settle();
                var secondHistory = fixture.second.getUndoController();
                var thirdHistory = third.getUndoController();
                var secondStep = secondHistory.nextEdit(true);
                var thirdStep = thirdHistory.nextEdit(true);
                assertNotNull(secondStep);
                assertNotNull(thirdStep);
                var closed = closeAndReleaseOriginal(fixture);
                var boundary = fixture.pool.getUndoController();
                assertTrue(boundary.isRetiredPoolBoundary());
                assertTrue(boundary.hasRetiredDirectShareOwner());
                assertNull(boundary.getDataFactory());
                assertTrue(boundary.getEditNames().isEmpty());
                assertEquals(List.of(fixture.second, third), fixture.pool.getProjects());
                assertEquals(2, fixture.resource.getAssignments().size());
                assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
                assertTrue(fixture.resource.getAssignments().contains(thirdAssignment));
                assertSame(secondStep, secondHistory.nextEdit(true));
                assertSame(thirdStep, thirdHistory.nextEdit(true));
                for (int i = 0; i < 40 && closed.stream().anyMatch(reference -> reference.get() != null); i++) {
                    fixture.settle();
                    System.gc();
                    Thread.sleep(25L);
                }
                assertAll(() -> assertNull(closed.get(0).get(), "closed Project is no longer owned by live pool"),
                    () -> assertNull(closed.get(1).get(), "closed concrete history is no longer owned by live pool"),
                    () -> assertNull(closed.get(2).get(), "closed frame is no longer owned by live pool"));
                HeadlessDocumentFixture.onEdt(secondHistory::undo);
                fixture.settle();
                assertFalse(fixture.resource.getAssignments().contains(fixture.secondAssignment));
                assertTrue(fixture.resource.getAssignments().contains(thirdAssignment));
                HeadlessDocumentFixture.onEdt(secondHistory::redo);
                fixture.settle();
                assertTrue(fixture.resource.getAssignments().contains(fixture.secondAssignment));
                assertSame(thirdStep, thirdHistory.nextEdit(true));
            } finally { third.setGroupDirty(false); fixture.close(third); }
        }
    }

    @Test
    void levelingUndoDoesNotRetainClosedUnchangedSharedProject() throws Exception {
        try (var fixture = new Fixture(folder)) {
            fixture.open();
            fixture.firstTask.setPriority(900);
            fixture.secondTask.setPriority(100);
            fixture.first.recalculate();
            fixture.second.recalculate();
            fixture.save(fixture.first, fixture.firstFile);
            fixture.save(fixture.second, fixture.secondFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);

            long closedStart = fixture.firstTask.getStart();
            long closedFinish = fixture.firstTask.getEnd();
            long liveStart = fixture.secondTask.getStart();
            long liveFinish = fixture.secondTask.getEnd();
            long liveTaskUid = fixture.secondTask.getUniqueId();
            var liveHistory = fixture.second.getUndoController();
            var planReference = applyLiveLeveling(fixture, liveHistory);
            long leveledStart = fixture.secondTask.getStart();
            long leveledFinish = fixture.secondTask.getEnd();
            assertTrue(leveledStart > liveStart);
            assertEquals(closedStart, fixture.firstTask.getStart());
            assertEquals(closedFinish, fixture.firstTask.getEnd());
            assertTrue(liveHistory.canUndo());

            fixture.save(fixture.first, fixture.firstFile);
            fixture.save(fixture.second, fixture.secondFile);
            // Two explicit saves may differ in ZIP bytes; closing and Undo must not touch the last one.
            byte[] closedDocument = Files.readAllBytes(fixture.firstFile);
            fixture.first.setGroupDirty(false);
            fixture.second.setGroupDirty(false);
            var closed = closeAndReleaseOriginal(fixture);
            assertArrayEquals(closedDocument, Files.readAllBytes(fixture.firstFile));
            for (int i = 0; i < 40 && closed.stream().anyMatch(reference -> reference.get() != null); i++) {
                fixture.settle();
                System.gc();
                Thread.sleep(25L);
            }
            assertAll(() -> assertNull(closed.get(0).get(), "leveling history must not own the closed Project"),
                () -> assertNull(closed.get(1).get(), "leveling history must not own the closed controller"),
                () -> assertNull(closed.get(2).get(), "the closed frame must be released"),
                () -> assertNull(planReference.get(), "undo history must retain only replay data, not the preview plan"));

            HeadlessDocumentFixture.onEdt(liveHistory::undo);
            fixture.settle();
            assertEquals(liveStart, fixture.secondTask.getStart());
            assertEquals(liveFinish, fixture.secondTask.getEnd());
            HeadlessDocumentFixture.onEdt(liveHistory::redo);
            fixture.settle();
            assertEquals(leveledStart, fixture.secondTask.getStart());
            assertEquals(leveledFinish, fixture.secondTask.getEnd());
            assertArrayEquals(closedDocument, Files.readAllBytes(fixture.firstFile));

            byte[] liveDocument = fixture.save(fixture.second, fixture.secondFile);
            Project reopened = new MpoFileImporter().loadProject(new ByteArrayInputStream(liveDocument));
            try {
                var reloadedTask = reopened.findByUniqueId(liveTaskUid);
                assertNotNull(reloadedTask);
                assertEquals(leveledStart, reloadedTask.getStart());
                assertEquals(leveledFinish, reloadedTask.getEnd());
                assertEquals(fixture.secondTask.getLevelingDelay(), reloadedTask.getLevelingDelay());
            } finally { reopened.dispose(); }
        }
    }

    private static java.lang.ref.WeakReference<ResourceLevelingService.Plan> applyLiveLeveling(
        Fixture fixture, DataFactoryUndoController liveHistory) {
        var plan = fixture.plan();
        assertEquals(List.of(fixture.secondTask), plan.affectedTasks(),
            "the lower-priority live task is moved while the closed high-priority task blocks it");
        liveHistory.clear();
        plan.apply(liveHistory.getEditSupport());
        return new java.lang.ref.WeakReference<>(plan);
    }

    private static List<java.lang.ref.WeakReference<?>> closeAndReleaseOriginal(Fixture fixture) throws Exception {
        var owner = fixture.first;
        var originalTask = fixture.firstTask;
        var retired = owner.getUndoController();
        var frame = fixture.manager.getFrameForProject(owner);
        var names = retired.getEditNames();
        assertFalse(names.isEmpty());
        var references = List.<java.lang.ref.WeakReference<?>>of(new java.lang.ref.WeakReference<>(owner),
            new java.lang.ref.WeakReference<>(retired), new java.lang.ref.WeakReference<>(frame),
            new java.lang.ref.WeakReference<>(originalTask));
        fixture.close(owner);
        assertTrue(retired.isOwnerRetired());
        assertEquals(names, retired.getEditNames(), "no concrete retired history is cleared");
        assertSame(owner, retired.getDataFactory());
        assertTrue(fixture.firstTask.getAssignments().contains(fixture.firstAssignment));
        assertSame(owner, originalTask.getProject(), "closing the owner must not rebind the original task");
        assertSame(owner, originalTask.getOwningProject(), "closing the owner must not change task ownership");
        fixture.first = null;
        fixture.firstTask = null;
        fixture.firstAssignment = null;
        return references;
    }

    private static final class Fixture implements AutoCloseable {
        final boolean newLook = Environment.isNewLook(), batch = Environment.isBatchMode(), client = Environment.isClientSide();
        final com.microproject.job.JobQueue previousQueue = SessionFactory.getInstance().getJobQueue();
        final java.lang.reflect.Field globalPoolField;
        final Object previousGlobalPool;
        final Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        final CopyOnWriteArrayList<Throwable> deferredFailures = new CopyOnWriteArrayList<>();
        final CopyOnWriteArrayList<String> severe = new CopyOnWriteArrayList<>();
        final Logger rootLogger = Logger.getLogger("");
        final Handler logGuard = new Handler() {
            @Override public void publish(LogRecord record) {
                if (record.getLevel().intValue() >= Level.SEVERE.intValue()) severe.add(record.getMessage());
            }
            @Override public void flush() { }
            @Override public void close() { }
        };
        ResourcePool pool;
        Project first, second;
        NormalTask firstTask, secondTask;
        ResourceImpl resource;
        Assignment firstAssignment, secondAssignment;
        final Path firstFile, secondFile;
        GraphicManager manager;
        ProjectFactory factory;

        Fixture(Path directory) throws Exception {
            globalPoolField = ResourcePool.class.getDeclaredField("globalPool");
            globalPoolField.setAccessible(true);
            previousGlobalPool = globalPoolField.get(null);
            firstFile = directory.resolve("shared-first.mpo"); secondFile = directory.resolve("shared-second.mpo");
        }

        void open() throws Exception {
            Environment.setNewLook(true); Environment.setClientSide(true); Environment.setBatchMode(true);
            Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                if (thread.getName().startsWith("AWT-EventQueue")) deferredFailures.add(error);
                if (previousHandler != null) previousHandler.uncaughtException(thread, error);
            });
            rootLogger.addHandler(logGuard);
            var undo = new DataFactoryUndoController();
            pool = ResourcePool.createRourcePool("Shared", undo);
            first = project(undo, "Closed origin"); second = project(new DataFactoryUndoController(), "Surviving sharer");
            resource = (ResourceImpl) pool.createScriptedResource(); resource.setName("Shared Engineer");
            firstTask = task(first, "Closed booking", 100); secondTask = task(second, "Live booking", 900);
            firstAssignment = AssignmentService.getInstance().newAssignment(firstTask, resource, 1D, 0L, this);
            secondAssignment = AssignmentService.getInstance().newAssignment(secondTask, resource, 1D, 0L, this);
            first.recalculate(); second.recalculate();
            assertEquals(firstTask.getStart(), secondTask.getStart());
            assertEquals(firstTask.getEnd(), secondTask.getEnd());
            first.setFileName(firstFile.toString()); second.setFileName(secondFile.toString());
            save(first, firstFile); save(second, secondFile);
            first.setGroupDirty(false); second.setGroupDirty(false);
            HeadlessDocumentFixture.onEdt(() -> {
                var host = new JPanel();
                manager = new GraphicManager(host);
                ProjectFactory original = manager.getProjectFactory();
                original.getPortfolio().removeObjectListener(manager);
                original.getPortfolio().removeReplacementGuard(manager.documentClose.replacementGuard);
                factory = ProjectFactory.createInstance();
                manager.projectFactory = factory;
                factory.getPortfolio().addObjectListener(manager);
                factory.getPortfolio().addReplacementGuard(manager.documentClose.replacementGuard);
                manager.setFrameManager(new DefaultFrameManager(host, new JPanel(), manager));
                SessionFactory.getInstance().setJobQueue(manager.getJobQueue());
                manager.setMeAsLastGraphicManager();
                assertTrue(factory.addProject(first, false, false));
            });
            settle();
            HeadlessDocumentFixture.onEdt(() -> assertTrue(factory.addProject(second, false, false)));
            settle();
            HeadlessDocumentFixture.onEdt(() ->
                assertTrue(manager.getFrameForProject(second).activateView(MenuActionConstants.ACTION_RESOURCE_USAGE_DETAIL)));
            settle();
        }

        Project project(DataFactoryUndoController undo, String name) {
            var p = Project.createProject(pool, undo);
            p.initialize(false, false); p.setLocal(true); p.setName(name);
            return p;
        }
        NormalTask task(Project project, String name, int priority) {
            var task = project.createScriptedTask();
            task.setName(name); task.setManuallyScheduled(false); task.setPriority(priority); task.setDuration(DAY);
            return task;
        }
        byte[] save(Project project, Path path) throws Exception {
            var out = new ByteArrayOutputStream();
            assertTrue(new MpoFileImporter().saveProject(project, out));
            byte[] bytes = out.toByteArray();
            Files.write(path, bytes); return bytes;
        }
        void settle() throws Exception {
            HeadlessDocumentFixture.onEdt(() -> {});
            HeadlessDocumentFixture.onEdt(() -> {});
        }
        List<Assignment> rows() throws Exception {
            List<Assignment> result = new ArrayList<>();
            HeadlessDocumentFixture.onEdt(() -> {
                var sheet = manager.getFrameForProject(second).getActiveSpreadSheet();
                sheet.expandAllOutlineLevels();
                for (int row = 0; row < sheet.getRowCount(); row++) {
                    var node = sheet.getNodeAtViewRow(row);
                    if (node != null && node.getImpl() instanceof Assignment assignment) result.add(assignment);
                }
            });
            settle(); return result;
        }
        ResourceLevelingService.Plan plan() {
            var options = new ResourceLevelingService.Options(ResourceLevelingService.Order.PRIORITY_STANDARD,
                false, true, Long.MIN_VALUE, Long.MAX_VALUE, false, ResourceLevelingService.Sensitivity.DAY, false, false);
            return new ResourceLevelingService().preview(second, List.of(resource), options);
        }
        void close(Project project) throws Exception {
            if (factory.findFromId(project.getUniqueId()) == null) return;
            HeadlessDocumentFixture.onEdt(() -> manager.closeProject(project));
            long deadline = System.nanoTime() + 30_000_000_000L;
            do {
                settle();
                if (factory.findFromId(project.getUniqueId()) == null && !factory.hasPendingClose(project)) break;
                Thread.sleep(10);
            } while (System.nanoTime() < deadline);
            assertNull(factory.findFromId(project.getUniqueId()));
            assertFalse(factory.hasPendingClose(project));
            HeadlessDocumentFixture.onEdt(() -> assertNull(manager.getFrameForProject(project)));
        }
        @Override public void close() throws Exception {
            try {
                try {
                    try {
                        if (first != null && factory != null) { first.setGroupDirty(false); close(first); }
                    } finally {
                        if (second != null && factory != null) { second.setGroupDirty(false); close(second); }
                    }
                } finally {
                    if (manager != null) HeadlessDocumentFixture.onEdt(manager::cleanUpForWorkspaceRebuild);
                    settle();
                }
            } finally {
                rootLogger.removeHandler(logGuard);
                Thread.setDefaultUncaughtExceptionHandler(previousHandler);
                SessionFactory.getInstance().setJobQueue(previousQueue);
                globalPoolField.set(null, previousGlobalPool);
                Environment.setNewLook(newLook); Environment.setClientSide(client); Environment.setBatchMode(batch);
            }
            assertTrue(deferredFailures.isEmpty(), () -> "Deferred EDT errors " + deferredFailures);
            assertTrue(severe.isEmpty(), () -> "Unexpected severe logs " + severe);
        }
    }
}
