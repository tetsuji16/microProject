package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class Milestone24hWorkTest {
    private static final long WORK_24H = 24L * 3_600_000L;
    private static final long START = Instant.parse("2026-06-08T08:00:00Z").toEpochMilli();
    private static final String MILESTONE = "Acceptance gate";

    private enum Format { MPO, MSPDI }

    @ParameterizedTest
    @EnumSource(Format.class)
    void taskMarkedAsMilestoneWith24hDurationKeepsItsWork(Format format) throws Exception {
        DataFactoryUndoController undo = new DataFactoryUndoController();
        Project project = Project.createProject(ResourcePool.createRourcePool("milestone import", undo), undo);
        project.initialize(false, false);
        OpenedProjectContext opened = new OpenedProjectContext();
        opened.open(project);
        project.setStart(START);
        project.setStartConstraint(START);
        NormalTask milestone = (NormalTask) project.createLocalTaskNode(null).getImpl();
        milestone.setName(MILESTONE);
        milestone.setDuration(WORK_24H);
        milestone.setMarkTaskAsMilestone(true);
        project.recalculate();
        
        System.out.println("Before save:");
        System.out.println("  Duration: " + milestone.getDurationMillis() / 3_600_000L + "h");
        System.out.println("  Work: " + milestone.getWork(null) / 3_600_000L + "h");
        System.out.println("  isMilestone: " + milestone.isMilestone());
        System.out.println("  isNormal: " + milestone.isNormal());
        System.out.println("  hasRealAssignments: " + milestone.hasRealAssignments());
        
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (format == Format.MPO) {
            assertTrue(new MpoFileImporter().saveProject(project, out));
            MpoFileImporter reader = new MpoFileImporter();
            reader.setProjectFactory(ProjectFactory.getInstance());
            Project loaded = opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
            NormalTask reloaded = loaded.getTaskList().stream()
                .filter(task -> MILESTONE.equals(task.getName()))
                .map(NormalTask.class::cast)
                .findFirst().orElseThrow();
            
            System.out.println("After MPO reload:");
            System.out.println("  Duration: " + reloaded.getDurationMillis() / 3_600_000L + "h");
            System.out.println("  Work: " + reloaded.getWork(null) / 3_600_000L + "h");
            System.out.println("  isMilestone: " + reloaded.isMilestone());
            System.out.println("  isNormal: " + reloaded.isNormal());
            System.out.println("  hasRealAssignments: " + reloaded.hasRealAssignments());
            
            assertEquals(WORK_24H, reloaded.getWork(null), "Work should be preserved for 24h milestone");
            assertEquals(WORK_24H, reloaded.getDurationMillis(), "Duration should be preserved");
        } else {
            new MSPDISerializer().saveProjectOrThrow(project, out);
            MicrosoftImporter reader = new MicrosoftImporter();
            reader.setFileName("milestones.xml");
            reader.setProjectFactory(ProjectFactory.getInstance());
            Project loaded = opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
            NormalTask reloaded = loaded.getTaskList().stream()
                .filter(task -> MILESTONE.equals(task.getName()))
                .map(NormalTask.class::cast)
                .findFirst().orElseThrow();
            
            System.out.println("After MSPDI reload:");
            System.out.println("  Duration: " + reloaded.getDurationMillis() / 3_600_000L + "h");
            System.out.println("  Work: " + reloaded.getWork(null) / 3_600_000L + "h");
            System.out.println("  isMilestone: " + reloaded.isMilestone());
            System.out.println("  isNormal: " + reloaded.isNormal());
            System.out.println("  hasRealAssignments: " + reloaded.hasRealAssignments());
            
            assertEquals(WORK_24H, reloaded.getWork(null), "Work should be preserved for 24h milestone");
            assertEquals(WORK_24H, reloaded.getDurationMillis(), "Duration should be preserved");
        }
    }
}
