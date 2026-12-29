/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.EventQueue;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.Icon;
import javax.swing.JFileChooser;
import javax.swing.UIManager;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.filechooser.FileSystemView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;
import com.formdev.flatlaf.FlatLightLaf;

/** Deterministic actual Swing file-view painting, with a counted shell-icon service. */
@Isolated("app-wide look and feel")
class WindowsSwingFallbackFileViewTest {
    @Test void fallbackPaintDoesNotCallShellIconServiceAndKeepsFilesystemSelection(@TempDir Path dir) throws Exception {
        Path child = Files.createDirectory(dir.resolve("child"));
        Path file = Files.writeString(child.resolve("example.mpo"), "test");
        EventQueue.invokeAndWait(() -> {
            var oldLaf = UIManager.getLookAndFeel();
            try {
                assertTrue(FlatLightLaf.setup());
                NativeFileDialogs.installWindowsSwingFallbackUi();
                UIManager.getLookAndFeelDefaults().put("FileChooser.shortcuts.filesFunction",
                    (java.util.function.Function<File[], File[]>) files -> new File[]{dir.toFile(), child.toFile()});
                var shell = new CountedFileSystemView(dir.toFile());
                var chooser = new JFileChooser(dir.toFile(), shell);
                chooser.setFileFilter(new FileNameExtensionFilter("MicroProject", "mpo"));
                var shortcut = shortcutFor(chooser, child.toString());
                assertNotNull(shortcut, "actual FlatLaf places button");
                assertNotNull(shortcut.getIcon());
                shortcut.doClick();
                assertEquals(realPath(child), realPath(chooser.getCurrentDirectory().toPath()),
                    "the actual shortcut navigates");
                chooser.setSelectedFile(file.toFile());
                assertEquals(realPath(child), realPath(chooser.getCurrentDirectory().toPath()));
                assertEquals(realPath(file), realPath(chooser.getSelectedFile().toPath()));
                assertTrue(chooser.getFileFilter().accept(file.toFile()));
                assertFalse(chooser.getFileFilter().accept(child.resolve("other.txt").toFile()));
                int beforePaint = shell.iconQueries.get();
                var image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
                var graphics = image.createGraphics();
                try {
                    Icon fileIcon = chooser.getIcon(file.toFile());
                    Icon dirIcon = chooser.getIcon(child.toFile());
                    assertNotNull(fileIcon);
                    assertNotNull(dirIcon);
                    fileIcon.paintIcon(chooser, graphics, 0, 0);
                    dirIcon.paintIcon(chooser, graphics, 20, 0);
                } finally { graphics.dispose(); }
                assertTrue(painted(image, 0, 0, 16, 16), "file icon is visible");
                assertTrue(painted(image, 20, 0, 16, 16), "directory icon is visible");
                var shortcutImage = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
                var shortcutGraphics = shortcutImage.createGraphics();
                try { shortcut.getIcon().paintIcon(shortcut, shortcutGraphics, 0, 0); }
                finally { shortcutGraphics.dispose(); }
                assertTrue(painted(shortcutImage, 0, 0, 64, 64), "shortcut icon is visible");
                assertAll(() -> assertEquals(beforePaint, shell.iconQueries.get(),
                    "painting ordinary folder/file icons must not synchronously call the shell"),
                    () -> assertEquals(0, beforePaint, "shortcut installation must not call shell icons"),
                    () -> assertEquals(Boolean.FALSE, chooser.getClientProperty("FileChooser.useShellFolder"),
                        "use ordinary filesystem columns and sorting"));
                // The existing Swing component action map remains installed. This
                // is a headless action invocation, not a physical Windows key test.
                var commands = new java.util.ArrayList<String>();
                chooser.addActionListener(event -> commands.add(event.getActionCommand()));
                chooser.setDialogType(JFileChooser.SAVE_DIALOG);
                File suggestedSave = child.resolve("output.mpo").toFile();
                chooser.setSelectedFile(suggestedSave);
                chooser.approveSelection();
                assertEquals(suggestedSave, chooser.getSelectedFile());
                Object cancelKey = chooser.getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                    .get(javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0));
                assertNotNull(cancelKey);
                var cancel = chooser.getActionMap().get(cancelKey);
                assertNotNull(cancel);
                cancel.actionPerformed(new java.awt.event.ActionEvent(chooser, 0, cancelKey.toString()));
                assertEquals(java.util.List.of(JFileChooser.APPROVE_SELECTION, JFileChooser.CANCEL_SELECTION), commands);

            } finally {
                try { UIManager.setLookAndFeel(oldLaf); }
                catch (Exception failure) { throw new AssertionError(failure); }
            }
        });
    }

    private static boolean painted(BufferedImage image, int x, int y, int width, int height) {
        for (int row = y; row < y + height; row++)
            for (int col = x; col < x + width; col++)
                if ((image.getRGB(col, row) >>> 24) != 0) return true;
        return false;
    }

    private static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static javax.swing.JToggleButton shortcutFor(java.awt.Component root, String path) {
        if (root instanceof javax.swing.JToggleButton button && path.equals(button.getToolTipText())) return button;
        if (root instanceof java.awt.Container container)
            for (java.awt.Component child : container.getComponents()) {
                var found = shortcutFor(child, path);
                if (found != null) return found;
            }
        return null;
    }

    private static final class CountedFileSystemView extends FileSystemView {
        final AtomicInteger iconQueries = new AtomicInteger();
        private final File home;
        CountedFileSystemView(File home) { this.home = home; }
        @Override public File createNewFolder(File parent) { throw new UnsupportedOperationException(); }
        @Override public File getHomeDirectory() { return home; }
        @Override public File getDefaultDirectory() { return home; }
        @Override public Icon getSystemIcon(File file) {
            assertTrue(EventQueue.isDispatchThread(), "actual file-view route uses EDT");
            iconQueries.incrementAndGet();
            return UIManager.getIcon(file.isDirectory() ? "FileView.directoryIcon" : "FileView.fileIcon");
        }
        @Override public Icon getSystemIcon(File file, int width, int height) { return getSystemIcon(file); }
    }
}
