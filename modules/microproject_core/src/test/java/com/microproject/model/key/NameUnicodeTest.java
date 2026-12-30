/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.key;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;

import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.testsupport.OpenedProjectContext;

class NameUnicodeTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    private static final String JAPANESE = "𠮷";
    private Project project() {
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool("Name tests", undo), undo);
        project.initialize(false, false);
        return opened.open(project);
    }
    static Stream<Arguments> names() {
        return Stream.of(
            Arguments.of("ASCII", "A".repeat(256), "A".repeat(255)),
            Arguments.of("BMP", "長".repeat(256), "長".repeat(255)),
            Arguments.of("supplementary fits", "長".repeat(253) + JAPANESE, "長".repeat(253) + JAPANESE),
            Arguments.of("supplementary fits before suffix", "長".repeat(253) + JAPANESE + "尾", "長".repeat(253) + JAPANESE),
            Arguments.of("supplementary crosses cutoff", "長".repeat(254) + JAPANESE, "長".repeat(254)),
            Arguments.of("supplementary beyond cutoff", "長".repeat(255) + JAPANESE, "長".repeat(255)),
            Arguments.of("all supplementary", JAPANESE.repeat(128), JAPANESE.repeat(127))
        );
    }
    @ParameterizedTest(name="{0}")
    @MethodSource("names")
    void allModelNameOwnersKeepCompleteCodePoints(String description, String input, String expected) {
        var project = project();
        var task = project.createScriptedTask();
        var resource = project.getResourcePool().newResourceInstance();
        task.setName(input);
        project.setName(input);
        resource.setName(input);
        assertAll(
            () -> assertEquals(expected, task.getName(), "task"),
            () -> assertEquals(expected, project.getName(), "project"),
            () -> assertEquals(expected, resource.getName(), "resource")
        );
    }
    @Test
    void generatedResourceInitialIsFirstCompleteCodePointAndExplicitInitialsStayUnchanged() {
        var resource = project().getResourcePool().newResourceInstance();
        resource.setName(JAPANESE + "田");
        assertEquals(JAPANESE, resource.getInitials());
        resource.setInitials("KT");
        resource.setName(JAPANESE + "野");
        assertEquals("KT", resource.getInitials());
        resource.setInitials("");
        resource.setName("森");
        assertEquals("森", resource.getInitials());
    }
    @Test
    void keyRetainsNullAndEmptyForCallersThatPermitThem() {
        var key = new HasKeyImpl(null, 42L);
        key.setName(null);
        assertNull(key.getName());
        key.setName("");
        assertEquals("", key.getName());
        // Truncation should not reinterpret unrelated pre-existing malformed input.
        String malformed = "長".repeat(254) + "\uD842" + "尾";
        key.setName(malformed);
        assertEquals("長".repeat(254) + "\uD842", key.getName());
    }
}
