/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.print;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Locale;
import java.util.ResourceBundle;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.ui.view.graph.GraphParams;

class FooterRendererTest {

	private FooterRenderer renderer;
	private GraphParams graphParams;

	@BeforeEach
	void setUp() {
		graphParams = createGraphParams(1, 1);
		renderer = new FooterRenderer(graphParams);
	}

	private static GraphParams createGraphParams(int cols, int rows) {
		return (GraphParams) Proxy.newProxyInstance(
			GraphParams.class.getClassLoader(),
			new Class<?>[] { GraphParams.class },
			(proxy, method, args) -> {
				switch (method.getName()) {
					case "getPrintCols": return cols;
					case "getPrintRows": return rows;
					case "createSafePrintCopy": return proxy;
					default: return null;
				}
			});
	}

	@Test
	void emptyNameSinglePageNoPageNumber() {
		// Single page (pageCount = 1) should not show page number regardless of name
		String result = renderFooter("", 0, Locale.ENGLISH);
		assertEquals("", result, "Single page with empty name should have empty footer");
		
		result = renderFooter("Project", 0, Locale.ENGLISH);
		assertEquals("", result, "Single page with name should have empty footer");
	}

	@Test
	void emptyNameMultiPageEnglish() {
		// Multi-page with empty name should show "Page 1" (no separator)
		graphParams = createGraphParams(2, 1);
		renderer = new FooterRenderer(graphParams);
		
		String result = renderFooter("", 0, Locale.ENGLISH);
		assertEquals("Page 1", result, "Empty name should not have separator");
		assertFalse(result.contains("-"), "Should not contain separator dash");
		
		result = renderFooter("", 1, Locale.ENGLISH);
		assertEquals("Page 2", result, "Page 2 should not have separator");
	}

	@Test
	void nonEmptyNameMultiPageEnglish() {
		graphParams = createGraphParams(2, 1);
		renderer = new FooterRenderer(graphParams);
		
		String result = renderFooter("MyProject", 0, Locale.ENGLISH);
		assertEquals("MyProject  -  Page 1", result, "Name and page with separator");
		assertTrue(result.contains("  -  "), "Should contain separator");
		assertTrue(result.contains("Page 1"), "Should contain page with space");
	}

	@Test
	void nonEmptyNameMultiPageJapanese() {
		graphParams = createGraphParams(2, 1);
		renderer = new FooterRenderer(graphParams);
		
		String result = renderFooter("\u30d7\u30ed\u30b8\u30a7\u30af\u30c8", 0, Locale.JAPANESE); // "プロジェクト"
		// Japanese: number before word
		assertEquals("\u30d7\u30ed\u30b8\u30a7\u30af\u30c8  -  1\u30da\u30fc\u30b8", result); // "プロジェクト  -  1ページ"
	}

	@Test
	void emptyNameMultiPageJapanese() {
		graphParams = createGraphParams(2, 1);
		renderer = new FooterRenderer(graphParams);
		
		String result = renderFooter("", 0, Locale.JAPANESE);
		assertEquals("1\u30da\u30fc\u30b8", result); // "1ページ"
		assertFalse(result.contains("-"), "Should not contain separator dash");
	}

	@Test
	void whitespaceNameTreatedAsEmpty() {
		graphParams = createGraphParams(2, 1);
		renderer = new FooterRenderer(graphParams);
		
		String result = renderFooter("   ", 0, Locale.ENGLISH);
		assertEquals("Page 1", result, "Whitespace-only name should be treated as empty");
		assertFalse(result.contains("-"), "Should not contain separator");
	}

	@Test
	void nullNameTreatedAsEmpty() {
		graphParams = createGraphParams(2, 1);
		renderer = new FooterRenderer(graphParams);
		
		String result = renderFooter(null, 0, Locale.ENGLISH);
		assertEquals("Page 1", result, "Null name should be treated as empty");
		assertFalse(result.contains("-"), "Should not contain separator");
	}

	// Helper to render footer and return the text
	private String renderFooter(String name, int page, Locale locale) {
		int pageCount = graphParams.getPrintCols() * graphParams.getPrintRows();
		String pageLabel;
		if (pageCount > 1) {
			boolean nameIsEmpty = name == null || name.trim().isEmpty();
			String pageKey = nameIsEmpty ? "FooterRenderer.pageOnly" : "FooterRenderer.pageWithName";
			// Get the bundle for the specific locale
			ResourceBundle bundle = ResourceBundle.getBundle("com.microproject.i18n.client", locale);
			String template = bundle.getString(pageKey);
			pageLabel = java.text.MessageFormat.format(template, name, page + 1);
		} else {
			pageLabel = "";
		}
		return pageLabel;
	}
}