/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.spreadsheet.common.transfer;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ExplicitHtmlTaskListTest {
	private static List<ExplicitHtmlTaskList.Item> parse(String text) throws IOException {
		return ExplicitHtmlTaskList.parse(new StringReader(text));
	}
	private static ExplicitHtmlTaskList.Item item(String name, ExplicitHtmlTaskList.Item... children) {
		return new ExplicitHtmlTaskList.Item(name, List.of(children));
	}

	@Test void sameVisibleNamesDoNotFlattenTheOutline() throws Exception {
		var nested = parse("<ul><li>計画<ol><li>Prüfen</li></ol></li><li>Ship</li></ul>");
		var flat = parse("<ul><li>計画</li><li>Prüfen</li><li>Ship</li></ul>");
		assertEquals(List.of(item("計画", item("Prüfen")), item("Ship")), nested);
		assertEquals(List.of(item("計画"), item("Prüfen"), item("Ship")), flat);
		assertThrows(UnsupportedOperationException.class, nested::clear);
		assertThrows(UnsupportedOperationException.class, nested.getFirst().children()::clear);
	}

	@Test void preserveUnicodeAndDecodeTextWithoutInterpretingMarkup() throws Exception {
		assertEquals(List.of(item("A & B <x> 今日 fertig")), parse(
			"<OL>\n<LI> A  &amp; B\t&lt;x&gt;\n今日&#160;fertig </LI>\n</OL>"));
	}

	@ParameterizedTest @ValueSource(strings = {
		"", "<ul/>", "<li>A</li>", "<ol><li> </li></ol>",
		"<ul><li>A<li>B</ul>", "<ul><li>A</li></ul><ul><li>B</li></ul>",
		"<ul>A<li>B</li></ul>", "<ul><ul><li>A</li></ul></ul>",
		"<ul><li>A<ul><li>B</li></ul>tail</li></ul>",
		"<ul><li>A<ul><li>B</li></ul><ul><li>C</li></ul></li></ul>",
		"<ul><li><b>bold</b></li></ul>", "<ul><li style='color:red'>A</li></ul>",
		"<ul xmlns='urn:alternate'><li>A</li></ul>", "<ul><li>unknown &foo;</li></ul>",
		"<!DOCTYPE ul><ul><li>A</li></ul>", "<?pi input?><ul><li>A</li></ul>",
		"<ul><li>A&#127;B</li></ul>", "<ul><li>A<!-- middle -->B</li></ul>"
	}) void refusesUnrepresentableOrAmbiguousInputWithoutReturningPartialRows(String unsupported) {
		assertThrows(IOException.class, () -> parse(unsupported));
	}

	@Test void exactDepthAndItemLimits() throws Exception {
		assertEquals(1, parse(nested(32)).size());
		assertThrows(IOException.class, () -> parse(nested(33)));
		assertEquals(1000, parse("<ul>" + "<li>X</li>".repeat(1000) + "</ul>").size());
		assertThrows(IOException.class, () -> parse("<ul>" + "<li>X</li>".repeat(1001) + "</ul>"));
	}

	private static String nested(int levels) { return "<ul><li>A".repeat(levels) + "</li></ul>".repeat(levels); }

	@Test void limitIsUtf8BytesNotUtf16CodeUnits() throws Exception {
		String open = "<ol><li>", close = "</li></ol>";
		int available = ExplicitHtmlTaskList.MAX_BYTES - open.length() - close.length();
		String exact = "界".repeat(available / 3) + "x".repeat(available % 3);
		assertEquals(exact, parse(open + exact + close).getFirst().name());
		assertThrows(IOException.class, () -> parse(open + exact + "x" + close));
	}

	@Test void oversizedStreamIsNotDrained() {
		int[] read = {0};
		Reader infinite = new Reader() {
			@Override public int read(char[] dst, int off, int len) {
				java.util.Arrays.fill(dst, off, off + len, ' ');
				read[0] += len;
				assertTrue(read[0] <= ExplicitHtmlTaskList.MAX_BYTES + 1);
				return len;
			}
			@Override public void close() { fail("caller owns the reader"); }
		};
		assertThrows(IOException.class, () -> ExplicitHtmlTaskList.parse(infinite));
		assertEquals(ExplicitHtmlTaskList.MAX_BYTES + 1, read[0]);
	}
}
