/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class CoreHelpersTest {
	@Test
	void identityHelpersCompareReferencesNotEquality() {
		String first = new String("same");
		String second = new String("same");
		List<String> values = new ArrayList<>();

		IdentityCollections.addIdentity(values, first);
		IdentityCollections.addIdentity(values, first);
		IdentityCollections.addIdentity(values, second);
		IdentityCollections.addIdentity(values, null);

		assertEquals(2, values.size());
		assertTrue(IdentityCollections.containsIdentity(values, second));
		assertFalse(IdentityCollections.containsIdentity(List.of(first), second));
	}

	@Test
	void markupEscapeHandlesNullAndAllReservedCharacters() {
		assertEquals("", MarkupEscape.escape(null));
		assertEquals("plain", MarkupEscape.escape("plain"));
		assertEquals("&amp;lt;a href=&quot;x&quot;&gt; &amp; &lt;b&gt;", MarkupEscape.escape("&lt;a href=\"x\"> & <b>"));
	}

	@Test
	void markupEscapeHtmlEscapesForSwingLabelsAndKeepsApostrophe() {
		assertEquals("", MarkupEscape.escapeHtml(null));
		assertEquals("a &amp; b &lt;i&gt; &quot;q&quot; it's", MarkupEscape.escapeHtml("a & b <i> \"q\" it's"));
		assertEquals("2026/01/05 – x… 日本", MarkupEscape.escapeHtml("2026/01/05 – x… 日本"));
		assertEquals("<html><a href=\"http://x/?a=1&amp;b=2\">&lt;L&gt;</a></html>",
				new com.microproject.datatype.Hyperlink("<L>", "http://x/?a=1&b=2").toString());
	}
}
