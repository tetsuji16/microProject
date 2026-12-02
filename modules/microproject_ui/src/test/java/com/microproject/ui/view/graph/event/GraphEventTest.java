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
package com.microproject.ui.view.graph.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ObjectStreamClass;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import com.microproject.ui.view.graph.GraphModel;
import com.microproject.ui.view.pert.PertUI;
import com.microproject.ui.view.xbs.XbsUI;

class GraphEventTest {
	@Test
	void keepsTheSuppliedNodeListReference() {
		List<Object> nodes = new ArrayList<>();
		GraphEvent event = new GraphEvent(this, nodes);
		assertSame(nodes, event.getNodes());

		List<Object> replacement = new ArrayList<>();
		event.setNodes(replacement);
		assertSame(replacement, event.getNodes());
	}

	@Test
	void graphListenersReceiveUpdatesUntilRemoved() {
		GraphModel model = new GraphModel(null, "graph-event-test");
		AtomicInteger calls = new AtomicInteger();
		List<?>[] receivedNodes = new List<?>[1];
		Object[] receivedSource = new Object[1];
		GraphListener listener = event -> {
			calls.incrementAndGet();
			receivedSource[0] = event.getSource();
			receivedNodes[0] = event.getNodes();
		};
		model.addGraphListener(listener);

		model.updateAll(true);

		assertEquals(1, calls.get());
		assertSame(model, receivedSource[0]);
		assertNull(receivedNodes[0]);
		model.removeGraphListener(listener);
		model.updateAll(true);
		assertEquals(1, calls.get());
	}

	@Test
	void specializedNetworkUiSerializationDescriptorsRemainStable() {
		ObjectStreamClass pert = ObjectStreamClass.lookup(PertUI.class);
		ObjectStreamClass xbs = ObjectStreamClass.lookup(XbsUI.class);

		assertEquals("com.microproject.ui.view.pert.PertUI", pert.getName());
		assertEquals(-6453623369099139094L, pert.getSerialVersionUID());
		assertTrue(List.of(pert.getFields()).isEmpty());
		assertEquals("com.microproject.ui.view.xbs.XbsUI", xbs.getName());
		assertEquals(-1735326941165127519L, xbs.getSerialVersionUID());
		assertTrue(List.of(xbs.getFields()).isEmpty());
	}
}
