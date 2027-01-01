package com.microproject.ui.taskboard;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.task.ProjectFactory;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import com.microproject.configuration.Configuration;
import com.microproject.datatype.Duration;
import com.microproject.model.task.Project;
import com.microproject.model.task.NormalTask;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.workboard.TaskHistory;
import com.microproject.model.workboard.WorkBoardData;
import com.microproject.node.model.NodeModel;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.ui.privacy.PrivacyDisplayMode;
import com.microproject.undo.DataFactoryUndoController;

class TaskHistoryTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();

    @TempDir Path dir;

    private static javax.swing.JTable table(java.awt.Container root, String name) {
        for (var child : root.getComponents()) {
            if (child instanceof javax.swing.JTable t && name.equals(t.getName())) return t;
            if (child instanceof java.awt.Container c) {
                var nested = table(c, name);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    @Test void goalsAndHistoryStayWithTheEditingDocument() throws Exception {
        DataFactoryUndoController undo = new DataFactoryUndoController();
        Project project = opened.open(Project.createProject(ResourcePool.createRourcePool("history", undo), undo));
        project.initialize(false, false);
        project.setLocal(true);
        project.setStart(Instant.parse("2030-06-03T08:00:00Z").toEpochMilli());
        var rowA = project.createLocalTaskNode(null);
        var rowB = project.createLocalTaskNode(null);
        NormalTask a = (NormalTask) rowA.getImpl(), b = (NormalTask) rowB.getImpl();
        a.setName("initial"); b.setName("second");
        a.setUniqueId(1001L); b.setUniqueId(1002L);
        a.setDuration(Duration.millis(3600000)); b.setDuration(Duration.millis(3600000));
        a.setPercentComplete(1.0); b.setPercentComplete(0);
        project.recalculate();
        undo.clear(); project.setDirty(false); project.setGroupDirty(false);

        var data = WorkBoardData.empty(project.getUniqueId());
        var goalData = TaskHistory.withGoal(project, data, "g", "ship", List.of(1001L, 1002L));
        assertEquals(new TaskHistory.Progress(1, 2), TaskHistory.progress(project, goalData.goals().getFirst()));
        assertEquals(50, TaskHistory.progress(project, goalData.goals().getFirst()).percent());
        assertNull(TaskHistory.progress(project, new WorkBoardData.Goal("e","empty",List.of())).percent());
        assertNull(project.findWorkBoardData());
        long start = a.getStart(), end = a.getEnd();
        assertSame(data, TaskHistory.record(project, data, a, "Field.name", "same", "same", Clock.systemUTC()));
        assertSame(data, TaskHistory.withGoal(project, data, "f","foreign",List.of(99L)));
        assertSame(data, TaskHistory.record(project, data, a,"Field.notes","a","b",Clock.systemUTC()));
        SwingUtilities.invokeAndWait(() -> {
            var board = new TaskBoard(project);
            var panel = new TaskHistoryPanel(project, board::apply);
            panel.refresh();
            assertTrue(board.apply(goalData));
            try {
                project.getTaskModel().setFieldValue(Configuration.getFieldFromId("Field.name"),
                    rowA, this, "changed", null, NodeModel.NORMAL);
            } catch (Exception e) { throw new AssertionError(e); }
            assertEquals("changed", a.getName());
            assertEquals(1, project.getWorkBoardData().history().size());
            assertEquals("initial", project.getWorkBoardData().history().getFirst().before());
            assertEquals("changed", project.getWorkBoardData().history().getFirst().after());
            var entries = project.getWorkBoardData().history();
            assertTrue(board.undo());
            assertEquals("initial", a.getName());
            assertEquals(entries, project.getWorkBoardData().history());
            assertTrue(board.redo());
            assertEquals("changed", a.getName());
            assertEquals(entries, project.getWorkBoardData().history());
            assertTrue(board.moveCard(1001L, TaskBoard.COLUMN_DONE));
            assertEquals(2, project.getWorkBoardData().history().size());
            var recorded = project.getWorkBoardData().history();
            assertTrue(board.undo()); assertEquals(TaskBoard.COLUMN_TODO, board.columnOf(1001L));
            assertEquals(recorded, project.getWorkBoardData().history());
            assertTrue(board.redo()); assertEquals(recorded, project.getWorkBoardData().history());
            assertEquals(start, a.getStart()); assertEquals(end, a.getEnd());
            try {
                project.getTaskModel().setFieldValue(Configuration.getFieldFromId("Field.name"),
                    rowA, this, "changed", null, NodeModel.NORMAL);
            } catch (Exception e) { throw new AssertionError(e); }
            assertEquals(recorded, project.getWorkBoardData().history());
            panel.refresh();
            assertEquals(recorded, project.getWorkBoardData().history());
            assertEquals(2, table(panel, "taskHistoryTable").getRowCount());
            assertEquals(1, table(panel, "taskGoalsTable").getRowCount());
            assertTrue(PrivacyDisplayMode.toggle(project));
            panel.refresh();
            assertEquals(0, table(panel, "taskHistoryTable").getRowCount());
            assertEquals(0, table(panel, "taskGoalsTable").getRowCount());
            assertFalse(PrivacyDisplayMode.toggle(project));
            panel.refresh();
            assertEquals(2, table(panel, "taskHistoryTable").getRowCount());
            b.setHiddenTask(true);
            assertSame(project.getWorkBoardData(), TaskHistory.record(project, project.getWorkBoardData(),
                b, "Field.name", "secret", "masked", Clock.systemUTC()));
            b.setHiddenTask(false);
            var historyBefore = project.getWorkBoardData().history();
            long revision = project.getMutationState().revision();
            assertThrows(IllegalStateException.class, () -> project.runModelCommand(mark -> {
                mark.run();
                project.getTaskModel().setFieldValue(Configuration.getFieldFromId("Field.name"),
                    rowA, this, "failed", null, NodeModel.NORMAL);
                throw new IllegalStateException("forced failure");
            }, Boolean.TRUE::equals, changed -> true));
            assertEquals("changed", a.getName());
            assertEquals(historyBefore, project.getWorkBoardData().history());
            assertEquals(revision, project.getMutationState().revision());
            try {
                project.getTaskModel().setFieldValue(Configuration.getFieldFromId("Field.percentComplete"),
                    rowB, this, "100%", null, NodeModel.NORMAL);
            } catch (Exception e) { throw new AssertionError(e); }
            assertEquals(100, TaskHistory.progress(project, project.getWorkBoardData().goals().getFirst()).percent());
            assertEquals(3, project.getWorkBoardData().history().size());
            assertTrue(board.undo());
            assertEquals(50, TaskHistory.progress(project, project.getWorkBoardData().goals().getFirst()).percent());
            assertEquals(3, project.getWorkBoardData().history().size());
        });
        // Actual MPO save/reopen, rather than only an encode/decode against the original model.
        var file = dir.resolve("history.mpo");
        var writer = new MpoFileImporter();
        writer.setProject(project); writer.setFileName(file.toString()); writer.exportFile();
        assertNotNull(writer.getCommittedNativeArchive());
        var reader = new MpoFileImporter();
        reader.setProjectFactory(ProjectFactory.getInstance()); reader.setFileName(file.toString()); reader.importFile();
        Project reloaded = opened.open(reader.getProject());
        var persisted = reloaded.findWorkBoardData();
        assertNotNull(persisted);
        assertEquals(3, persisted.history().size());
        assertEquals(project.getWorkBoardData().history().stream().map(WorkBoardData.HistoryEntry::id).toList(),
            persisted.history().stream().map(WorkBoardData.HistoryEntry::id).toList());
        assertEquals(new TaskHistory.Progress(1, 2), TaskHistory.progress(reloaded, persisted.goals().getFirst()));
        assertTrue(persisted.history().stream().allMatch(e -> TaskHistory.eligible(reloaded).containsKey(e.taskId())));
    }
}
