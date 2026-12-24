/*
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
 */
package com.microproject.ui.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;
import java.awt.Insets;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.menu.MenuActionMapSupport;
import com.microproject.ui.menu.MenuManager;

/** The title bar clusters stay at their edges at every window width (#3128). */
class OfficeChromeHeaderAlignmentTest {
	@Test
	void clustersStayAtTheEdgesWhenTheSearchBoxIsHidden() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			MenuManager menus = MenuManager.getInstance(MenuActionMapSupport.noopActionMap());
			JComponent header = new OfficeChromePanel(menus, new JPanel(), () -> { }, AutoSaveControl.DISABLED)
				.getHeaderComponent();
			boolean shown = false;
			boolean hidden = false;
			// Back to a wide window at the end: the left cluster must give the spare width back.
			for (int width : new int[] { 1600, 1000, 800, 700, 600, 500, 1600 }) {
				header.setSize(width, header.getPreferredSize().height);
				layOut(header);
				Container content = (Container) header.getComponent(0);
				Insets insets = content.getInsets();
				Component left = content.getComponent(0);
				Component search = content.getComponent(1);
				Component right = content.getComponent(2);
				shown |= search.isVisible();
				hidden |= !search.isVisible();
				assertEquals(insets.left, left.getX(), "left cluster at width " + width);
				assertEquals(content.getWidth() - insets.right, right.getX() + right.getWidth(),
					"right cluster at width " + width);
				assertTrue(left.getX() + left.getWidth() <= right.getX(), "clusters overlap at width " + width);
			}
			assertTrue(shown && hidden, "the widths must cover both a visible and a hidden search box");
		});
	}

	private static void layOut(Container container) {
		container.doLayout();
		for (Component child : container.getComponents())
			if (child instanceof Container nested)
				layOut(nested);
	}
}
