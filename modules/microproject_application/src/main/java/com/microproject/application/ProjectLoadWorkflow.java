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

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ResourceBundle;
import java.util.function.Consumer;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.exchange.MidnightCrossingCalendars;
import com.microproject.session.FileHelper;
import com.microproject.session.LoadOptions;
import com.microproject.util.Alert;

public final class ProjectLoadWorkflow {
	private ProjectLoadWorkflow() {
	}

	public static LoadOptions prepareLoadOptions(String fileName, String collaborationUserKey) {
		LoadOptions options = new LoadOptions();
		options.setFileName(fileName);
		options.setLocal(true);
		options.setSync(false);
		options.setCollaborationEnabled(CollaborationMetadataStore.isMpoCollaborationCandidate(fileName));
		options.setCollaborationUserKey(collaborationUserKey);
		if (options.isCollaborationEnabled()) {
			options.setSidecarFileName(CollaborationMetadataStore.buildSidecarFile(new File(fileName)).getAbsolutePath());
		}
		ProjectFilePolicies.configureLoadOptions(options, fileName);
		return options;
	}

	/**
	 * Compatibility overload for callers that still report the retired server mode.
	 * File-format routing is local and no longer depends on that mode flag.
	 */
	public static LoadOptions prepareLoadOptions(String fileName, boolean localOnlySession, String collaborationUserKey) {
		return prepareLoadOptions(fileName, collaborationUserKey);
	}

	/** Validates the MPO archive container before a standalone project load. */
	public static Exception preflightStandaloneFile(String fileName) {
		if (!FileHelper.isMpoFile(fileName))
			return null;
		try {
			Path path = Path.of(fileName);
			if (!Files.exists(path))
				return new NoSuchFileException(fileName);
			try (ZipFile _ = new ZipFile(path.toFile())) {
				return null;
			}
		} catch (ZipException | FileNotFoundException exception) {
			return exception;
		} catch (IOException exception) {
			return exception;
		}
	}

	/**
	 * Warns once after a standalone open when the file's calendars have working
	 * times that cross midnight. The project itself is never changed.
	 *
	 * @return whether a warning was shown
	 */
	public static boolean warnIfWorkingTimeCrossesMidnight(String fileName) {
		return warnIfWorkingTimeCrossesMidnight(fileName, Alert::warn);
	}

	static boolean warnIfWorkingTimeCrossesMidnight(String fileName, Consumer<String> warning) {
		if (!MidnightCrossingCalendars.isPresentIn(fileName))
			return false;
		warning.accept(ResourceBundle.getBundle("com.microproject.application.loadwarnings")
			.getString("midnightCalendar.warning"));
		return true;
	}
}
