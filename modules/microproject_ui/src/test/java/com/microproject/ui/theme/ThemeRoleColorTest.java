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
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRootPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JToolBar;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.util.FlatUiSupport;
import com.microproject.ui.view.spreadsheet.common.CommonTable;

/** A component keeps the role of its colors, so it has the current theme wherever it is (#2995). */
class ThemeRoleColorTest {
	private boolean originalDark;

	@BeforeEach
	void setUp() {
		FlatLafSupport.initialize();
		originalDark = ThemeManager.isDark();
	}

	@AfterEach
	void restore() {
		ThemeManager.applyTheme(originalDark);
	}

	@Test
	void componentsOutsideEveryWindowFollowTheTheme() throws Exception {
		ThemeManager.applyTheme(false);
		SwingUtilities.invokeAndWait(() -> {
			List<JComponent> kept = styledComponents();
			List<String> light = colors(kept);
			ThemeManager.applyTheme(true);
			kept.forEach(SwingUtilities::updateComponentTreeUI); // as a view or popup does when it is shown again
			List<String> dark = colors(kept);
			assertEquals(colors(styledComponents()), dark, "every color and border must be the one of a new component");
			for (int i = 0; i < light.size(); i++)
				assertNotEquals(light.get(i), dark.get(i), "component " + i + " kept the light theme");
			ThemeManager.applyTheme(false);
			kept.forEach(SwingUtilities::updateComponentTreeUI);
			assertEquals(light, colors(kept), "the round trip must restore the light theme");
		});
	}

	@Test
	void aCachedPopupHasTheNewThemeWhenItIsShownAgain() throws Exception {
		ThemeManager.applyTheme(false);
		SwingUtilities.invokeAndWait(() -> {
			JPopupMenu popup = new JPopupMenu();
			JLabel title = new JLabel("title");
			title.setForeground(ThemeColor.of(FlatUiSupport::accentColor));
			popup.add(title);
			popup.add("command");
			ThemeManager.applyTheme(true);
			ThemeManager.refreshComponentOutsideWindowTree(popup);
			JPopupMenu fresh = new JPopupMenu();
			assertEquals(fresh.getBackground(), popup.getBackground());
			assertEquals(fresh.add("command").getForeground(), popup.getComponent(1).getForeground());
			assertEquals(FlatUiSupport.accentColor().getRGB(), title.getForeground().getRGB());
		});
	}

	@Test
	void aThemeSwitchKeepsTheGridlinesOfATable() throws Exception {
		ThemeManager.applyTheme(false);
		SwingUtilities.invokeAndWait(() -> {
			CommonTable table = new CommonTable();
			assertEquals(true, table.getShowHorizontalLines());
			table.setShowGrid(false);
			table.setGridColor(java.awt.Color.RED);
			ThemeManager.applyTheme(true);
			SwingUtilities.updateComponentTreeUI(table);
			assertEquals(false, table.getShowHorizontalLines());
			assertEquals(false, table.getShowVerticalLines());
			assertEquals(java.awt.Color.RED, table.getGridColor());
		});
	}

	@Test
	void aPanelKeepsTheHeaderLineAfterAThemeSwitch() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			JPanel panel = new JPanel();
			FlatUiSupport.applyTableHeaderStyle(panel);
			var insets = panel.getInsets();
			ThemeManager.applyTheme(!ThemeManager.isDark());
			SwingUtilities.updateComponentTreeUI(panel);
			assertEquals(insets, panel.getInsets());
			assertEquals(FlatUiSupport.tableHeaderBorder(), panel.getBorder());
		});
	}

	private static List<JComponent> styledComponents() {
		List<JComponent> components = new ArrayList<>();
		JButton primary = new JButton("primary");
		FlatUiSupport.styleDialogButton(primary, true);
		components.add(primary);
		JButton secondary = new JButton("secondary");
		FlatUiSupport.styleDialogButton(secondary, false);
		components.add(secondary);
		JPanel buttons = new JPanel();
		FlatUiSupport.styleButtonPanel(buttons);
		components.add(buttons);
		JPanel content = new JPanel();
		FlatUiSupport.styleDialogContent(content);
		components.add(content);
		JRootPane root = new JRootPane();
		FlatUiSupport.styleDialogRoot(root);
		components.add(root);
		JTable table = new JTable(2, 2);
		FlatUiSupport.applySpreadsheetTableStyle(table);
		components.add(table);
		JList<String> list = new JList<>();
		FlatUiSupport.styleDialogComponents(list);
		components.add(list);
		JTabbedPane tabs = new JTabbedPane();
		FlatUiSupport.styleTabbedPane(tabs);
		components.add(tabs);
		JToolBar toolBar = new JToolBar();
		FlatUiSupport.styleToolBar(toolBar);
		components.add(toolBar);
		JViewport viewport = new JViewport();
		FlatUiSupport.applyViewportSurface(viewport);
		components.add(viewport);
		JLabel header = new JLabel();
		FlatUiSupport.applyTableHeaderCellStyle(header, false, true);
		components.add(header);
		return components;
	}

	private static List<String> colors(List<JComponent> components) {
		return components.stream().map(ThemeRoleColorTest::colors).toList();
	}

	private static String colors(JComponent component) {
		StringBuilder text = new StringBuilder(component.getClass().getSimpleName());
		text.append(String.format(" %08x %08x", component.getBackground().getRGB(), component.getForeground().getRGB()));
		if (component instanceof JTable table)
			text.append(String.format(" %08x %08x %08x", table.getSelectionBackground().getRGB(),
				table.getSelectionForeground().getRGB(), table.getGridColor().getRGB()));
		if (component instanceof JList<?> list)
			text.append(String.format(" %08x %08x", list.getSelectionBackground().getRGB(), list.getSelectionForeground().getRGB()));
		// Only borders that microProject colors itself; a look and feel border is replaced with its UI.
		if (component.getBorder() != null && !(component.getBorder() instanceof javax.swing.plaf.UIResource)) {
			BufferedImage image = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
			var graphics = image.createGraphics();
			component.getBorder().paintBorder(component, graphics, 0, 0, 40, 20);
			graphics.dispose();
			text.append(String.format(" %08x %08x", image.getRGB(20, 0), image.getRGB(20, 19)));
		}
		return text.toString();
	}
}
