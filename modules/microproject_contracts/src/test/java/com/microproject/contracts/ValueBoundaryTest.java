// MIT License
// Copyright (c) 2026 microProject
package com.microproject.contracts;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ValueBoundaryTest {
	@Test void contractsHaveNoApplicationOrDesktopDependencies() {
		var types = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
				.importPackages("com.microproject");
		classes().should().onlyDependOnClassesThat().resideInAnyPackage(
				"java.lang..", "java.util..", "com.microproject.model.gantt",
				"com.microproject.schedule.ccpm", "com.microproject.ui.view.spreadsheet.command").check(types);
	}
}
