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
package com.microproject.ui.frame;

import static com.microproject.ui.menu.MenuActionConstants.ACTION_RESOURCES;
import static com.microproject.ui.menu.MenuActionConstants.ACTION_TASK_FORM;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.Test;

/** Issue #2927: a jump that cannot select its row brings the views behind the dialog back. */
class CapturedViewsTest {
	@Test
	void restoresTheTopViewBottomPaneAndSelection() throws Exception {
		try (HeadlessDocumentFixture fixture = new HeadlessDocumentFixture("First", "Second")) {
			fixture.select(fixture.task(1));
			HeadlessDocumentFixture.onEdt(() -> {
				var frame = fixture.frame;
				frame.activateView(ACTION_TASK_FORM);
				var top = frame.getActiveTopView();
				var topId = frame.getTopViewId();
				var bottom = frame.getActiveBottomView();
				int[] rows = frame.getTopSpreadSheet().getSelectedRows();
				Runnable restore = frame.captureViews();

				frame.activateResourceView();
				restore.run();

				assertSame(top, frame.getActiveTopView());
				assertEquals(topId, frame.getTopViewId());
				assertSame(bottom, frame.getActiveBottomView());
				assertArrayEquals(rows, frame.getTopSpreadSheet().getSelectedRows());

				frame.deactivateBottomView();
				frame.activateResourceView();
				restore = frame.captureViews();
				frame.activateTaskSheetView();
				restore.run();

				assertEquals(ACTION_RESOURCES, frame.getTopViewId());
				assertSame(frame.getResourceView(), frame.getActiveTopView());
				assertNull(frame.getActiveBottomView());
			});
		}
	}
}
