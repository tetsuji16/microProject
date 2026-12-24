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
import static org.junit.jupiter.api.Assertions.assertNull;

import java.lang.reflect.Proxy;

import javax.print.PrintService;
import javax.print.attribute.standard.Media;
import javax.print.attribute.standard.MediaPrintableArea;
import javax.print.attribute.standard.MediaSize;
import javax.print.attribute.standard.MediaSizeName;
import javax.print.attribute.standard.MediaTray;

import org.junit.jupiter.api.Test;

import com.microproject.print.ExtendedPageFormat;

class PDFPrintServiceBoundaryTest {
	@Test
	void pdfFlagSelectsTheDefaultPaperWithoutQueryingThePrinter() {
		PrintService pdfService = new PDFPrintService();
		assertEquals(MediaSizeName.ISO_A4, ExtendedPageFormat.getDefaultMediaSizeName(pdfService, true));
		// The flag is explicit: a real service still contributes its own media attribute.
		assertNull(ExtendedPageFormat.getDefaultMediaSizeName(defaultMediaService(MediaTray.BOTTOM)));
		assertEquals(MediaSizeName.ISO_A4,
			ExtendedPageFormat.getDefaultMediaSizeName(defaultMediaService(MediaTray.BOTTOM), true));
	}

	@Test
	void pdfFlagSkipsThePrinterSupportedAreaLookup() {
		MediaPrintableArea printerLimit = new MediaPrintableArea(10, 12, 100, 120, MediaSize.MM);
		PrintService constrained = (PrintService) Proxy.newProxyInstance(PrintService.class.getClassLoader(),
			new Class<?>[] { PrintService.class }, (proxy, method, arguments) ->
				"getSupportedAttributeValues".equals(method.getName())
					? new MediaPrintableArea[] { printerLimit }
					: null);
		MediaPrintableArea requested = new MediaPrintableArea(15, 18, 130, 150, MediaSize.MM);

		MediaPrintableArea adaptedForPdf = ExtendedPageFormat.adaptMediaPrintableArea(requested, constrained,
			MediaSizeName.ISO_A4, true);
		// A PDF has no printer margins, so only the paper limits the area and the origin stays.
		assertEquals(15, adaptedForPdf.getX(MediaSize.MM), 0.01);
		assertEquals(18, adaptedForPdf.getY(MediaSize.MM), 0.01);
		assertEquals(130, adaptedForPdf.getWidth(MediaSize.MM), 0.01);
		assertEquals(150, adaptedForPdf.getHeight(MediaSize.MM), 0.01);

		MediaPrintableArea adaptedForPrinter = ExtendedPageFormat.adaptMediaPrintableArea(requested, constrained,
			MediaSizeName.ISO_A4);
		assertEquals(15, adaptedForPrinter.getX(MediaSize.MM), 0.01);
		assertEquals(18, adaptedForPrinter.getY(MediaSize.MM), 0.01);
		assertEquals(95, adaptedForPrinter.getWidth(MediaSize.MM), 0.01);
		assertEquals(114, adaptedForPrinter.getHeight(MediaSize.MM), 0.01);
	}

	private static PrintService defaultMediaService(Object defaultMedia) {
		return (PrintService) Proxy.newProxyInstance(PrintService.class.getClassLoader(),
			new Class<?>[] { PrintService.class }, (proxy, method, arguments) ->
				"getDefaultAttributeValue".equals(method.getName()) && method.getParameterTypes()[0] == Media.class
					? defaultMedia
					: null);
	}
}
