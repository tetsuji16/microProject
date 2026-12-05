/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class PortApiTest {
	@Test
	void artifactLifecycleRegistryRejectsDuplicateFormatKeys() {
		PortRegistry registry = new PortRegistry();
		ProjectArtifactLifecyclePort port = new ProjectArtifactLifecyclePort() {
			public String formatKey() { return "mpo"; }
			public void setWorkspaceRoot(Path root) { }
			public void close(com.microproject.model.task.Project project) { }
			public void closeAll() { }
		};
		registry.registerArtifactLifecycle(port);
		assertEquals(port, registry.artifactLifecycle("mpo"));
		assertThrows(IllegalStateException.class, () -> registry.registerArtifactLifecycle(port));
		assertEquals(null, registry.artifactLifecycle("missing"));
	}

	@Test
	void registryRejectsUnknownAndDuplicatePorts() {
		PortRegistry registry = new PortRegistry();
		ImportPort port = new ImportPort() {
			public String formatKey() { return "pod"; }
			public PortResult<com.microproject.model.task.Project> importProject(ImportRequest request) { return PortResult.success(null); }
		};
		registry.registerImport(port);
		assertEquals(port, registry.importPort("pod"));
		assertThrows(IllegalStateException.class, () -> registry.registerImport(port));
		assertEquals(null, registry.importPort("unknown"));
	}

	@Test
	void requestAndDiagnosticsAreImmutableAndStructured() {
		ImportPort.ImportRequest request = new ImportPort.ImportRequest(Path.of("plan.pod"),
				com.microproject.model.task.ProjectFactory.getInstance());
		assertTrue(request.source().isAbsolute(), "the request must hold an absolute source path");
		assertEquals(Path.of("plan.pod").toAbsolutePath().normalize(), request.source());
		assertSame(com.microproject.model.task.ProjectFactory.getInstance(), request.projectFactory());
		PortResult<Void> result = PortResult.failure(new PortDiagnostic(PortDiagnostic.Severity.ERROR,
				"FORMAT_UNSUPPORTED", "Unsupported format", "plan.xyz"));
		assertFalse(result.succeeded());
		assertThrows(UnsupportedOperationException.class,
				() -> result.diagnostics().add(new PortDiagnostic(PortDiagnostic.Severity.WARNING, "x", "x", "")));
	}
}
