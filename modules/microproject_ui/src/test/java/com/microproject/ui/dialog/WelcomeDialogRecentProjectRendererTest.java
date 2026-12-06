/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.application.RecentProjectStore;
import com.microproject.ui.theme.MicroProjectTheme;
import com.microproject.ui.util.FlatUiSupport;

class WelcomeDialogRecentProjectRendererTest {
	@Test void rendersTheRecentProjectNameInsteadOfAnEmptyCell() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			RecentProjectStore.Entry entry = new RecentProjectStore.Entry(Path.of("C:/projects/roadmap.pod"), 0L, false, true);
			DefaultListCellRenderer renderer = WelcomeDialog.recentProjectRenderer();
			JLabel label = (JLabel) renderer.getListCellRendererComponent(new JList<>(), entry, 0, true, true);

			assertTrue(label.getText().contains("roadmap.pod"));
			assertTrue(label.getText().contains("projects"));
		});
	}

	@Test void folderLineUsesTheThemeDimColorInDarkAndLightMode() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			// Load WelcomeDialog first: its static initialization may install a theme.
			DefaultListCellRenderer renderer = WelcomeDialog.recentProjectRenderer();
			boolean wasDark = FlatUiSupport.isDarkTheme();
			try {
				for (boolean dark : new boolean[] { true, false }) {
					if (dark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
					java.awt.Color dim = MicroProjectTheme.tokens().disabledForeground();
					String hex = String.format("#%02X%02X%02X", dim.getRed(), dim.getGreen(), dim.getBlue());
					RecentProjectStore.Entry entry = new RecentProjectStore.Entry(Path.of("C:/projects/roadmap.pod"), 0L, false, true);
					JLabel label = (JLabel) renderer
						.getListCellRendererComponent(new JList<>(), entry, 0, dark, false);

					assertFalse(label.getText().contains("6e6e6e"), label.getText());
					assertTrue(label.getText().contains("color:" + hex), hex + " dark=" + dark + " " + label.getText());
				}
			} finally {
				if (wasDark) MicroProjectTheme.installDark(); else MicroProjectTheme.installLight();
			}
		});
	}

	@Test void doesNotRenderTheLegacyMissingFileDecoration() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			RecentProjectStore.Entry entry = new RecentProjectStore.Entry(Path.of("C:/projects/missing.pod"), 0L, false, false);
			DefaultListCellRenderer renderer = WelcomeDialog.recentProjectRenderer();
			JLabel label = (JLabel) renderer.getListCellRendererComponent(new JList<>(), entry, 0, false, false);

			// The filename itself is "missing.pod"; check for the legacy decoration
			// as a distinct suffix rather than rejecting that legitimate filename.
			String marker = UsabilityStrings.text("welcome.missing");
			assertFalse(label.getText().contains("(" + marker + ")"));
			assertFalse(label.getText().contains("（" + marker + "）"));
			assertTrue(label.getText().contains("missing.pod"));
		});
	}
}
