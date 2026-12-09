/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.session;

import java.util.Optional;

import com.microproject.port.ExportPort.ExportRequest;
import com.microproject.port.PortDiagnostic;

/** Ordinary typed saves use the same filename policy as LocalSession, never its recovery writers. */
public final class ProjectExportTargetPolicy {
	private ProjectExportTargetPolicy() {
	}

	public static boolean hasUserWriter(String formatKey) {
		return LocalSession.MPO_PROJECT_IMPORTER.equals(formatKey) || LocalSession.MICROSOFT_PROJECT_IMPORTER.equals(formatKey);
	}

	/** Validates lexical target and declared format without opening the path or creating directories. */
	public static Optional<PortDiagnostic> validate(String formatKey, ExportRequest request) {
		String target = request.target().toString();
		String expected;
		try {
			expected = LocalSession.resolveUserSaveImporter(target);
		} catch (IllegalArgumentException unsupported) {
			return invalid(target, unsupported.getMessage());
		}
		// The writer ignores a leading dot with no filename stem. In particular,
		// a bare .xlsx must not reach the Microsoft writer's default XML path.
		if (!FileHelper.isFileNameAllowed(target, true) || FileHelper.getFileExtension(target) == null)
			return invalid(target, "The file extension is not supported for project export");
		if (!expected.equals(formatKey))
			return invalid(target, "The target extension does not match the requested export format");
		if (request.markSaved() && FileHelper.isExportOnlyFile(target))
			return invalid(target, "This format can export data but cannot be used as the project's save");
		return Optional.empty();
	}

	private static Optional<PortDiagnostic> invalid(String target, String message) {
		return Optional.of(new PortDiagnostic(PortDiagnostic.Severity.ERROR, "EXPORT_FORMAT", message, target));
	}
}
