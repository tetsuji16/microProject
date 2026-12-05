/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.io.StringWriter;
import java.io.UncheckedIOException;

import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;

/**
 * Writes the small MPO container documents (manifest, meta, settings) through the JDK StAX writer, so element and
 * attribute escaping is done by the writer instead of by string concatenation.
 */
final class MpoXml {
	private MpoXml() {
	}

	/** Fills the document element and everything inside it. */
	@FunctionalInterface
	interface Body {
		void write(XMLStreamWriter writer) throws XMLStreamException;
	}

	/** Writes an XML declaration, a newline, the body, and a final newline. */
	static String document(Body body) {
		StringWriter out = new StringWriter();
		try {
			XMLStreamWriter writer = XMLOutputFactory.newFactory().createXMLStreamWriter(out);
			try {
				writer.writeStartDocument("UTF-8", "1.0");
				writer.flush();
				out.write("\n");
				body.write(writer);
				writer.writeEndDocument();
				writer.flush();
			} finally {
				writer.close();
			}
			out.write("\n");
		} catch (XMLStreamException failure) {
			throw new UncheckedIOException(new IOException("Could not write MPO XML", failure));
		}
		return out.toString();
	}

	static void attribute(XMLStreamWriter writer, String name, Object value) throws XMLStreamException {
		writer.writeAttribute(name, String.valueOf(value));
	}
}
