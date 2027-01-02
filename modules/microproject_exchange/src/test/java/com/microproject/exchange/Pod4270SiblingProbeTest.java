/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.jupiter.api.Test;
import com.microproject.model.task.*;
import com.microproject.model.assignment.*;
import com.microproject.model.resource.Resource;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.i18n.Messages;
import com.microproject.model.dependency.Dependency;

class Pod4270SiblingProbeTest {
    @Test
    void compareAllOtherFrozenTasksAndAssignments() throws Exception {
        String expected = System.getProperty("qa.expectedLocale");
        if (expected != null) assertEquals(expected, Locale.getDefault().getLanguage());
        System.out.println("QA4270 locale="+Locale.getDefault().getLanguage()+" testTimeZone="+System.getProperty("microproject.testTimeZone"));
        File source = fixture();
        byte[] original = Files.readAllBytes(source.toPath());
        Project project = load(source);
        receipts("LOAD",project);
        var bytes = new ByteArrayOutputStream();
        assertTrue(new MpoFileImporter().saveProject(project,bytes));
        var reader = new MpoFileImporter();
        reader.setProjectFactory(ProjectFactory.getInstance());
        receipts("REOPEN",reader.loadProject(new ByteArrayInputStream(bytes.toByteArray())));
        assertArrayEquals(original,Files.readAllBytes(source.toPath()));
    }

    @Test
    void probe4304WithRealEightHourAllocationToScopeCheck() throws Exception {
        File source = fixture();
        byte[] original = Files.readAllBytes(source.toPath());
        Project project = load(source);
        var task = (NormalTask) project.getTaskList().stream().filter(t -> "Scope check".equals(t.getName())).findFirst().orElseThrow();
        var worker = project.getResourcePool().newResourceInstance();
        worker.setName("B4304 new worker");
        var allocation = AssignmentService.getInstance().newAssignment(task,worker,1D,0L,this,true);
        allocation.setWork(8L * 3600000L,null);
        project.recalculate();
        long work = allocation.getWork(null);
        System.out.println("POD4304 before task=Scope check newWorker=true work="+work+" projectStart="+project.getStart()
            +" taskStart="+task.getStart()+" taskEnd="+task.getEnd());
        assertEquals(8L * 3600000L, work, "probe requires an actual eight-hour assignment");
        var bytes = new ByteArrayOutputStream();
        try {
            assertTrue(new MpoFileImporter().saveProject(project,bytes));
            var reader = new MpoFileImporter();
            reader.setProjectFactory(ProjectFactory.getInstance());
            var reopened = reader.loadProject(new ByteArrayInputStream(bytes.toByteArray()));
            var target = (NormalTask) reopened.getTaskList().stream().filter(t -> "Scope check".equals(t.getName())).findFirst().orElseThrow();
            for(Object value: target.getAssignments()){
                var row=(Assignment)value;
                if("B4304 new worker".equals(row.getResource().getName()))
                    System.out.println("POD4304 reopened task=Scope check work="+row.getWork(null)+" projectStart="+reopened.getStart()
                        +" taskStart="+target.getStart()+" taskEnd="+target.getEnd());
            }
        } catch (Exception failed) {
            System.out.println("POD4304 save/reopen exception "+failed);
        }
        assertArrayEquals(original, Files.readAllBytes(source.toPath()));
    }

    private static Project load(File source) throws Exception {
        var reader=new LocalFileImporter();
        reader.setFileName(source.getAbsolutePath());
        reader.setProjectFactory(ProjectFactory.getInstance());
        reader.importFile();
        assertNotNull(reader.getProject());
        return reader.getProject();
    }

    private static File fixture() {
        for(String prefix: List.of("samples/","../samples/","../../samples/")) {
            File f=new File(prefix+"June_1_sample.pod");
            if(f.isFile()) return f;
        }
        throw new AssertionError("POD fixture missing");
    }

    private static void receipts(String phase, Project project) {
        System.out.println("POD4270-SIBLING "+phase+" projectStart="+project.getStart()+" resourceNames="+project.getResourcePool().getResourceList().stream().map(Resource::getName).toList());
        var tasks=project.getTaskOutlineIterator();
        while(tasks.hasNext()) {
            var task=(NormalTask)tasks.next();
            if("Kickoff".equals(task.getName())) continue;
            var rows=new ArrayList<String>();
            for(Object value:task.getAssignments()) {
                var row=(Assignment)value;
                var resource=row.getResource();
                String name=resource.getName();
                if(resource==ResourceImpl.getUnassignedInstance() || resource.getUniqueId()==-65535L){
                    assertSame(ResourceImpl.getUnassignedInstance(),resource);
                    assertEquals(-65535L,resource.getUniqueId());
                    assertEquals(Messages.getString("Text.Unassigned"),name);
                    name="Unassigned";
                }
                rows.add(name+"|"+row.getUnits()+"|"+row.getStart()+"|"+row.getEnd()+"|"+row.getWork(null)+"|"+row.getActualWork(null)+"|"+row.getRemainingWork());
            }
            var links=new ArrayList<String>();
            for(Object value:task.getPredecessorList()) {
                var link=(Dependency)value;
                links.add(((Task)link.getPredecessor()).getName()+"|"+link.getDependencyType()+"|"+link.getLag());
            }
            System.out.println("POD4270-SIBLING "+phase+" task="+task.getName()+" parent="+(task.getWbsParentTask()==null?"":task.getWbsParentTask().getName())
                +" start="+task.getStart()+" end="+task.getEnd()+" duration="+task.getDuration()+" actualStart="+task.getActualStart()+" actualEnd="+task.getActualFinish()
                +" percent="+task.getPercentComplete()+" work="+task.getWork(null)+" links="+links+" rows="+rows);
        }
    }
}
