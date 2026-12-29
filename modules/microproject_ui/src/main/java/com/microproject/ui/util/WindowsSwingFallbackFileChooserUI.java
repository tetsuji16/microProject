/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.util;

import java.io.File;

import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileSystemView;
import javax.swing.filechooser.FileView;
import javax.swing.plaf.ComponentUI;
import com.formdev.flatlaf.ui.FlatFileChooserUI;

/**
 * Windows Swing fallback for the ordinary filesystem when native dialogs are
 * unavailable or explicitly disabled. FlatLaf's file-view proxy otherwise
 * loads a shell icon synchronously on the EDT the first time it is painted.
 * The fallback uses the themed Swing icons rather than running Explorer COM
 * work during rendering. Native SystemFileChooser dialogs do not use this UI.
 */
public final class WindowsSwingFallbackFileChooserUI extends FlatFileChooserUI {
    private final BasicFileView filesystemView = new BasicFileView();

    public WindowsSwingFallbackFileChooserUI(JFileChooser chooser) {
        super(chooser);
    }

    public static ComponentUI createUI(JComponent component) {
        return new WindowsSwingFallbackFileChooserUI((JFileChooser) component);
    }

    @Override public void installUI(JComponent component) {
        // The JDK Swing file pane honors this chooser-local flag. Use standard
        // file columns rather than asking the Windows shell for native columns
        // and compareIDsByColumn while the EDT sorts a visible listing.
        component.putClientProperty("FileChooser.useShellFolder", Boolean.FALSE);
        super.installUI(component);
    }

    @Override public FileView getFileView(JFileChooser chooser) {
        return filesystemView;
    }

    @Override public void clearIconCache() {
        filesystemView.clearIconCache();
        super.clearIconCache();
    }

    @Override protected FlatShortcutsPanel createShortcutsPanel(JFileChooser chooser) {
        return new FlatShortcutsPanel(chooser) {
            @Override protected Icon getIcon(FileSystemView view, File file) {
                return filesystemView.getIcon(file);
            }
        };
    }
}
