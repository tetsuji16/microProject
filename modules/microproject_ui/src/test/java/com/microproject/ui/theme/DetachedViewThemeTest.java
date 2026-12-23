/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.theme;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.views.MainView;

/** A view that was not shown during a theme switch takes the new theme when it is shown again (#2990). */
class DetachedViewThemeTest {
	private boolean originalDark;

	@BeforeEach
	void setUp() {
		FlatLafSupport.initialize();
		originalDark = ThemeManager.isDark();
		ThemeManager.applyTheme(true);
	}

	@AfterEach
	void restore() {
		ThemeManager.applyTheme(originalDark);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aViewShownAgainInTheMainViewHasTheNewTheme(boolean top) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MainView host = new MainView();
			View view = new View();
			show(host, view, top);
			if (top) host.removeTop(); else host.removeBottom();
			ThemeManager.applyTheme(false);
			show(host, view, top);
			assertThemed(view);
		});
	}

	@Test
	void anUnchangedThemeDoesNotRefreshTheView() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			View view = new View();
			ThemeManager.refreshReattachedView(view);
			int updates = view.updates;
			ThemeManager.refreshReattachedView(view);
			assertEquals(updates, view.updates);
			// there and back again: the view still has the current theme
			ThemeManager.applyTheme(false);
			ThemeManager.applyTheme(true);
			ThemeManager.refreshReattachedView(view);
			assertEquals(updates, view.updates);
			assertThemed(view);
		});
	}

	@Test
	void aBoundListenerRunsWhenItsComponentReturnsAfterASwitch() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JPanel host = new JPanel();
			host.addNotify();
			JLabel label = new JLabel();
			int[] calls = { 0 };
			ThemeManager.bindToComponent(label, () -> calls[0]++);
			host.add(label);
			assertEquals(0, calls[0]);
			host.remove(label);
			ThemeManager.applyTheme(false);
			assertEquals(0, calls[0]);
			host.add(label);
			assertEquals(1, calls[0]);
			host.remove(label);
			host.add(label);
			assertEquals(1, calls[0]);
			host.remove(label);
			host.removeNotify();
		});
	}

	private static void show(MainView host, Component view, boolean top) {
		if (top) host.setTop(view); else host.setBottom(view);
	}

	private static void assertThemed(View view) {
		assertEquals(FlatUiSupport.dataSurfaceBackground(), view.getBackground());
		assertEquals(new JTree().getBackground(), view.tree.getBackground());
	}

	private static final class View extends JPanel {
		private static final long serialVersionUID = 1L;
		private int updates;
		private final JComponent tree = new JTree();
		private final Color initial = FlatUiSupport.dataSurfaceBackground();

		private View() {
			super(new BorderLayout());
			setBackground(new Color(initial.getRGB())); // a plain color, which a UI update alone would keep
			add(tree);
		}

		@Override
		public void updateUI() {
			super.updateUI();
			updates++;
		}
	}
}
