/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.serialize;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Issue #3348: only indentation goes, never white space that is a value. */
class XmlIndentationFilterTest {
	@Test void indentationBetweenElementsIsDropped() throws Exception {
		assertEquals("<?xml version=\"1.0\"?><Project><Tasks><Task><UID>1</UID><WBS/><Name>予定 A</Name></Task></Tasks></Project>",
				filter("<?xml version=\"1.0\"?>\n<Project>\n    <Tasks>\r\n\t<Task>\n<UID>1</UID>\n  <WBS/>\n  <Name>予定 A</Name>\n </Task>\n"
						+ "    </Tasks>\n</Project>\n"));
	}

	@ParameterizedTest
	@CsvSource(ignoreLeadingAndTrailingWhitespace = false, value = {
		"<Name>   </Name>", "<Name> a </Name>", "<Notes>one\n\n  two\n</Notes>", "<Name>a &lt; b &gt;  </Name>",
		"<Name>a > b  </Name>", "<Name></Name>", "<Name note=\"a > b\">  </Name>", "<Name note='\"'> </Name>",
		"<Name>a<!-- > -->  </Name>", "<A>  <!-- c -->  <B/>  </A>", "<Name><![CDATA[ > ]]>  <b/> </Name>" })
	void valuesAreKept(String element) throws Exception {
		assertEquals(element, filter(element));
	}

	/** The writer hands over its output in pieces that can end anywhere. */
	@Test void theResultDoesNotDependOnThePieces() throws Exception {
		String xml = "<A>\n  <B>  </B>\n  <C a=\"/\"> x</C>\n" + " ".repeat(200) + "<D/>\n</A>";
		var target = new ByteArrayOutputStream();
		try (var filter = new XmlIndentationFilter(target)) {
			for (byte value : xml.getBytes(StandardCharsets.UTF_8)) {
				filter.write(value);
				filter.flush();
			}
		}
		assertEquals("<A><B>  </B><C a=\"/\"> x</C><D/></A>", target.toString(StandardCharsets.UTF_8));
		assertEquals(target.toString(StandardCharsets.UTF_8), filter(xml));
	}

	@Test void outputLargerThanTheBufferIsComplete() throws Exception {
		String value = "x".repeat(20_000);
		assertEquals("<A><B>" + value + "</B></A>", filter("<A>\n  <B>" + value + "</B>\n</A>"));
	}

	private static String filter(String xml) throws IOException {
		var target = new ByteArrayOutputStream();
		try (var filter = new XmlIndentationFilter(target)) {
			filter.write(xml.getBytes(StandardCharsets.UTF_8));
		}
		return target.toString(StandardCharsets.UTF_8);
	}
}
