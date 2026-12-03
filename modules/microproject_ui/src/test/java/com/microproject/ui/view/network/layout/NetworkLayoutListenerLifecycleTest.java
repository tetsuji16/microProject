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
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.view.network.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class NetworkLayoutListenerLifecycleTest {
	@Test
	void addedListenerReceivesLayoutEventAndRemovedListenerStopsReceivingIt() {
		TestLayout layout = new TestLayout();
		List<NetworkLayoutEvent> firstEvents = new ArrayList<>();
		List<NetworkLayoutEvent> secondEvents = new ArrayList<>();
		NetworkLayoutListener first = firstEvents::add;
		NetworkLayoutListener second = secondEvents::add;

		layout.addNetworkLayoutListener(first);
		layout.addNetworkLayoutListener(second);
		layout.publishLayoutChanged();

		assertEquals(1, firstEvents.size());
		assertEquals(1, secondEvents.size());
		assertSame(layout, firstEvents.getFirst().getSource());
		assertSame(layout, secondEvents.getFirst().getSource());

		layout.removeNetworkLayoutListener(first);
		layout.publishLayoutChanged();

		assertEquals(1, firstEvents.size(), "removed listener must not receive another layout event");
		assertEquals(2, secondEvents.size(), "registered listener must continue receiving layout events");
	}

	private static final class TestLayout extends AbstractNetworkLayout {
		private TestLayout() {
			super(null);
		}

		@Override
		public void updateBounds() {
		}

		private void publishLayoutChanged() {
			super.fireLayoutChanged();
		}
	}
}