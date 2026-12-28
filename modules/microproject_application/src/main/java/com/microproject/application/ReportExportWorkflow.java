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
package com.microproject.application;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.Path;

import com.microproject.util.SafeFileReplace;

public final class ReportExportWorkflow {
	private ReportExportWorkflow() {
	}

	@FunctionalInterface
	public interface Writer<T> {
		void write(T report, OutputStream output) throws IOException;
	}

	public static <T> void exportCsv(Path target, T report, Writer<T> writer) throws IOException {
		Path destination = resolveDestination(target);
		Path temporary = Files.createTempFile(destination.getParent(), ".report-", ".tmp");
		try {
			try (OutputStream output = Files.newOutputStream(temporary)) {
				writer.write(report, output);
			}
			SafeFileReplace.replaceDurably(temporary, destination, true);
		} catch (IOException | RuntimeException | Error failure) {
			try {
				Files.deleteIfExists(temporary);
			} catch (IOException | RuntimeException cleanupFailure) {
				failure.addSuppressed(cleanupFailure);
			}
			throw failure;
		}
	}

	/** Resolve an existing alias to the file the old stream writer would have opened. */
	private static Path resolveDestination(Path target) throws IOException {
		Path absolute = target.toAbsolutePath();
		try {
			Files.readAttributes(absolute, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
		} catch (NoSuchFileException missing) {
			// A missing new file is supported, but its containing directory must exist.
			return absolute.getParent().toRealPath().resolve(absolute.getFileName());
		}
		// Never replace a directory, special file, or dangling link with a report.
		Path existing = absolute.toRealPath();
		if (!Files.isRegularFile(existing) || !Files.isWritable(existing))
			throw new IOException("Report destination is not a writable file: " + target);
		return existing;
	}
}
