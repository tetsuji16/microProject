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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.util.Arrays;

import javax.swing.JFrame;

import org.junit.jupiter.api.Test;

import com.microproject.ui.util.FlatLafFrame;

class MainRibbonFrameReflectionTest {
	@Test
	void mainRibbonFrameUsesTheSharedFlatLafJFrameBase() {
		assertTrue(JFrame.class.isAssignableFrom(MainRibbonFrame.class));
		assertEquals(FlatLafFrame.class, MainRibbonFrame.class.getSuperclass());
	}

	@Test
	void mainRibbonFrameExposesRibbonPanelStorage() {
		assertTrue(Arrays.stream(MainRibbonFrame.class.getDeclaredMethods())
			.anyMatch(method -> method.getName().equals("getRibbonPanel") && method.getParameterCount() == 0));
		assertTrue(Arrays.stream(MainRibbonFrame.class.getDeclaredMethods())
			.anyMatch(method -> method.getName().equals("setRibbonPanel") && method.getParameterCount() == 1));
	}

	@Test
	void mainRibbonFrameNoLongerKeepsSeparateApplicationMenuIconField() {
		assertFalse(Arrays.stream(MainRibbonFrame.class.getDeclaredFields())
			.map(Field::getName)
			.anyMatch("appMenuIcon"::equals));
	}

	/** Arrange gives a window less than the minimum size on a small screen; it must not overlap (#3234). */
	@org.junit.jupiter.api.Test
	void theMinimumSizeGivesWayToASmallerTile() {
		var minimum = MainRibbonFrame.MINIMUM_SIZE;
		org.junit.jupiter.api.Assertions.assertEquals(new java.awt.Dimension(512, minimum.height),
				MainRibbonFrame.minimumSizeFor(512, 360));
		org.junit.jupiter.api.Assertions.assertEquals(new java.awt.Dimension(minimum.width, 288),
				MainRibbonFrame.minimumSizeFor(819, 288));
		org.junit.jupiter.api.Assertions.assertEquals(minimum, MainRibbonFrame.minimumSizeFor(960, 720));
	}
}
