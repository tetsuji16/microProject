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
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongFunction;
import java.util.function.Supplier;
import java.util.function.ToLongBiFunction;
import java.util.zip.ZipFile;

import com.microproject.collaboration.CollaborationMetadataStore;
import com.microproject.model.task.Project;
import com.microproject.port.ProjectInspectionProvider;
import com.microproject.session.FileHelper;
import com.microproject.session.LoadOptions;
import com.microproject.util.OpenProjectFileIdentity;

public final class ProjectLoadWorkflow {
	private ProjectLoadWorkflow() {
	}

	public static ProjectInspectionProvider inspection() {
		return ServiceLoader.load(ProjectInspectionProvider.class).findFirst()
			.orElseThrow(() -> new IllegalStateException("Missing project inspection provider"));
	}

	public sealed interface OpenPreparation permits Prepared, Rejected { }
	public record Prepared(LoadOptions options) implements OpenPreparation { }
	public record Rejected(Exception cause) implements OpenPreparation { }

	public static OpenPreparation prepareStandaloneOpen(String fileName, OpenProjectFileIdentity identity,
			boolean explicitFileChooserOpen, Supplier<String> userKey,
			ToLongBiFunction<String, OpenProjectFileIdentity> register) {
		Exception failure = preflightStandaloneFile(fileName);
		if (failure != null)
			return new Rejected(failure);

		LoadOptions options = prepareLoadOptions(fileName, userKey.get());
		options.setRequestedFileIdentity(identity);
		options.setExplicitFileChooserOpen(explicitFileChooserOpen);
		options.setId(register.applyAsLong(fileName, identity));
		return new Prepared(options);
	}

	public static Project restoreWorkspaceProject(long projectId, LongFunction<Project> find,
			Function<LoadOptions, Project> open) {
		Project existing = find.apply(projectId);
		if (existing != null) return existing;
		LoadOptions options = new LoadOptions();
		options.setId(projectId);
		options.setSync(true);
		return open.apply(options);
	}

	public static Project initializeRecovery(Project project, String originalFileName, Consumer<Project> initialize) {
		if (project == null) return null;
		// The snapshot does not prove the previous alias' target in this process.
		project.setOpenedFileIdentity(null);
		project.setFileName(originalFileName);
		project.setGroupDirty(true);
		if (originalFileName != null) initialize.accept(project);
		return project;
	}

	public static LoadOptions prepareRecoveryLoad(Path snapshot, String userKey) {
		LoadOptions options = prepareLoadOptions(snapshot.toString(), userKey);
		options.setBindOpenedFileIdentity(false);
		return options;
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

	/** Validates the local path and, for MPO, its archive container before submitting a load. */
	public static Exception preflightStandaloneFile(String fileName) {
		if (fileName == null)
			return null;
		try {
			Path path = Path.of(fileName);
			if (!FileHelper.isMpoFile(fileName))
				return null;
			if (!Files.exists(path))
				return new NoSuchFileException(fileName);
			try (ZipFile _ = new ZipFile(path.toFile())) {
				return null;
			}
		} catch (InvalidPathException | IOException exception) {
			return exception;
		}
	}
}
