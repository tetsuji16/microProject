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
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.mpxj.ProjectFile;
import org.mpxj.mpx.MPXWriter;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.model.task.Project;

/**
 * Issue #1880: XML, MPX and MPP are read into memory before MPXJ or the XML
 * parser builds its model, so the direct-open paths need the same explicit
 * byte limit that MPO and XLSX already have.
 */
class MspImportSizeLimitTest {
	private static final String MSP_LIMIT_PROPERTY = "microproject.msp.maxImportBytes";

	@Test
	void xmlMpxAndMppImportsRejectOverLimitInputBeforeParsing() {
		String previous = System.getProperty(MSP_LIMIT_PROPERTY);
		try {
			System.setProperty(MSP_LIMIT_PROPERTY, "4");
			for (String extension : new String[] {"xml", "mpx", "mpp"}) {
				IOException failure = assertThrows(IOException.class,
					() -> new MspImporter().importProject(
						new ByteArrayInputStream(new byte[5]), extension, (progress, label) -> {}),
					extension + " input over the configured limit must be rejected before parsing");
				assertTrue(failure.getMessage().contains("configured limit"), failure.getMessage());
			}
		} finally {
			restore(previous);
		}
	}

	@Test
	void normalSizedMpxStillImportsWithTheDefaultLimit() throws Exception {
		ProjectFile mpx = new ProjectFile();
		mpx.addDefaultBaseCalendar();
		org.mpxj.Task sourceTask = mpx.addTask();
		sourceTask.setName("bounded MPX route task");
		sourceTask.setUniqueID(1);

		ByteArrayOutputStream encoded = new ByteArrayOutputStream();
		new MPXWriter().write(mpx, encoded);

		Project imported = new MspImporter().importProject(
			new ByteArrayInputStream(encoded.toByteArray()), "mpx", (progress, label) -> {});
		assertTrue(imported.getTaskList().stream()
			.anyMatch(task -> "bounded MPX route task".equals(task.getName())),
			"a normal-sized MPX file must still open through the bounded route");
	}

	private static void restore(String previous) {
		if (previous == null) {
			System.clearProperty(MSP_LIMIT_PROPERTY);
		} else {
			System.setProperty(MSP_LIMIT_PROPERTY, previous);
		}
	}
}
