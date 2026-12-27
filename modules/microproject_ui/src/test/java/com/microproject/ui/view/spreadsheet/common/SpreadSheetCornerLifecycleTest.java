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
package com.microproject.ui.view.spreadsheet.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseEvent;
import java.util.ArrayList;

import javax.swing.SwingUtilities;
import javax.swing.DefaultListSelectionModel;
import javax.swing.event.ListSelectionEvent;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.spreadsheet.SpreadSheet;

class SpreadSheetCornerLifecycleTest {
	@Test
	void cornerDispatchesOnePopupPerGestureAndOnlySelectsOnOrdinaryLeftPress() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			var corner = new GradientCorner();
			var actions = new ArrayList<String>();
			corner.installCornerMouseActions(e -> actions.add("popup"), () -> actions.add("select"));
			click(corner, MouseEvent.BUTTON1, true, false);
			click(corner, MouseEvent.BUTTON3, false, true);
			click(corner, MouseEvent.BUTTON3, true, true);
			click(corner, MouseEvent.BUTTON1, false, false);
			assertEquals(java.util.List.of("popup", "popup", "popup", "select"), actions);
		});
	}

	private static void click(GradientCorner corner, int button, boolean press, boolean release) {
		corner.dispatchEvent(new MouseEvent(corner, MouseEvent.MOUSE_PRESSED, 0, 0, 1, 1, 1, press, button));
		corner.dispatchEvent(new MouseEvent(corner, MouseEvent.MOUSE_RELEASED, 0, 0, 1, 1, 1, release, button));
	}

	@Test
	void cleanupRemovesCornerFromBothSelectionModels() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			TestSpreadSheet sheet = new TestSpreadSheet();
			CountingCorner corner = new CountingCorner(sheet);
			sheet.installCorner(corner);

			var rowSelection = sheet.getRowHeader().getSelectionModel();
			var columnSelection = sheet.getColumnModel().getSelectionModel();
			rowSelection.setSelectionInterval(0, 0);
			columnSelection.setSelectionInterval(0, 0);
			assertEquals(2, corner.getChangeCount());

			sheet.cleanUp();
			rowSelection.clearSelection();
			columnSelection.clearSelection();

			assertEquals(2, corner.getChangeCount());
			assertTrue(java.util.Arrays.stream(((DefaultListSelectionModel) rowSelection).getListSelectionListeners())
				.noneMatch(listener -> listener == corner));
			assertTrue(java.util.Arrays.stream(((DefaultListSelectionModel) columnSelection).getListSelectionListeners())
				.noneMatch(listener -> listener == corner));
		});
	}

	private static final class TestSpreadSheet extends SpreadSheet {
		private void installCorner(SpreadSheetCorner corner) {
			this.corner = corner;
		}
	}

	private static final class CountingCorner extends SpreadSheetCorner {
		private int changeCount;

		private CountingCorner(CommonSpreadSheet sheet) {
			super(sheet);
		}

		@Override
		public void valueChanged(ListSelectionEvent event) {
			changeCount++;
			super.valueChanged(event);
		}

		private int getChangeCount() {
			return changeCount;
		}
	}
}
