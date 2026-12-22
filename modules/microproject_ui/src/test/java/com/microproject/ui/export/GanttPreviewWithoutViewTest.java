/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.print.PrintDocumentFactory;
import com.microproject.ui.view.model.cache.NodeModelCacheFactory;
import com.microproject.undo.DataFactoryUndoController;

class GanttPreviewWithoutViewTest {
    // A document frame without a Swing peer or a hosted Gantt workspace.
    private static class UnopenedFrame extends DocumentFrame {
        Project testProject;
        com.microproject.ui.view.model.cache.ReferenceNodeModelCache reference;
        UnopenedFrame() { super(null, null, "unused"); }
        @Override public Project getProject() { return testProject; }
        @Override public com.microproject.ui.view.model.cache.ReferenceNodeModelCache getReferenceCache(boolean task) {
            assertTrue(task);
            return reference;
        }
    }

    private static UnopenedFrame frame(String name) throws Exception {
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool(name, undo), undo);
        project.initialize(false, false);
        project.createScriptedTask().setName(name);
        project.recalculate();
        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        var frame = (UnopenedFrame) ((sun.misc.Unsafe) field.get(null)).allocateInstance(UnopenedFrame.class);
        frame.testProject = project;
        frame.reference = NodeModelCacheFactory.createTaskNodeModelCache(project, project.getTaskModel());
        return frame;
    }

    @Test
    void closingAnOwnerDoesNotReleaseItsQueuedPdf(@TempDir Path folder) throws Exception {
        var frame = frame("Still bound while writing");
        var document = PrintDocumentFactory.getInstance().createGanttPreview(frame, null, null);
        var cache = document.getRenderer().getParams().getCache();
        final var admittedJob = new java.util.concurrent.atomic.AtomicReference<com.microproject.job.Job>();
        var queue = new com.microproject.job.JobQueue("controlled PDF admission", false) {
            @Override public boolean trySchedule(com.microproject.job.Job job) {
                admittedJob.set(job);
                return true;
            }
        };
        var job = new com.microproject.job.Job(queue, "PDF", "PDF", false, null);
        Path target = folder.resolve("after-close.pdf");
        job.addRunnable(new com.microproject.job.JobRunnable("write", 1) {
            @Override public Object run() throws Exception {
                new PageablePdfWriter().write(document, target.toFile(), ignored -> { });
                return null;
            }
        });
        var done = new java.util.concurrent.CountDownLatch(1);
        try {
            document.scheduleRetainedOutput(job, queue);
            document.cleanUp();
            assertTrue(java.util.Arrays.asList(cache.getNodeModelListeners()).contains(cache), "queued job must retain its projection");
            admittedJob.get().addCompletionRunnable(done::countDown);
            admittedJob.get().execute();
            assertTrue(done.await(15, java.util.concurrent.TimeUnit.SECONDS), "queued PDF did not finish");
            try (var reader = new PdfReader(Files.readAllBytes(target))) {
                assertTrue(new PdfTextExtractor(reader).getTextFromPage(1).contains("Still bound while writing"));
            }
            document.cleanUp();
            javax.swing.SwingUtilities.invokeAndWait(() -> { }); // wait for the worker's EDT release
            assertFalse(java.util.Arrays.asList(cache.getNodeModelListeners()).contains(cache), "last job did not detach the cache");
        } finally {
            queue.cancel();
            document.cleanUp();
            frame.reference.close();
        }
    }

    @Test
    void previewsUseTheirOwnProjectWithoutOpeningGantt(@TempDir Path folder) throws Exception {
        var first = frame("Alpha preview task");
        var second = frame("Beta preview task");
        try {
            for (var frame : new UnopenedFrame[]{first, second}) {
                assertNull(frame.getGanttViewIfInitialized());
                var document = PrintDocumentFactory.getInstance().createGanttPreview(frame, null, null);
                try {
                    assertNull(frame.getGanttViewIfInitialized());
                    var output = folder.resolve(frame == first ? "alpha.pdf" : "beta.pdf");
                    new PageablePdfWriter().write(document, output.toFile(), ignored -> { });
                    try (var reader = new PdfReader(Files.readAllBytes(output))) {
                        var extractor = new PdfTextExtractor(reader);
                        var text = new StringBuilder();
                        for (int i = 1; i <= reader.getNumberOfPages(); i++) text.append(extractor.getTextFromPage(i));
                        assertTrue(text.toString().contains(frame == first ? "Alpha preview task" : "Beta preview task"));
                        assertFalse(text.toString().contains(frame == first ? "Beta preview task" : "Alpha preview task"));
                        assertTrue(text.toString().contains("0%"), "Gantt progress label must be painted");
                    }
                } finally { document.cleanUp(); }
            }
        } finally {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                first.reference.close();
                second.reference.close();
            });
        }
    }
}
