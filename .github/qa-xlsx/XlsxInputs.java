// Temporary candidate test fixtures only. Uses the same source jars as the packaged application.
import com.microproject.model.assignment.AssignmentService;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.options.CalendarOption;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.schedule.ccpm.CriticalChainService;
import java.nio.file.*;
import java.time.*;
import java.util.ArrayList;
public class XlsxInputs {
    public static void main(String[] args) throws Exception {
        var root = Path.of(args[0]);
        if (!Files.isDirectory(root)) throw new IllegalArgumentException("Missing private test workspace");
        for (String kind : new String[]{"small", "large", "ccpm"}) {
            boolean large = kind.equals("large");
            var data = new XlsxInputs().project(large ? 1000 : 4, large ? 50 : 2);
            if (kind.equals("ccpm")) {
                data.getOrCreateTransientDocumentState(CriticalChainService.Settings.class,
                    CriticalChainService.Settings::new).setBufferFraction(0.42);
            }
            data.recalculate();
            var target = root.resolve(kind + ".mpo");
            try (var out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                if (!new MpoFileImporter().saveProject(data, out)) throw new AssertionError(kind);
            }
            try (var in = Files.newInputStream(target)) {
                var reopened = new MpoFileImporter().loadProject(in);
                if (reopened.getTaskList().size() != (large ? 1000 : 4)) throw new AssertionError("Input count: " + kind);
                if (kind.equals("ccpm") && new CriticalChainService().findSettings(reopened).getBufferFraction() != 0.42)
                    throw new AssertionError("Input settings missing");
            }
            System.out.println("QA input ready " + kind + ": " + Files.size(target) + " bytes");
        }
        System.exit(0);
    }
    private Project project(int count, int resourceCount) throws Exception {
        var undo = new DataFactoryUndoController();
        var pool = ResourcePool.createRourcePool("XLSX audit", undo);
        var project = Project.createProject(pool, undo);
        project.setMaster(true);
        project.setLocal(true);
        project.initialize(false, false);
        var calendar = CalendarService.getInstance().getStandardBasedInstance();
        calendar.setName("Audit work calendar");
        project.setBaseCalendar(calendar);
        long start = LocalDate.of(2025, 6, 2).atTime(8, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        project.setStart(start);
        project.setStartConstraint(start);
        var resources = new ArrayList<ResourceImpl>();
        for (int i = 0; i < resourceCount; i++) {
            var resource = pool.newResourceInstance();
            resource.setName("Audit resource " + i);
            resources.add(resource);
        }
        long day = CalendarOption.getInstance().getMillisPerDay();
        for (int i = 0; i < count; i++) {
            var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
            task.setName("Audit task " + i);
            task.setDuration((1 + i % 5) * day);
            AssignmentService.getInstance().newAssignment(task, resources.get(i % resourceCount), 1D, 0L, this);
            if (!task.hasRealAssignments()) throw new AssertionError(task.getName());
        }
        return project;
    }

}
