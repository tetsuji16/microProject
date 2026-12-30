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
package com.microproject.ui.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

import javax.swing.JLabel;
import javax.swing.JPanel;

import org.junit.jupiter.api.Test;

class GridBagSupportTest {

	@Test
	void placeUsesBothFillWhenVerticalWeightIsPositive() {
		JPanel parent = new JPanel(new GridBagLayout());
		JLabel label = new JLabel("x");
		GridBagSupport.place(parent, label, 1, 2, 0.5, 1.0, 3);
		GridBagConstraints c = ((GridBagLayout) parent.getLayout()).getConstraints(label);
		assertEquals(1, c.gridx);
		assertEquals(2, c.gridy);
		assertEquals(3, c.gridwidth);
		assertEquals(0.5, c.weightx);
		assertEquals(1.0, c.weighty);
		assertEquals(new Insets(2, 4, 2, 4), c.insets);
		assertEquals(GridBagConstraints.FIRST_LINE_START, c.anchor);
		assertEquals(GridBagConstraints.BOTH, c.fill);
	}

	@Test
	void placeUsesHorizontalFillWithoutVerticalWeight() {
		JPanel parent = new JPanel(new GridBagLayout());
		JLabel label = new JLabel("x");
		GridBagSupport.place(parent, label, 0, 0, 1.0, 0.0, 1);
		assertEquals(GridBagConstraints.HORIZONTAL, ((GridBagLayout) parent.getLayout()).getConstraints(label).fill);
	}

	@Test
	void minWidthPanelEnforcesPreferredWidthFloorAndAddRowConstraints() {
		JPanel panel = GridBagSupport.minWidthPanel("detail", 460);
		assertEquals("detail", panel.getName());
		assertFalse(panel.isOpaque());
		assertEquals(460, panel.getPreferredSize().width);
		JLabel label = new JLabel("row");
		GridBagSupport.addRow(panel, label, 4);
		GridBagConstraints c = ((GridBagLayout) panel.getLayout()).getConstraints(label);
		assertEquals(4, c.gridy);
		assertEquals(1.0, c.weightx);
		assertEquals(new Insets(0, 2, 5, 0), c.insets);
		assertEquals(GridBagConstraints.HORIZONTAL, c.fill);
	}
}
