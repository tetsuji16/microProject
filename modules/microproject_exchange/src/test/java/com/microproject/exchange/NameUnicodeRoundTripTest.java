/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class NameUnicodeRoundTripTest {
    @RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
    private Project project() {
        var undo = new DataFactoryUndoController();
        var project = Project.createProject(ResourcePool.createRourcePool("Name round trip", undo), undo);
        project.initialize(false, false);
        return opened.open(project);
    }
    private Project reopen(Project project) throws Exception {
        var out = new ByteArrayOutputStream();
        assertTrue(new MpoFileImporter().saveProject(project, out));
        var reader = new MpoFileImporter();
        reader.setProjectFactory(ProjectFactory.getInstance());
        return opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
    }
    static Stream<Arguments> names() {
        return Stream.of(
            Arguments.of("crossing", "長".repeat(254) + "𠮷", "長".repeat(254)),
            Arguments.of("fits", "長".repeat(253) + "𠮷", "長".repeat(253) + "𠮷"),
            Arguments.of("BMP", "長".repeat(256), "長".repeat(255))
        );
    }

    @ParameterizedTest(name="{0}")
    @MethodSource("names")
    void nameBoundarySurvivesMpoSaveAndOpen(String description, String input, String expected) throws Exception {
        var project = project();
        project.setName(input);
        var task = (Task) project.createLocalTaskNode(null).getImpl();
        task.setName(input);
        var resource = project.getResourcePool().createScriptedResource();
        resource.setName(input);
        var reopened = reopen(project);
        assertEquals(expected, reopened.getName());
        assertEquals(expected, reopened.getTaskList().getFirst().getName());
        assertEquals(expected, reopened.getResourcePool().getResourceList().stream()
            .filter(r -> !((ResourceImpl) r).isDefault()).findFirst().orElseThrow().getName());
    }
    @Test
    void supplementaryResourceInitialSurvivesMpoSaveAndOpen() throws Exception {
        var project = project();
        var resource = (ResourceImpl)project.getResourcePool().createScriptedResource();
        resource.setName("𠮷田");
        var explicit = (ResourceImpl) project.getResourcePool().createScriptedResource();
        explicit.setInitials("KT");
        explicit.setName("𠮷野");
        var reopened = reopen(project);
        var saved = (ResourceImpl) reopened.getResourcePool().getResourceList().stream()
            .filter(r -> "𠮷田".equals(r.getName())).findFirst().orElseThrow();
        var savedExplicit = (ResourceImpl) reopened.getResourcePool().getResourceList().stream()
            .filter(r -> "𠮷野".equals(r.getName())).findFirst().orElseThrow();
        assertEquals("𠮷", saved.getInitials());
        assertEquals("KT", savedExplicit.getInitials());
    }
}
