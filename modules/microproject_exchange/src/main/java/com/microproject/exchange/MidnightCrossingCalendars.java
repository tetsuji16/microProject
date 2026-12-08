/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Detects calendar working times that cross midnight in an MPO or MSPDI file.
 * Microsoft Project splits a working time at 00:00, so a {@code ToTime} that is
 * earlier than its {@code FromTime} (and is not {@code 00:00:00}) means the file
 * was written with shifted times, for example 22:00-02:00. The check only reads
 * the file; it never changes the project.
 */
public final class MidnightCrossingCalendars {
	private static final String MPO_PROJECT_ENTRY = "content.xml";
	private static final String MIDNIGHT = "00:00:00";

	private MidnightCrossingCalendars() {
	}

	/**
	 * Returns true when the MPO ({@code .mpo}) or MSPDI ({@code .xml}) file has a
	 * working time that crosses midnight. Any other file, or one that cannot be
	 * read, gives false: this is a hint, so it must never block opening a file.
	 */
	public static boolean isPresentIn(String fileName) {
		if (fileName == null)
			return false;
		String lower = fileName.toLowerCase(Locale.ROOT);
		try {
			Path path = Path.of(fileName);
			if (lower.endsWith(".mpo")) {
				try (ZipFile zip = new ZipFile(path.toFile())) {
					ZipEntry entry = zip.getEntry(MPO_PROJECT_ENTRY);
					if (entry == null)
						return false;
					try (InputStream in = zip.getInputStream(entry)) {
						return isPresentIn(in);
					}
				}
			}
			if (lower.endsWith(".xml")) {
				try (InputStream in = Files.newInputStream(path)) {
					return isPresentIn(in);
				}
			}
		} catch (IOException | XMLStreamException | RuntimeException ignored) {
			return false;
		}
		return false;
	}

	/** Scans MSPDI XML; the stream stays owned by the caller. */
	public static boolean isPresentIn(InputStream mspdi) throws XMLStreamException {
		XMLInputFactory factory = XMLInputFactory.newFactory();
		factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
		factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
		XMLStreamReader reader = factory.createXMLStreamReader(mspdi);
		try {
			String from = null;
			while (reader.hasNext()) {
				if (reader.next() != XMLStreamConstants.START_ELEMENT)
					continue;
				String name = reader.getLocalName();
				if ("FromTime".equals(name)) {
					from = reader.getElementText().trim();
				} else if ("ToTime".equals(name)) {
					String to = reader.getElementText().trim();
					if (from != null && to.compareTo(from) < 0 && !MIDNIGHT.equals(to))
						return true;
					from = null;
				}
			}
			return false;
		} finally {
			reader.close();
		}
	}
}
