/*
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
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
 */
package com.microproject.exchange;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

/** Reads an input stream into memory while enforcing a configurable byte limit. */
public final class BoundedInput {
	public static final String XLSX_MAX_IMPORT_BYTES_PROPERTY = "microproject.xlsx.maxImportBytes";
	public static final long DEFAULT_XLSX_MAX_IMPORT_BYTES = 256L * 1024 * 1024;
	public static final String MSP_MAX_IMPORT_BYTES_PROPERTY = "microproject.msp.maxImportBytes";
	public static final long DEFAULT_MSP_MAX_IMPORT_BYTES = 128L * 1024 * 1024;
	private static final int BUFFER_SIZE = 8192;

	private BoundedInput() {}

	public static byte[] readXlsxImport(InputStream input) throws IOException {
		return read(input, configuredXlsxLimit(), "XLSX");
	}

	/**
	 * Reads an XML, MPX or MPP project file into memory while enforcing the
	 * direct-import limit. MPXJ and the XML parsers build a full document model,
	 * so the byte limit is checked before parsing rather than while allocating.
	 */
	public static byte[] readMspImport(InputStream input) throws IOException {
		return read(input, configuredMspLimit(), "MS Project");
	}

	static byte[] read(InputStream input, long maxBytes) throws IOException {
		return read(input, maxBytes, "Import");
	}

	private static byte[] read(InputStream input, long maxBytes, String label) throws IOException {
		Objects.requireNonNull(input, "input");
		if (maxBytes < 0 || maxBytes >= Integer.MAX_VALUE) {
			throw new IllegalArgumentException("maxBytes must be between 0 and " + (Integer.MAX_VALUE - 1));
		}

		ByteArrayOutputStream output = new ByteArrayOutputStream((int) Math.min(maxBytes, BUFFER_SIZE));
		byte[] buffer = new byte[BUFFER_SIZE];
		long total = 0;
		int count;
		while ((count = input.read(buffer)) != -1) {
			if (count == 0) {
				int single = input.read();
				if (single == -1) {
					break;
				}
				if (total == maxBytes) {
					throw tooLarge(label, maxBytes);
				}
				output.write(single);
				total++;
				continue;
			}
			if (count > maxBytes - total) {
				throw tooLarge(label, maxBytes);
			}
			output.write(buffer, 0, count);
			total += count;
		}
		return output.toByteArray();
	}

	/** Check a closed, staged XLSX without allocating the whole compressed file. */
	static void checkStagedXlsxSize(long size) throws IOException {
		long maxBytes = configuredXlsxLimit();
		if (size > maxBytes) throw tooLarge("XLSX", maxBytes);
	}

	private static long configuredXlsxLimit() {
		return configuredLimit(XLSX_MAX_IMPORT_BYTES_PROPERTY, DEFAULT_XLSX_MAX_IMPORT_BYTES);
	}

	private static long configuredMspLimit() {
		return configuredLimit(MSP_MAX_IMPORT_BYTES_PROPERTY, DEFAULT_MSP_MAX_IMPORT_BYTES);
	}

	private static long configuredLimit(String property, long defaultValue) {
		String configured = System.getProperty(property);
		if (configured == null || configured.isBlank()) {
			return defaultValue;
		}
		try {
			long limit = Long.parseLong(configured.trim());
			if (limit < 0 || limit >= Integer.MAX_VALUE) {
				throw new IllegalArgumentException("System property " + property
					+ " must be between 0 and " + (Integer.MAX_VALUE - 1));
			}
			return limit;
		} catch (NumberFormatException exception) {
			throw new IllegalArgumentException("System property " + property
				+ " must be an integer byte count", exception);
		}
	}

	private static IOException tooLarge(String label, long maxBytes) {
		return new IOException(label + " import exceeds the configured limit of " + maxBytes + " bytes");
	}
}
