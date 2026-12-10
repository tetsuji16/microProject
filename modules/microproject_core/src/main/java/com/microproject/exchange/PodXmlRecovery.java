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

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.model.task.Project;
import com.microproject.persistence.PodFormatIdentifiers;
import com.microproject.session.LoadOptions;
import com.microproject.session.LocalSession;
import com.microproject.port.SessionImporter;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Synchronous POD XML recovery utility.
 * Consolidates the embedded XML and plain XML recovery paths used by
 * {@link LocalFileImporter}, {@link FileImporterPortAdapter}, and
 * {@link ProjectMergeService}.
 */
public final class PodXmlRecovery {
	private static final Logger logger = Logger.getLogger(PodXmlRecovery.class.getName());
	private static final String XML_FILE_START = "<?xml";

	private PodXmlRecovery() {
	}

	/**
	 * Result of a POD XML recovery attempt.
	 */
	public static final class RecoveryResult {
		private final Project project;
		private final Exception cause;
		private final boolean wasPlainXml;

		private RecoveryResult(Project project, Exception cause, boolean wasPlainXml) {
			this.project = project;
			this.cause = cause;
			this.wasPlainXml = wasPlainXml;
		}

		public static RecoveryResult success(Project project, boolean wasPlainXml) {
			return new RecoveryResult(project, null, wasPlainXml);
		}

		public static RecoveryResult failure(Exception cause) {
			return new RecoveryResult(null, cause, false);
		}

		public Project getProject() {
			return project;
		}

		public Exception getCause() {
			return cause;
		}

		public boolean isSuccess() {
			return project != null;
		}

		public boolean wasPlainXml() {
			return wasPlainXml;
		}
	}

	/**
	 * Attempts to recover a Project from a POD file's embedded XML trailer
	 * or from a plain XML file.
	 *
	 * @param file the POD file to read
	 * @return a RecoveryResult containing the recovered project or the failure cause
	 */
	public static RecoveryResult recoverFromFile(File file) {
		try (FileInputStream fin = new FileInputStream(file)) {
			return recoverFromStream(fin, file.getAbsolutePath());
		} catch (IOException e) {
			logger.log(Level.WARNING, "Failed to open POD file for XML recovery: " + file, e);
			return RecoveryResult.failure(e);
		}
	}

	/**
	 * Attempts to recover a Project from a POD input stream.
	 *
	 * @param in the input stream positioned at the start of the POD file
	 * @param fileName the file name for logging and importer configuration
	 * @return a RecoveryResult containing the recovered project or the failure cause
	 */
	public static RecoveryResult recoverFromStream(InputStream in, String fileName) {
		Objects.requireNonNull(in, "input stream");
		Objects.requireNonNull(fileName, "fileName");

		BufferedInputStream bufferedIn = new BufferedInputStream(in);
		byte[] separatorBytes = PodFormatIdentifiers.EMBEDDED_XML_SEPARATOR.getBytes(StandardCharsets.US_ASCII);
		byte[] xmlStartBytes = XML_FILE_START.getBytes(StandardCharsets.US_ASCII);

		// First, scan for the embedded XML separator or plain XML start
		boolean foundSeparator = false;
		boolean foundPlainXml = false;
		int bufSize = Math.max(100, separatorBytes.length);
		byte[] buf = new byte[bufSize];
		int keyPos = 0;

		try {
			bufferedIn.mark(bufSize);
			int n;
			boolean first = true;
			while ((n = bufferedIn.read(buf, 0, bufSize)) != -1) {
				if (first && n > xmlStartBytes.length) {
					boolean matches = true;
					for (int i = 0; i < xmlStartBytes.length; i++) {
						if (xmlStartBytes[i] != buf[i]) {
							matches = false;
							break;
						}
					}
					if (matches) {
						foundPlainXml = true;
						break;
					}
				}
				for (int i = 0; i < n; i++) {
					if (separatorBytes[keyPos] == buf[i]) {
						if (keyPos == separatorBytes.length - 1) {
							foundSeparator = true;
							bufferedIn.reset();
							bufferedIn.read(buf, 0, i + 1); // consume up to and including separator
							break;
						} else {
							keyPos++;
						}
					} else {
						keyPos = 0;
					}
				}
				if (foundSeparator) break;
				bufferedIn.mark(bufSize);
				first = false;
			}

			if (!foundSeparator && !foundPlainXml) {
				return RecoveryResult.failure(new IOException("No embedded XML separator or plain XML found in POD file"));
			}

			// Now load the XML using the Microsoft Project importer
			LoadOptions opt = new LoadOptions();
			opt.setFileName(fileName);
			opt.setLocal(true);
			opt.setSync(false); // we'll handle synchronous loading here
			opt.setImporter(LocalSession.MICROSOFT_PROJECT_IMPORTER);
			opt.setFileInputStream(bufferedIn);

			SessionImporter importer = LocalSession.getImporter(LocalSession.MICROSOFT_PROJECT_IMPORTER);
			if (importer == null) {
				return RecoveryResult.failure(new IOException("No Microsoft Project importer provider available"));
			}

			importer.setFileName(fileName);
			importer.setFileInputStream(bufferedIn);
			importer.setProjectFactory(com.microproject.model.task.ProjectFactory.getInstance());

			// Create a project for the importer to populate
			com.microproject.undo.DataFactoryUndoController undoController = new com.microproject.undo.DataFactoryUndoController();
			com.microproject.model.resource.ResourcePool resourcePool = com.microproject.model.resource.ResourcePoolFactory.getInstance().createResourcePool("", undoController);
			resourcePool.setLocal(true);
			com.microproject.model.task.Project project = com.microproject.model.task.Project.createProject(resourcePool, undoController);
			importer.setProject(project);

			// Load the project synchronously
			Project loadedProject = importer.loadProject(bufferedIn);
			if (loadedProject == null) {
				return RecoveryResult.failure(new IOException("XML importer returned no project"));
			}

			return RecoveryResult.success(loadedProject, foundPlainXml);

		} catch (Exception e) {
			logger.log(Level.WARNING, "Failed to recover project from POD XML: " + fileName, e);
			return RecoveryResult.failure(e);
		}
	}

	/**
	 * Checks if a file appears to be a plain XML file (not a POD with embedded XML).
	 *
	 * @param file the file to check
	 * @return true if the file starts with "<?xml"
	 */
	public static boolean isPlainXmlFile(File file) {
		try (FileInputStream fin = new FileInputStream(file)) {
			byte[] xmlStartBytes = XML_FILE_START.getBytes(StandardCharsets.US_ASCII);
			byte[] buf = new byte[xmlStartBytes.length];
			int read = fin.read(buf);
			return read == xmlStartBytes.length && java.util.Arrays.equals(buf, xmlStartBytes);
		} catch (IOException e) {
			return false;
		}
	}
}
