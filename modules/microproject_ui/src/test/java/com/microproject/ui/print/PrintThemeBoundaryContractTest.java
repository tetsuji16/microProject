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
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;

import javax.swing.JPanel;
import javax.swing.UIManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.export.svg.SVGRenderer;
import com.microproject.ui.theme.LafManager;
import com.microproject.ui.theme.LafManagerImpl;
import com.microproject.ui.util.FlatLafSupport;
import com.microproject.ui.view.graph.GraphParams;

/**
 * Issue #1516: pins the existing print scale, print params and theme-switch
 * boundary contracts before the surrounding APIs are tidied.
 */
class PrintThemeBoundaryContractTest {
	@BeforeEach
	void installLookAndFeel() {
		// The theme boundary reads the installed FlatLaf palette and falls back to
		// the microProject tokens when it is unavailable.
		FlatLafSupport.initialize();
	}

	/** ViewPrintable reads every value from this object on the print thread. */
	@Test
	void viewPrintableParamsImplKeepsEveryValueThePrintableReads() {
		AffineTransform transform = AffineTransform.getScaleInstance(0.5, 0.25);
		SVGRenderer renderer = renderer();
		ViewPrintableParamsImpl params = new ViewPrintableParamsImpl(transform, renderer, 3, 2, 0.5, 0.25);

		ViewPrintableParams readable = params;
		assertSame(transform, readable.getTransform());
		assertSame(renderer, readable.getRenderer());
		assertEquals(3, readable.getDocumentRowCount());
		assertEquals(2, readable.getDocumentColCount());
		assertEquals(0.5, readable.getTotalZoomX());
		assertEquals(0.25, readable.getTotalZoomY());

		AffineTransform replacedTransform = new AffineTransform();
		SVGRenderer replacedRenderer = renderer();
		params.setTransform(replacedTransform);
		params.setRenderer(replacedRenderer);
		params.setDocumentRowCount(7);
		params.setDocumentColCount(5);
		params.setTotalZoomX(1.5);
		params.setTotalZoomY(2.0);

		assertSame(replacedTransform, readable.getTransform());
		assertSame(replacedRenderer, readable.getRenderer());
		assertEquals(7, readable.getDocumentRowCount());
		assertEquals(5, readable.getDocumentColCount());
		assertEquals(1.5, readable.getTotalZoomX());
		assertEquals(2.0, readable.getTotalZoomY());
	}

	/** The print scale splits the drawing width over the requested page count. */
	@Test
	void extendedPrintServiceDividesTheDrawingBoundsByThePageCount() {
		ExtendedPrintService service = ExtendedPrintServiceFactory.getExtendedPrintService();

		// A Gantt-only view has no spreadsheet columns, so the page width is the
		// drawing width split over the requested page count.
		GraphParams fourPages = ganttParams(new Rectangle(0, 0, 240, 60));
		assertEquals(1.0, service.getWRatio(4, 60, fourPages), 1e-9);
		assertEquals(30.0 / 62.0, service.getWRatio(4, 30, fourPages), 1e-9);

		// A scale below 1 adds the one-pixel round margin so the last column is
		// not clipped at the page edge.
		GraphParams twoPages = ganttParams(new Rectangle(0, 0, 100, 60));
		assertEquals(25.0 / 52.0, service.getWRatio(2, 25, twoPages), 1e-9);

		// A Gantt-only view has no row-height model, so the vertical fit is rejected.
		assertEquals(-1.0, service.getHRatio(2, 25, twoPages));
	}

	/** The theme-switch hooks must not replace the palette or paint the canvas. */
	@Test
	void lafManagerThemeSwitchKeepsThePaintingColorsAndPaletteGate() {
		LafManager lafManager = new LafManagerImpl(null);
		Color selected = lafManager.getSelectedBackgroundColor();
		Color unselected = lafManager.getUnselectedBackgroundColor();
		assertNotNull(selected);
		assertNotNull(unselected);

		Shape[] shapes = new Shape[] { new Rectangle(0, 0, 10, 10) };
		BufferedImage canvas = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
		Color canvasBefore = paintTimeScale(lafManager, canvas, shapes);

		// The compatibility hooks have no palette to switch, so they leave the
		// current look-and-feel colors in place.
		lafManager.setColorTheme("task");
		lafManager.changePalette();
		assertEquals(selected, lafManager.getSelectedBackgroundColor());
		assertEquals(unselected, lafManager.getUnselectedBackgroundColor());
		assertFalse(lafManager.isChangePaletteAllowed(UIManager.getLookAndFeel()));

		// The time-scale hook must not paint over the caller's canvas.
		assertEquals(canvasBefore, paintTimeScale(lafManager, canvas, shapes));
		lafManager.setColorScheme(new JPanel());
	}

	private static Color paintTimeScale(LafManager lafManager, BufferedImage canvas, Shape[] shapes) {
		Graphics2D g2 = canvas.createGraphics();
		try {
			lafManager.paintTimeScale(g2, 0, 0, canvas.getWidth(), canvas.getHeight(), shapes);
			return new Color(canvas.getRGB(5, 5), true);
		} finally {
			g2.dispose();
		}
	}

	private static SVGRenderer renderer() {
		return (SVGRenderer) Proxy.newProxyInstance(SVGRenderer.class.getClassLoader(),
				new Class<?>[] { SVGRenderer.class }, (proxy, method, args) -> null);
	}

	private static GraphParams ganttParams(Rectangle drawingBounds) {
		return (GraphParams) Proxy.newProxyInstance(GraphParams.class.getClassLoader(),
				new Class<?>[] { GraphParams.class }, (proxy, method, args) -> {
					if (method.getName().equals("getDrawingBounds")) return drawingBounds;
					if (method.getName().equals("isLeftPartVisible")) return false;
					return null;
				});
	}
}
