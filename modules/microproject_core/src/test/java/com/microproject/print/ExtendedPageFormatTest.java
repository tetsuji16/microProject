package com.microproject.print;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.print.PageFormat;
import java.lang.reflect.Proxy;

import javax.print.PrintService;
import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.standard.OrientationRequested;
import javax.print.attribute.standard.MediaSize;
import javax.print.attribute.standard.MediaSizeName;
import javax.print.attribute.standard.MediaPrintableArea;
import javax.print.attribute.standard.MediaTray;

import org.junit.jupiter.api.Test;

class ExtendedPageFormatTest {
	@Test
	void defaultMediaSizeNameAcceptsOnlyMediaSizeAttributes() {
		PrintService sizeService = defaultMediaService(MediaSizeName.ISO_A4);
		PrintService trayService = defaultMediaService(MediaTray.BOTTOM);

		assertEquals(MediaSizeName.ISO_A4, ExtendedPageFormat.getDefaultMediaSizeName(sizeService));
		assertNull(ExtendedPageFormat.getDefaultMediaSizeName(trayService));
	}

	@Test
	void printableAreaIsClampedToPrinterSupportedArea() {
		MediaPrintableArea printerLimit = new MediaPrintableArea(10, 12, 100, 120, MediaSize.MM);
		PrintService printService = (PrintService) Proxy.newProxyInstance(PrintService.class.getClassLoader(),
				new Class<?>[] { PrintService.class }, (proxy, method, arguments) ->
						"getSupportedAttributeValues".equals(method.getName())
								? new MediaPrintableArea[] { printerLimit }
								: null);
		MediaPrintableArea requested = new MediaPrintableArea(15, 18, 130, 150, MediaSize.MM);

		MediaPrintableArea adapted = ExtendedPageFormat.adaptMediaPrintableArea(requested, printService,
				MediaSizeName.ISO_A4);

		assertArea(15, 18, 95, 114, adapted);
	}

	@Test
	void originOutsideThePrintableAreaMovesToItsEdgeAndTheOtherSideStays() {
		MediaPrintableArea adapted = ExtendedPageFormat.adaptMediaPrintableArea(
				new MediaPrintableArea(2, 3, 200, 290, MediaSize.MM), printer(4, 4, 202, 289), MediaSizeName.ISO_A4);

		assertArea(4, 4, 198, 289, adapted);
	}

	@Test
	void defaultMarginsAreTenMillimetresOnEverySide() {
		for (MediaSizeName paper : new MediaSizeName[] { MediaSizeName.ISO_A4, MediaSizeName.ISO_A3, MediaSizeName.NA_LETTER }) {
			MediaSize size = MediaSize.getMediaSizeForName(paper);
			float width = size.getX(MediaSize.MM);
			float height = size.getY(MediaSize.MM);
			PrintService printer = printer(4, 4, width - 8, height - 8);
			assertMargins(paper, ExtendedPageFormat.getDefaultMediaPrintableArea(printer, paper, true));
			assertMargins(paper, ExtendedPageFormat.getDefaultMediaPrintableArea(printer, paper));
		}
	}

	private static void assertMargins(MediaSizeName paper, MediaPrintableArea area) {
		ExtendedPageFormat format = new ExtendedPageFormat(paper, area);
		for (int orientation : new int[] { PageFormat.PORTRAIT, PageFormat.LANDSCAPE, PageFormat.REVERSE_LANDSCAPE }) {
			format.setOrientation(orientation);
			assertArrayEquals(new double[] { 10, 10, 10, 10 }, format.getMargins(true), 0.01, paper + " " + orientation);
		}
	}

	private static void assertArea(double x, double y, double width, double height, MediaPrintableArea area) {
		assertArrayEquals(new double[] { x, y, width, height }, new double[] { area.getX(MediaSize.MM),
				area.getY(MediaSize.MM), area.getWidth(MediaSize.MM), area.getHeight(MediaSize.MM) }, 0.01);
	}

	private static PrintService printer(float x, float y, float width, float height) {
		MediaPrintableArea limit = new MediaPrintableArea(x, y, width, height, MediaSize.MM);
		return (PrintService) Proxy.newProxyInstance(PrintService.class.getClassLoader(),
				new Class<?>[] { PrintService.class }, (proxy, method, arguments) ->
						"getSupportedAttributeValues".equals(method.getName()) ? new MediaPrintableArea[] { limit } : null);
	}

	private static PrintService defaultMediaService(Object defaultMedia) {
		return (PrintService) Proxy.newProxyInstance(PrintService.class.getClassLoader(),
				new Class<?>[] { PrintService.class }, (proxy, method, arguments) ->
						"getDefaultAttributeValue".equals(method.getName()) ? defaultMedia : null);
	}

	@Test
	void pdfAndCustomPaperDoNotRequireAPrinter() {
		MediaPrintableArea area = new MediaPrintableArea(0, 0, 180, 240, MediaSize.MM);
		assertSame(area, ExtendedPageFormat.adaptMediaPrintableArea(area, null, null));
		assertSame(area, ExtendedPageFormat.adaptMediaPrintableArea(area, null, MediaSizeName.ISO_A4, true));
	}

	@Test
	void rotatedMarginsAndPrintAttributesAgreeOnClonedPages() {
		ExtendedPageFormat page = new ExtendedPageFormat(MediaSizeName.ISO_A4,
				new MediaPrintableArea(10, 20, 170, 237, MediaSize.MM));
		assertOrientation(page, PageFormat.PORTRAIT, OrientationRequested.PORTRAIT, 10, 30, 20, 40);
		assertOrientation(page, PageFormat.LANDSCAPE, OrientationRequested.LANDSCAPE, 40, 20, 10, 30);
		assertOrientation(page, PageFormat.REVERSE_LANDSCAPE, OrientationRequested.REVERSE_LANDSCAPE, 20, 40, 30, 10);
	}

	private static void assertOrientation(ExtendedPageFormat page, int orientation,
			OrientationRequested expected, double... margins) {
		page.setOrientation(orientation);
		ExtendedPageFormat copy = (ExtendedPageFormat) page.clone();
		assertArrayEquals(new double[] { 10, 30, 20, 40 }, copy.getMargins(false));
		assertArrayEquals(margins, copy.getMargins(true));
		var attributes = new HashPrintRequestAttributeSet();
		copy.addAttributes(attributes);
		assertEquals(expected, attributes.get(OrientationRequested.class));
		assertEquals(page.getPrintableArea(), attributes.get(MediaPrintableArea.class));
	}
}
