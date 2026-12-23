/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.i18n.Messages;
import com.microproject.ui.view.graph.GraphParams;

class FooterRendererTest {

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", "   " })
	void withoutANameOnlyThePageIsPrinted(String name) {
		assertEquals(Messages.format("FooterRenderer.pageOnly", "", "2"), paintedText(name, 1, 2));
		assertEquals("", paintedText(name, 0, 1), "a single page has no number");
	}

	@Test
	void nameAndPageAreBothPrinted() {
		assertEquals(Messages.format("FooterRenderer.pageWithName", "Plan", "2"), paintedText("Plan", 1, 2));
	}

	@Test
	void aSinglePageKeepsTheNameWithoutANumber() {
		assertEquals("Plan", paintedText("Plan", 0, 1));
	}

	@Test
	void pageNumbersHaveNoGroupingSeparator() {
		assertEquals(Messages.format("FooterRenderer.pageOnly", "", "1000"), paintedText("", 999, 1000));
	}

	@ParameterizedTest
	@CsvSource({ "en, Page 1, Plan  -  Page 1",
		"ja, 1\u30da\u30fc\u30b8, Plan  -  1\u30da\u30fc\u30b8",
		"da, Side 1, Plan  -  Side 1",
		"el, \u03C3\u03B5\u03BB\u03AF\u03B4\u03B1 1, Plan  -  \u03C3\u03B5\u03BB\u03AF\u03B4\u03B1 1",
		"pt, P\u00E1gina 1, Plan  -  P\u00E1gina 1",
		"th, \u0E2B\u0E19\u0E49\u0E32 1, Plan  -  \u0E2B\u0E19\u0E49\u0E32 1",
		"tr, Sayfa 1, Plan  -  Sayfa 1",
		"uk, \u0441\u0442\u043E\u0440. 1, Plan  -  \u0441\u0442\u043E\u0440. 1",
		"vi, Trang 1, Plan  -  Trang 1",
		"km, \u1791\u17C6\u1796\u17D0\u179A 1, Plan  -  \u1791\u17C6\u1796\u17D0\u179A 1" })
	void textsHaveNoLeftoverSeparator(String language, String pageOnly, String pageWithName) {
		ResourceBundle bundle = ResourceBundle.getBundle("com.microproject.i18n.client", Locale.forLanguageTag(language),
			ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
		assertEquals(pageOnly, MessageFormat.format(bundle.getString("FooterRenderer.pageOnly"), "", "1"));
		assertEquals(pageWithName, MessageFormat.format(bundle.getString("FooterRenderer.pageWithName"), "Plan", "1"));
	}

	private static String paintedText(String name, int page, int pages) {
		FooterRenderer renderer = new FooterRenderer((GraphParams) Proxy.newProxyInstance(GraphParams.class.getClassLoader(),
			new Class<?>[] { GraphParams.class }, (proxy, method, args) -> switch (method.getName()) {
				case "getPrintCols" -> pages;
				case "getPrintRows" -> 1;
				default -> null;
			}));
		Graphics2D graphics = new BufferedImage(200, 20, BufferedImage.TYPE_INT_RGB).createGraphics();
		try {
			renderer.paint(graphics, page, new Rectangle(0, 0, 200, 20), name);
		} finally {
			graphics.dispose();
		}
		return renderer.footerLabel.getText();
	}
}
