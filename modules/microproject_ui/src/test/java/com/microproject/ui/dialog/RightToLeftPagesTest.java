/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.util.Locale;

import javax.swing.JTree;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import com.microproject.ui.util.LocaleOrientation;

/** The customization pages of the preferences dialog mirror for right-to-left languages only (#3960). */
@ResourceLock(Resources.LOCALE)
class RightToLeftPagesTest {
	private final Locale previous = Locale.getDefault();

	@AfterEach
	void restoreLocale() {
		Locale.setDefault(previous);
	}

	@Test
	void customizeButtonsKeepTheirReadingOrder() throws Exception {
		for (String tag : new String[] { "ar-SA", "en-US", "ja-JP" }) {
			Locale.setDefault(Locale.forLanguageTag(tag));
			boolean rightToLeft = tag.startsWith("ar");
			SwingUtilities.invokeAndWait(() -> {
				var ribbon = laidOut(new RibbonCustomizationPanel());
				assertOrder(rightToLeft, ribbon, "ribbonCustomizeCommandsScroll", "ribbonCustomizeAdd",
					"ribbonCustomizeTreeScroll", "ribbonCustomizeUp");
				assertOrder(rightToLeft, ribbon, "ribbonCustomizeNewTab", "ribbonCustomizeNewGroup");
				var quickAccess = laidOut(new QuickAccessCustomizationPanel());
				assertOrder(rightToLeft, quickAccess, "quickAccessAvailableScroll", "quickAccessAdd",
					"quickAccessChosenScroll", "quickAccessUp");
			});
		}
	}

	@Test
	void theTabCheckBoxAnswersAClickAtTheStartOfItsRow() throws Exception {
		for (String tag : new String[] { "ar-SA", "en-US" }) {
			Locale.setDefault(Locale.forLanguageTag(tag));
			SwingUtilities.invokeAndWait(() -> {
				var page = laidOut(new RibbonCustomizationPanel());
				JTree tree = (JTree) find(page, "ribbonCustomizeTree");
				tree.setSize(300, tree.getPreferredSize().height);
				var row = tree.getRowBounds(1);
				boolean before = isHidden(page, tree);
				int x = tree.getComponentOrientation().isLeftToRight() ? row.x + 4 : row.x + row.width - 5;
				tree.dispatchEvent(new MouseEvent(tree, MouseEvent.MOUSE_CLICKED, 0L, 0, x, row.y + row.height / 2, 1,
					false, MouseEvent.BUTTON1));
				assertEquals(!before, isHidden(page, tree), tag);
			});
		}
	}

	private static boolean isHidden(RibbonCustomizationPanel page, JTree tree) {
		var component = tree.getCellRenderer().getTreeCellRendererComponent(tree,
			tree.getPathForRow(1).getLastPathComponent(), false, false, false, 1, false);
		return !((javax.swing.JCheckBox) component).isSelected();
	}

	private static <T extends Container> T laidOut(T page) {
		LocaleOrientation.follow(page);
		page.setSize(900, 500);
		layout(page);
		return page;
	}

	private static void layout(Container container) {
		container.doLayout();
		for (Component child : container.getComponents())
			if (child instanceof Container nested) layout(nested);
	}

	private static void assertOrder(boolean rightToLeft, Container page, String... namesInReadingOrder) {
		int previousX = rightToLeft ? Integer.MAX_VALUE : Integer.MIN_VALUE;
		for (String name : namesInReadingOrder) {
			Component control = find(page, name);
			int x = SwingUtilities.convertPoint(control.getParent(), control.getLocation(), page).x;
			assertTrue(rightToLeft ? x < previousX : x > previousX, name + " at " + x + " after " + previousX);
			previousX = x;
		}
	}

	private static Component find(Container root, String name) {
		for (Component child : root.getComponents()) {
			if (name.equals(child.getName())) return child;
			if (child instanceof Container container) {
				Component found = find(container, name);
				if (found != null) return found;
			}
		}
		return null;
	}
}
