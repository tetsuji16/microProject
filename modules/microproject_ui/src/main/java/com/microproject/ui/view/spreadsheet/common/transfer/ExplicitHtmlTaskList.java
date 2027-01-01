/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.ui.view.spreadsheet.common.transfer;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Reads a single, explicitly closed, attribute-free HTML list fragment, not an arbitrary
 * HTML document. Missing end tags and unsupported formatting must never be guessed.
 * The result contains only hierarchy and text; reading creates no project objects.
 */
final class ExplicitHtmlTaskList {
	static final int MAX_BYTES = 1 << 20;
	static final int MAX_ITEMS = 1000;
	static final int MAX_DEPTH = 32;

	record Item(String name, List<Item> children) {
		Item { children = List.copyOf(children); }
	}

	private static final class Frame {
		final String tag;
		final List<Item> children = new ArrayList<>();
		final StringBuilder name = new StringBuilder();
		boolean hasChildList;

		Frame(String tag) { this.tag = tag; }
		boolean item() { return "li".equals(tag); }
	}

	static List<Item> parse(Reader source) throws IOException {
		// Limit the read itself: do not transfer an entire clipboard stream before validating it.
		StringBuilder html = new StringBuilder();
		char[] buffer = new char[4096];
		int count;
		while ((count = source.read(buffer, 0, Math.min(buffer.length, MAX_BYTES + 1 - html.length()))) != -1) {
			if (count == 0 || count + html.length() > MAX_BYTES) throw unsupported();
			html.append(buffer, 0, count);
		}
		String input = html.toString();
		if (input.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES
				|| input.contains("<!") || input.contains("<?")) throw unsupported();
		XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		factory.setXMLResolver((p, s, base, ns) -> { throw new XMLStreamException("No external content"); });
		try {
			XMLStreamReader xml = factory.createXMLStreamReader(new StringReader(input));
			try {
				return read(xml);
			} finally {
				xml.close();
			}
		} catch (XMLStreamException rejected) {
			throw new IOException("Unsupported HTML task list", rejected);
		}
	}

	private static List<Item> read(XMLStreamReader xml) throws XMLStreamException, IOException {
		Deque<Frame> stack = new ArrayDeque<>();
		List<Item> roots = List.of();
		int items = 0;
		int depth = 0;
		while (xml.hasNext()) {
			switch (xml.next()) {
			case XMLStreamConstants.START_ELEMENT -> {
				if (xml.getAttributeCount() != 0 || xml.getNamespaceCount() != 0
						|| xml.getNamespaceURI() != null || !xml.getPrefix().isEmpty()) throw unsupported();
				String tag = xml.getLocalName().toLowerCase(Locale.ROOT);
				Frame parent = stack.peek();
				if ("li".equals(tag)) {
					if (parent == null || parent.item() || ++items > MAX_ITEMS) throw unsupported();
				} else if ("ul".equals(tag) || "ol".equals(tag)) {
					if (++depth > MAX_DEPTH || (parent != null && (!parent.item() || parent.hasChildList))) throw unsupported();
					if (parent != null) parent.hasChildList = true;
				} else {
					throw unsupported();
				}
				stack.push(new Frame(tag));
			}
			case XMLStreamConstants.CHARACTERS, XMLStreamConstants.SPACE -> {
				Frame frame = stack.peek();
				if (frame == null || !frame.item() || frame.hasChildList) {
					if (!xml.isWhiteSpace()) throw unsupported();
				} else {
					frame.name.append(xml.getText());
				}
			}
			case XMLStreamConstants.END_ELEMENT -> {
				Frame completed = stack.pop();
				if (completed.item()) {
					String name = normalizedName(completed.name);
					if (name.isEmpty()) throw unsupported();
					stack.element().children.add(new Item(name, completed.children));
				} else {
					if (completed.children.isEmpty()) throw unsupported();
					depth--;
					if (stack.isEmpty()) roots = List.copyOf(completed.children);
					else stack.element().children.addAll(completed.children);
				}
			}
			case XMLStreamConstants.END_DOCUMENT -> { }
			default -> throw unsupported();
			}
		}
		if (roots.isEmpty()) throw unsupported();
		return roots;
	}

	// HTML inter-word whitespace is collapsed, not all Unicode spaces. Preserve CJK and NBSP.
	private static String normalizedName(CharSequence text) throws IOException {
		StringBuilder name = new StringBuilder();
		boolean space = false;
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
				space = !name.isEmpty();
			} else {
				if (Character.isISOControl(c)) throw unsupported();
				if (space) name.append(' ');
				name.append(c);
				space = false;
			}
		}
		return name.toString();
	}

	private static IOException unsupported() { return new IOException("Unsupported HTML task list"); }
	private ExplicitHtmlTaskList() {}
}
