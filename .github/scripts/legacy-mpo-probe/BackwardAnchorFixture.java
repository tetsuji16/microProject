/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.task.NormalTask;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.TaskSheetScheduleWorkflow;
import com.microproject.undo.DataFactoryUndoController;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Creates the read-only acceptance input from public writer APIs, not from live user files. */
public class BackwardAnchorFixture {
    private static final long HOUR = 3_600_000L;
    private static final List<String> DAYS = List.of("06-17", "06-24", "07-01");
    private static long date(String day) { return Instant.parse("2030-" + day + "T08:00:00Z").toEpochMilli(); }
    public static void main(String[] args) throws Exception {
        var file = Path.of(args[0]).toAbsolutePath();
        if (Files.exists(file)) throw new IllegalStateException("Fixture must not overwrite an existing file");
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("Local", undo);
        pool.setLocal(true);
        var project = Project.createProject(pool, undo);
        try {
            project.initialize(false, false);
            project.setName("Backward Anchor QA");
            project.setLocal(true);
            project.setStartDate(date("06-03"));
            var base = project.createScriptedTask();
            base.setName("Backward QA Base");
            base.setDuration(2 * HOUR);
            var anchor = date("07-31") + 9 * HOUR;
            project.setForward(false);
            project.setFinishDate(anchor);
            project.recalculate();
            var tasks = new ArrayList<NormalTask>();
            for (int i = 0; i < DAYS.size(); i++) {
                var task = project.createScriptedTask();
                task.setName("Backward QA T" + (i + 1));
                tasks.add(task);
                TaskSheetScheduleWorkflow.apply(task, "Field.duration", 2 * HOUR);
                TaskSheetScheduleWorkflow.apply(task, "Field.start", date(DAYS.get(i)));
                if (task.getStart() != date(DAYS.get(i)) || task.getEnd() != date(DAYS.get(i)) + 2 * HOUR)
                    throw new IllegalStateException("Fixture assignment date is wrong before write: " + task.getName());
            }
            DependencyService.getInstance().newDependency(tasks.get(0), tasks.get(1), DependencyType.Kind.FS, 0L, null);
            project.recalculate();
            for (int i = 0; i < tasks.size(); i++) {
                long start = date(DAYS.get(i));
                if (tasks.get(i).getStart() != start || tasks.get(i).getEnd() != start + 2 * HOUR)
                    throw new IllegalStateException("The FS fixture prerequisite shifted task " + (i + 1)
                        + " to " + Instant.ofEpochMilli(tasks.get(i).getStart()));
            }
            if (project.isForward() || project.getFinishDate() != anchor || project.getEnd() == anchor)
                throw new IllegalStateException("Fixture did not distinguish the backward input from the calculated finish");
            var writer = new MpoFileImporter();
            writer.setProject(project);
            writer.setFileName(file.toString());
            writer.exportFile();
            if (!writer.markSavedAfterConfirmation(project))
                throw new IllegalStateException("Fixture writer did not confirm the archive");
        } finally {
            project.dispose();
        }
    }
}

