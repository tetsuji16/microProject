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
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.function.Supplier;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

/**
 * The customization pages sit in a scroll pane of the preferences dialog. A page that keeps its preferred
 * width in a narrow window pushes its right-hand column (the Up/Down buttons and the action row) out of view,
 * which is what users saw as an insufficient window width at 125% and 150% display scaling.
 */
class CustomizePageWidthTest {
	/** The page area of a preferences dialog on a 1024x720 work area at 125% scaling, in logical pixels. */
	private static final int VIEWPORT_WIDTH = 600;
	private static final int VIEWPORT_HEIGHT = 420;

	@Test
	void ribbonCustomizationPageKeepsEveryColumnInsideANarrowWindow() throws Exception {
		assertPageNarrows(RibbonCustomizationPanel::new, "ribbonCustomizeCommandsScroll",
			"ribbonCustomizeTreeScroll", "ribbonCustomizeAdd", "ribbonCustomizeRemove", "ribbonCustomizeUp",
			"ribbonCustomizeDown", "ribbonCustomizeNewTab", "ribbonCustomizeNewGroup",
			"ribbonCustomizeRename", "ribbonCustomizeReset");
	}

	@Test
	void quickAccessPageKeepsEveryColumnInsideANarrowWindow() throws Exception {
		assertPageNarrows(QuickAccessCustomizationPanel::new, "quickAccessAvailableScroll",
			"quickAccessChosenScroll", "quickAccessAdd", "quickAccessRemove", "quickAccessUp",
			"quickAccessDown", "quickAccessReset");
	}

	private static void assertPageNarrows(Supplier<CustomizeSupport.Page> create, String... requiredControls) throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			CustomizeSupport.Page page = create.get();
			assertTrue(page.getScrollableTracksViewportWidth(),
				"the page must take the width of its scroll pane instead of its preferred width");
			// Always verify the actual 600px launch viewport. Where a language's natural
			// labels make the page narrower, also force a narrower-than-preferred viewport
			// so the scrolling contract is tested instead of failing the fixture precondition.
			int preferred = page.getPreferredSize().width;
			int narrow = Math.min(VIEWPORT_WIDTH, preferred - 16);
			assertTrue(narrow > 0 && narrow < preferred, "the narrow viewport must exercise actual shrinking");
			assertControlsInside(page, VIEWPORT_WIDTH, requiredControls);
			if (narrow != VIEWPORT_WIDTH) {
				assertControlsInside(page, narrow, requiredControls);
			}
		});
	}

	private static void assertControlsInside(CustomizeSupport.Page page, int width, String... requiredControls) {
		page.setSize(width, VIEWPORT_HEIGHT);
		layoutTree(page);
		for (String name : requiredControls) {
			JComponent control = (JComponent) find(page, name);
			assertNotNull(control, name + " must exist on the page");
			Rectangle bounds = control.getBounds();
			assertTrue(control.isVisible() && bounds.width > 0 && bounds.height > 0,
				name + " must have nonzero visible bounds " + bounds);
			if (control instanceof javax.swing.JButton button) {
				assertTrue(button.getWidth() >= button.getPreferredSize().width,
					name + " must not clip its localized label");
			}
			for (Component current = control; current != page; current = current.getParent()) {
				Container parent = current.getParent();
				Rectangle area = current.getBounds();
				assertTrue(current.isVisible() && area.x >= 0 && area.y >= 0
					&& area.x + area.width <= parent.getWidth() && area.y + area.height <= parent.getHeight(),
					name + " must fit in its visible parent: " + area + " in " + parent.getSize());
			}
			Point origin = SwingUtilities.convertPoint(control.getParent(), bounds.getLocation(), page);
			assertTrue(origin.x >= 0 && origin.x + bounds.width <= width,
				name + " must stay inside the page width " + width + " but is at " + origin + " size " + bounds.width);
		}
	}

	/** A direct Container.doLayout() does not lay out its nested button rows. */
	private static void layoutTree(Container container) {
		container.doLayout();
		for (Component child : container.getComponents())
			if (child instanceof Container nested) layoutTree(nested);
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
