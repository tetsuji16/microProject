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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Component;
import java.awt.Container;

import javax.swing.JButton;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.microproject.ui.testsupport.HeadlessDialogPanels;
import com.microproject.ui.util.FlatUiSupport;

/** The bottom buttons of the small dialogs. */
class DependencyDialogLayoutTest {
	@Test
	void everyBottomButtonHasTheSameHeightAndTheDialogButtonWidth() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			ButtonPanel panel = new ButtonPanel();
			JButton remove = new JButton("削除");
			JButton ok = new JButton("OK");
			FlatUiSupport.styleDialogButton(ok, true);
			var accent = ok.getBackground();
			for (JButton button : new JButton[] { remove, ok, new JButton("キャンセル") }) panel.addButton(button);
			layout(panel);
			for (Component button : panel.getComponents()) {
				assertEquals(ok.getHeight(), button.getHeight());
				assertEquals(ok.getY(), button.getY());
				assertTrue(button.getWidth() >= 92, "width " + button.getWidth());
			}
			assertEquals(accent, ok.getBackground(), "the primary button keeps its color");
		});
	}

	@Test
	void licenseOffersOnlyClose() {
		var dialog = HeadlessDialogPanels.allocate(LicenseDialog.class);
		assertTrue(dialog.hasCloseButton());
		assertFalse(dialog.hasOkAndCancelButtons());
	}

	private static void layout(Container container) {
		container.setSize(container.getPreferredSize());
		container.doLayout();
	}
}
