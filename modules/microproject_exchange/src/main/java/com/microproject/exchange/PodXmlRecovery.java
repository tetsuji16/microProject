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
package com.microproject.exchange;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.persistence.PodFormatIdentifiers;
import com.microproject.port.SessionImporter;
import com.microproject.session.LocalSession;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Reads the established POD XML fallback synchronously, without publishing a document. */
final class PodXmlRecovery {
	private static final int BUFFER_SIZE = 64 * 1024;
	private static final byte[] XML_START = "<?xml".getBytes(StandardCharsets.US_ASCII);
	private static final byte[] SEPARATOR =
		PodFormatIdentifiers.EMBEDDED_XML_SEPARATOR.getBytes(StandardCharsets.US_ASCII);

	private PodXmlRecovery() { }

	/** Returns null if there is no XML representation; importer failures still propagate. */
	static Project recover(Path source, String selectedFileName, ProjectFactory factory) throws Exception {
		try (BufferedInputStream input = new BufferedInputStream(Files.newInputStream(source))) {
			input.mark(XML_START.length);
			boolean plainXml = Arrays.equals(XML_START, input.readNBytes(XML_START.length));
			input.reset();
			InputStream xml = plainXml ? input : openEmbeddedXml(input);
			if (xml == null)
				return null;
			SessionImporter importer = LocalSession.getImporter(LocalSession.MICROSOFT_PROJECT_IMPORTER);
			if (importer == null)
				throw new IOException("No session importer provider is available for POD XML recovery");
			// Preserve the selected .pod name and the existing POD MSPDI mapping.
			importer.setFileName(selectedFileName);
			importer.setProjectFactory(factory);
			Project recovered = importer.loadProject(xml);
			if (recovered == null)
				throw new IOException("POD XML recovery returned no project");
			return recovered;
		}
	}

	/** The caller owns the input on an absent trailer; a returned stream closes that input. */
	static InputStream openEmbeddedXml(InputStream source) throws IOException {
		EmbeddedPodXmlInputStream stream = new EmbeddedPodXmlInputStream(source, SEPARATOR);
		return stream.locateSeparator() ? stream : null;
	}

	/** Streams the bytes after the embedded XML separator without copying the POD. */
	private static final class EmbeddedPodXmlInputStream extends InputStream {
		private final InputStream source;
		private final byte[] separator;
		private final int[] failureTable;
		private final byte[] buffer = new byte[BUFFER_SIZE];
		private int bufferPosition;
		private int bufferLimit;
		private int separatorPosition;
		private boolean located;

		private EmbeddedPodXmlInputStream(InputStream source, byte[] separator) {
			this.source = source;
			this.separator = separator;
			this.failureTable = buildFailureTable(separator);
		}

		private boolean locateSeparator() throws java.io.IOException {
			if (located) {
				return true;
			}
			while (true) {
				int value = readSourceByte();
				if (value < 0) {
					return false;
				}
				while (separatorPosition > 0 && (byte) value != separator[separatorPosition]) {
					separatorPosition = failureTable[separatorPosition - 1];
				}
				if ((byte) value == separator[separatorPosition]) {
					separatorPosition++;
					if (separatorPosition == separator.length) {
						located = true;
						return true;
					}
				}
			}
		}

		private int readSourceByte() throws java.io.IOException {
			if (bufferPosition >= bufferLimit) {
				bufferLimit = source.read(buffer);
				bufferPosition = 0;
				if (bufferLimit < 0) {
					return -1;
				}
			}
			return buffer[bufferPosition++] & 0xff;
		}

		@Override
		public int read() throws java.io.IOException {
			if (!located && !locateSeparator()) {
				return -1;
			}
			return readSourceByte();
		}

		@Override
		public int read(byte[] target, int offset, int length) throws java.io.IOException {
			if (!located && !locateSeparator()) {
				return -1;
			}
			if (length == 0) {
				return 0;
			}
			int count = 0;
			while (count < length) {
				int value = readSourceByte();
				if (value < 0) {
					return count == 0 ? -1 : count;
				}
				target[offset + count++] = (byte) value;
			}
			return count;
		}

		@Override
		public void close() throws java.io.IOException {
			source.close();
		}

		private static int[] buildFailureTable(byte[] pattern) {
			int[] table = new int[pattern.length];
			for (int i = 1, prefix = 0; i < pattern.length;) {
				if (pattern[i] == pattern[prefix]) {
					table[i++] = ++prefix;
				} else if (prefix > 0) {
					prefix = table[prefix - 1];
				} else {
					i++;
				}
			}
			return table;
		}
	}
}
