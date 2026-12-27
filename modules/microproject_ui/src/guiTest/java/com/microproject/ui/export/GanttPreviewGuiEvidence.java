/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.export;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Component;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.JFileChooser;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.print.PrintPreviewFrame;

public final class GanttPreviewGuiEvidence {
    private GanttPreviewGuiEvidence() { }

    /** Exercise the production preview action and job via the real Swing save chooser, not a test writer. */
    public static void cancelThenSave(Robot robot, PrintPreviewFrame preview, Path folder,
            String first, String last, String hidden, String foreign) throws Exception {
        String key = "flatlaf.useSystemFileChooser";
        String previous = System.getProperty(key);
        System.setProperty(key, "false");  // use the cross-platform chooser, not a native-chooser claim
        try {
            for (boolean cancel : new boolean[] {true, false}) {
                Path target = folder.resolve(cancel ? "cancelled.pdf" : "report-gantt.pdf");
                String[] pages = choose(robot, preview, target, cancel);
                if (!cancel) {
                    assertTrue(pages.length >= 2, "expected multiple PDF pages");
                    int firstPage = -1, lastPage = -1;
                    for (int i = 0; i < pages.length; i++) {
                        if (pages[i].contains(first) && firstPage < 0) firstPage = i;
                        if (pages[i].contains(last)) lastPage = i;
                        assertFalse(pages[i].contains(hidden), "filtered task leaked into the PDF");
                        assertFalse(pages[i].contains(foreign), "another document leaked into the PDF");
                    }
                    assertTrue(firstPage >= 0 && lastPage > firstPage, "first and last visible rows must survive pagination in order");
                    assertTrue(String.join("\n", pages).contains("50%"), "Gantt progress label missing from saved PDF");
                    assertFalse(Files.exists(folder.resolve("cancelled.pdf")), "Cancel queued a delayed export");
                }
            }
        } finally {
            if (previous == null) System.clearProperty(key); else System.setProperty(key, previous);
        }
    }

    public static String saveOnce(Robot robot, PrintPreviewFrame preview, Path target) throws Exception {
        return saveOnce(robot, preview, target, null);
    }

    /** Also checks the product-suggested PDF filename before choosing the test target. */
    public static String saveOnce(Robot robot, PrintPreviewFrame preview, Path target, String expectedSuggestedName) throws Exception {
        String key = "flatlaf.useSystemFileChooser";
        String previous = System.getProperty(key);
        System.setProperty(key, "false");
        try {
            return String.join("\n", choose(robot, preview, target, false, () -> { }, expectedSuggestedName));
        } finally {
            if (previous == null) System.clearProperty(key); else System.setProperty(key, previous);
        }
    }

    /** Observe the real unregistration, not merely the thread from which close was requested. */
    public static final class PreviewReference extends com.microproject.ui.view.model.cache.ReferenceNodeModelCache {
        private volatile com.microproject.ui.view.model.cache.VisibleNodes watched;
        private final java.util.concurrent.atomic.AtomicInteger releases = new java.util.concurrent.atomic.AtomicInteger();
        private volatile boolean releasedOnEventThread;
        public PreviewReference(com.microproject.model.task.Project project) {
            super(project.getTaskModel(), project, com.microproject.ui.view.model.cache.NodeModelCache.TASK_TYPE
                | com.microproject.ui.view.model.cache.NodeModelCache.ASSIGNMENT_TYPE);
        }
        @Override public void unbindView(com.microproject.ui.view.model.cache.VisibleNodes nodes,
                com.microproject.ui.view.model.cache.VisibleDependencies dependencies) {
            if (nodes == watched) {
                releases.incrementAndGet();
                releasedOnEventThread = SwingUtilities.isEventDispatchThread();
            }
            super.unbindView(nodes, dependencies);
        }
    }

    /** Delay the actual job admitted by the physical Save until after its preview window has closed. */
    public static String saveThenCloseBeforeWriting(Robot robot, com.microproject.ui.print.GraphPageable page,
            PreviewReference ref, Path target) throws Exception {
        var preview = page.getPrintPreviewFrame();
        ref.watched = page.getRenderer().getParams().getCache().getVisibleNodes();
        var admitted = new AtomicReference<com.microproject.job.Job>();
        var terminal = new java.util.concurrent.CountDownLatch(1);
        var terminalOnEdt = new java.util.concurrent.atomic.AtomicBoolean(true);
        var factory = com.microproject.session.SessionFactory.getInstance();
        var previousQueue = factory.getJobQueue();
        var queue = new com.microproject.job.JobQueue("delayed PDF", false) {
            @Override public boolean trySchedule(com.microproject.job.Job job) {
                if (!"Image Export".equals(job.getName())) return previousQueue.trySchedule(job);
                return admitted.compareAndSet(null, job);
            }
        };
        String key = "flatlaf.useSystemFileChooser";
        String previous = System.getProperty(key);
        System.setProperty(key, "false");
        try {
            factory.setJobQueue(queue);
            String[] pages = choose(robot, preview, target, false, () -> {
                GuiAcceptanceSupport.await(() -> admitted.get() != null, "real PDF job was not admitted");
                SwingUtilities.invokeAndWait(preview::dispose);
                SwingUtilities.invokeAndWait(() -> { });
                assertFalse(preview.isDisplayable());
                assertEquals(0, ref.releases.get(), "closing the preview disposed a still-owned cache");
                assertFalse(Files.exists(target), "PDF was written before its admitted job ran");
                admitted.get().addCompletionRunnable(() -> {
                    terminalOnEdt.set(SwingUtilities.isEventDispatchThread());
                    terminal.countDown();
                });
                Thread.ofPlatform().daemon(true).name("delayed-gantt-pdf").start(admitted.get()::execute);
            });
            assertTrue(terminal.await(15, java.util.concurrent.TimeUnit.SECONDS), "PDF job never completed");
            assertFalse(terminalOnEdt.get(), "fixture must exercise background terminal callback");
            SwingUtilities.invokeAndWait(preview::dispose);
            page.cleanUp();
            SwingUtilities.invokeAndWait(() -> { }); // drain any deferred release
            assertEquals(1, ref.releases.get(), "repeated close must detach exactly once");
            assertTrue(ref.releasedOnEventThread, "off-EDT terminal modified the shared document cache");
            return String.join("\n", pages);
        } finally {
            factory.setJobQueue(previousQueue);
            queue.cancel();
            if (previous == null) System.clearProperty(key); else System.setProperty(key, previous);
        }
    }

    @FunctionalInterface private interface AfterApproval { void run() throws Exception; }

    private static String[] choose(Robot robot, PrintPreviewFrame preview, Path target, boolean cancel) throws Exception {
        return choose(robot, preview, target, cancel, () -> { });
    }

    private static String[] choose(Robot robot, PrintPreviewFrame preview, Path target, boolean cancel,
            AfterApproval afterApproval) throws Exception {
        return choose(robot, preview, target, cancel, afterApproval, null);
    }

    private static String[] choose(Robot robot, PrintPreviewFrame preview, Path target, boolean cancel,
            AfterApproval afterApproval, String expectedSuggestedName) throws Exception {
        assertFalse(Files.exists(target));
        var opener = new AtomicReference<AbstractButton>();
        SwingUtilities.invokeAndWait(() -> opener.set(UiComponentWalker.flatten(preview).stream()
            .filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
            .filter(b -> b.isShowing() && "PDF".equalsIgnoreCase(b.getToolTipText())).findFirst()
            .orElseThrow(() -> new AssertionError("preview PDF toolbar control missing"))));
        click(robot, opener.get());
        var chooser = new AtomicReference<JFileChooser>();
        GuiAcceptanceSupport.await(() -> {
            try {
                SwingUtilities.invokeAndWait(() -> chooser.set(java.util.Arrays.stream(Window.getWindows())
                    .filter(w -> w.isShowing())
                    .filter(w -> w.getOwner() == preview)
                    .flatMap(w -> UiComponentWalker.flatten(w).stream())
                    .filter(JFileChooser.class::isInstance).map(JFileChooser.class::cast)
                    .filter(c -> c.isShowing() && c.getDialogType() == JFileChooser.SAVE_DIALOG)
                    .findFirst().orElse(null)));
            } catch (Exception error) { throw new AssertionError(error); }
            return chooser.get() != null;
        }, "preview did not open its document-owned PDF chooser");
        SwingUtilities.invokeAndWait(() -> {
            if (expectedSuggestedName != null) {
                assertNotNull(chooser.get().getSelectedFile(), "PDF chooser has no suggested filename");
                org.junit.jupiter.api.Assertions.assertEquals(expectedSuggestedName, chooser.get().getSelectedFile().getName());
            }
            chooser.get().setSelectedFile(target.toFile());
        });
        var button = GuiAcceptanceSupport.findShowingButtonByText(chooser.get(),
            UIManager.getString(cancel ? "FileChooser.cancelButtonText" : "FileChooser.saveButtonText", chooser.get().getLocale()));
        click(robot, button);
        GuiAcceptanceSupport.await(() -> !chooser.get().isShowing(), "PDF chooser did not dismiss");
        if (cancel) {
            assertFalse(Files.exists(target), "Cancel created a file");
            assertTrue(preview.isShowing(), "Cancel dismissed the preview itself");
            return new String[0];
        } else {
            afterApproval.run();
            long deadline = System.nanoTime() + Duration.ofSeconds(35).toNanos();
            String[] pages = null;
            while (System.nanoTime() < deadline) {
                if (Files.isRegularFile(target)) {
                    try (var reader = new PdfReader(Files.readAllBytes(target))) {
                        var extractor = new PdfTextExtractor(reader);
                        pages = new String[reader.getNumberOfPages()];
                        for (int i = 0; i < pages.length; i++) pages[i] = extractor.getTextFromPage(i + 1);
                        break;
                    } catch (java.io.IOException incomplete) { pages = null; }
                }
                robot.delay(75);
            }
            assertNotNull(pages, "the export job did not complete a readable PDF");
            return pages;
        }
    }

    private static void click(Robot robot, Component target) throws Exception {
        var point = new AtomicReference<java.awt.Point>();
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(target.isShowing() && target.isEnabled(), "control is not operable");
            var p = target.getLocationOnScreen();
            p.translate(target.getWidth() / 2, target.getHeight() / 2);
            point.set(p);
        });
        robot.mouseMove(point.get().x, point.get().y);
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        robot.waitForIdle();
    }
}
