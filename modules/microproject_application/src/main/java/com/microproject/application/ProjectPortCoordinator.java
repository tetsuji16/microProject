/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.application;

import java.nio.file.Path;
import java.util.Objects;
import java.util.List;

import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.port.ExportPort;
import com.microproject.port.ImportPort;
import com.microproject.port.PortDiagnostic;
import com.microproject.port.PortRegistry;
import com.microproject.port.PortResult;
import com.microproject.session.LocalSession;
import com.microproject.session.ProjectExportTargetPolicy;
import com.microproject.util.FilePathUtils;

/**
 * Application-layer mediator for typed import/export ports.  UI and model code
 * depend only on this mediator and never construct exchange adapters directly.
 */
public final class ProjectPortCoordinator {
	private final PortRegistry registry;

	public ProjectPortCoordinator() {
		this(LocalSession.getPortRegistry());
	}

	public ProjectPortCoordinator(PortRegistry registry) {
		this.registry = Objects.requireNonNull(registry, "registry");
	}

	public PortResult<Project> importProject(String formatKey, Path source) {
		if (source == null) return failure("IMPORT_ARGUMENT", "Import source is required");
		ImportPort port = lookupImport(formatKey);
		if (port == null) return failure("IMPORT_PROVIDER_MISSING", "No import provider for format: " + formatKey);
		return port.importProject(new ImportPort.ImportRequest(source, ProjectFactory.getInstance()));
	}

	public PortResult<Path> exportProject(String formatKey, Project project, Path target) {
		return writeProject(formatKey, project, target, false);
	}

	/** Exports as the project's save: the project is marked saved only if no edit raced the export. */
	public PortResult<Path> saveProject(String formatKey, Project project, Path target) {
		return writeProject(formatKey, project, target, true);
	}

	private PortResult<Path> writeProject(String formatKey, Project project, Path target, boolean markSaved) {
		if (project == null || target == null) return failure("EXPORT_ARGUMENT", "Project and export target are required");
		ExportPort port = lookupExport(formatKey);
		if (port == null) return failure("EXPORT_PROVIDER_MISSING", "No export provider for format: " + formatKey);
		ExportPort.ExportRequest request = new ExportPort.ExportRequest(target, markSaved);
		var invalid = ProjectExportTargetPolicy.validate(formatKey, request);
		if (invalid.isPresent())
			return PortResult.failure(invalid.get());
		if (project.isContentUncertain() && FilePathUtils.sameFileIdentity(target.toString(), project.getFileName()))
			return failure("EXPORT_CONTENT_UNCERTAIN", "The file keeps the last good state of a project that could not be restored");
		ProjectFactory factory = ProjectFactory.getInstance();
		var reservation = factory.tryReserveSaveTargets(List.of(
			new com.microproject.model.task.LocalProjectFileAdmission.SaveTarget(project, target.toString())));
		if (!reservation.acquired()) {
			factory.warnSaveTargetAdmissionConflict(reservation);
			return failure("SAVE_TARGET_OPEN", "The export target is open in another project document");
		}
		try {
			return port.exportProject(project, request);
		} finally {
			reservation.lease().close();
		}
	}

	private ImportPort lookupImport(String key) {
		if (key == null || key.isBlank()) return null;
		return registry.importPort(key);
	}

	private ExportPort lookupExport(String key) {
		if (key == null || key.isBlank()) return null;
		return registry.exportPort(key);
	}

	private static <T> PortResult<T> failure(String code, String message) {
		return PortResult.failure(new PortDiagnostic(PortDiagnostic.Severity.ERROR, code, message, ""));
	}
}
