/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.exchange.mpx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.mpxj.Duration;
import org.mpxj.ProjectFile;
import org.mpxj.TimeUnit;
import org.mpxj.mspdi.MSPDIWriter;

import com.microproject.exchange.MicrosoftImporter;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.resource.ResourceImpl;
import com.microproject.model.resource.ResourceType;
import com.microproject.model.task.DocumentAdmission;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.testsupport.OpenedProjectContext;

/** The amounts of a cost resource without a rate, which Microsoft Project keeps on each assignment (#3290). */
class CostResourceAmountImportTest {
	private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 3, 2, 8, 0);
	private static final LocalDateTime FRIDAY = LocalDateTime.of(2026, 3, 6, 17, 0);
	/** Task name, cost, actual cost, fixed cost of the task.  An actual cost is the share of the week gone by. */
	private static final Object[][] TASKS = {
		{ "Planned", 500.0D, 0.0D, 0.0D },
		{ "Started", 800000.40D, 400000.20D, 25.0D },
		{ "Done", 300.0D, 300.0D, 0.0D },
		{ "Quarter", 100.0D, 25.0D, 0.0D },
		{ "Free", 0.0D, 0.0D, 10.0D },
	};

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void openingXmlKeepsTheAmounts(@TempDir Path directory) throws Exception {
		Project project = openXml(write(microsoftFile(), directory.resolve("microsoft.xml")));

		assertAmounts(project);

		// The amount is the units, so it stays editable.
		Assignment assignment = (Assignment) tasks(project).getFirst().getAssignments().getFirst();
		assignment.forceUnits(700.0D);
		assertEquals(700.0D, assignment.getCost(null), 0.005D);
	}

	@Test
	void savingToMpoAndXmlKeepsTheAmounts(@TempDir Path directory) throws Exception {
		Project project = openXml(write(microsoftFile(), directory.resolve("microsoft.xml")));

		Path mpo = directory.resolve("saved.mpo");
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(mpo.toString());
		writer.exportFile();
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(mpo.toString());
		reader.importFile();
		opened.open(reader.getProject());
		assertAmounts(reader.getProject());

		Path xml = directory.resolve("saved.xml");
		var xmlWriter = new MicrosoftImporter();
		xmlWriter.setProject(project);
		xmlWriter.setFileName(xml.toString());
		xmlWriter.exportFile();
		assertAmounts(openXml(xml));
	}

	/** An MPP file is read into the same MPXJ model and imported by the same steps. */
	@Test
	void anMppFileGoesTheSameWay() throws Exception {
		ProjectFile source = microsoftFile();
		source.getProjectProperties().setMppFileType(Integer.valueOf(14));
		MspImporter importer = new MspImporter();
		importer.mpxProjectFile = source;

		Project project = load(importer);
		opened.open(project);

		assertAmounts(project);
		assertTrue(importer.getImportWarnings().isEmpty(), () -> String.valueOf(importer.getImportWarnings()));
	}

	@Test
	void saysSoWhenAnAmountCannotBeKept() throws Exception {
		ProjectFile source = microsoftFile();
		// More spent than the whole amount has no place in price times units.
		org.mpxj.ResourceAssignment overrun = source.getResourceAssignments().get(2);
		overrun.setActualCost(Double.valueOf(450.0D));
		MspImporter importer = new MspImporter();
		importer.mpxProjectFile = source;

		load(importer);

		assertTrue(importer.getImportWarnings().stream().anyMatch(warning -> warning.contains("Done (Travel)")),
			() -> String.valueOf(importer.getImportWarnings()));
	}

	/** Keeping an amount must not move what the file says about progress. */
	@Test
	void theAmountsDoNotChangeTheProgressOfTheFile(@TempDir Path directory) throws Exception {
		for (int taskPercent : new int[] { 0, 50, 100 })
			for (double actual : new double[] { 0.0D, 40.0D, 100.0D, 200.0D }) {
				Project without = openXml(write(mixedFile(taskPercent, 0.0D, 0.0D), directory.resolve("without.xml")));
				Project with = openXml(write(mixedFile(taskPercent, 200.0D, actual), directory.resolve("with.xml")));

				assertEquals(progress(without), progress(with), taskPercent + "% task, actual cost " + actual);
			}
	}

	/** An actual cost the progress of the file does not explain is named, and the progress stays. */
	@Test
	void anActualCostThatDoesNotFollowTheProgressIsNamed() throws Exception {
		// The whole amount spent on a half finished task, and an amount spent on a task not started.
		for (Object[] state : new Object[][] { { 50, 200.0D }, { 0, 40.0D } }) {
			MspImporter importer = new MspImporter();
			importer.mpxProjectFile = mixedFile((Integer) state[0], 200.0D, (Double) state[1]);

			Project project = load(importer);
			opened.open(project);

			assertEquals((Integer) state[0] / 100.0D, tasks(project).getLast().getPercentComplete(), 1.0e-6);
			assertTrue(importer.getImportWarnings().stream()
				.anyMatch(warning -> warning.contains("Mixed (Travel): 200.0 / " + state[1])),
				() -> String.valueOf(importer.getImportWarnings()));
		}
	}

	@Test
	void theWarningIsShownOnce() throws Exception {
		List<Object> shown = new ArrayList<>();
		boolean clientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		Alert.setPresenter(new AlertPresenter() {
			@Override public void warn(Object message, Object parent) { shown.add(message); }
			@Override public void error(Object message, Object parent) { }
			@Override public int confirmYesNo(Object message) { return Alert.NO_OPTION; }
			@Override public int confirm(Object message) { return Alert.NO_OPTION; }
			@Override public boolean okCancel(Object message) { return true; }
			@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
		});
		try {
			MspImporter importer = new MspImporter();
			importer.mpxProjectFile = mixedFile(0, 200.0D, 40.0D);
			opened.open(load(importer));

			assertEquals(importer.getImportWarnings(), shown);
			assertEquals(1, shown.size());
		} finally {
			Alert.setPresenter(null);
			Environment.setClientSide(clientSide);
		}
	}

	/** A task with work, and an amount of the cost resource on it. */
	private static ProjectFile mixedFile(int percent, double cost, double actual) {
		ProjectFile file = microsoftFile();
		org.mpxj.Resource travel = file.getResources().stream().filter(r -> "Travel".equals(r.getName()))
			.findFirst().orElseThrow();
		org.mpxj.Resource worker = file.addResource();
		worker.setName("Worker");
		org.mpxj.Task task = file.addTask();
		task.setName("Mixed");
		task.setStart(MONDAY);
		task.setFinish(FRIDAY);
		task.setDuration(Duration.getInstance(5, TimeUnit.DAYS));
		task.setPercentageComplete(Double.valueOf(percent));
		org.mpxj.ResourceAssignment work = task.addResourceAssignment(worker);
		org.mpxj.ResourceAssignment amount = task.addResourceAssignment(travel);
		for (org.mpxj.ResourceAssignment assignment : List.of(work, amount)) {
			assignment.setStart(MONDAY);
			assignment.setFinish(FRIDAY);
			assignment.setUnits(Double.valueOf(100.0D));
		}
		work.setWork(Duration.getInstance(40, TimeUnit.HOURS));
		work.setActualWork(Duration.getInstance(40 * percent / 100.0D, TimeUnit.HOURS));
		work.setRemainingWork(Duration.getInstance(40 - 40 * percent / 100.0D, TimeUnit.HOURS));
		amount.setWork(Duration.getInstance(0, TimeUnit.HOURS));
		amount.setCost(Double.valueOf(cost));
		amount.setActualCost(Double.valueOf(actual));
		amount.setRemainingCost(Double.valueOf(cost - actual));
		if (percent > 0 || actual > 0.0D) {
			task.setActualStart(MONDAY);
			work.setActualStart(MONDAY);
			amount.setActualStart(MONDAY);
		}
		if (percent == 50) {
			LocalDateTime stop = LocalDateTime.of(2026, 3, 4, 12, 0);
			work.setStop(stop);
			amount.setStop(stop);
		}
		if (percent == 100) {
			task.setActualFinish(FRIDAY);
			work.setActualFinish(FRIDAY);
			amount.setActualFinish(FRIDAY);
		}
		return file;
	}

	private static String progress(Project project) {
		NormalTask task = tasks(project).getLast();
		StringBuilder line = new StringBuilder("task " + task.getPercentComplete() + " " + task.getActualStart() + " "
			+ task.getActualFinish() + " " + task.getStop() + " " + task.getDurationMillis() + " " + task.getStart()
			+ " " + task.getEnd());
		for (Object value : task.getAssignments()) {
			Assignment assignment = (Assignment) value;
			if (((ResourceImpl) assignment.getResource()).getResourceTypeKind() == ResourceType.Kind.COST) continue;
			line.append("; work ").append(assignment.getPercentComplete()).append(' ').append(assignment.getActualStart())
				.append(' ').append(assignment.getStop()).append(' ').append(assignment.getWork(null)).append(' ')
				.append(assignment.getActualWork(null));
		}
		return line.toString();
	}

    @Test
    void manualWorkActualCostMustSurviveXmlAndMpo(@TempDir Path directory) throws Exception {
        for (Double amount : java.util.Arrays.asList(173.21D, 0D, null)) {
        String cents = amount == null ? null : java.math.BigDecimal.valueOf(amount).movePointRight(2).toPlainString();
        Path caseDirectory = java.nio.file.Files.createDirectory(directory.resolve(amount == null ? "absent" : "cost-" + amount));
        Path xml = caseDirectory.resolve("manual.xml");
        String body = manualActualCostXml();
        if (cents == null) body = body.replace("<ActualCost>17321</ActualCost>", "").replace("<Cost>17321</Cost>", "");
        else body = body.replace("<ActualCost>17321</ActualCost>", "<ActualCost>" + cents + "</ActualCost>")
            .replace("<Cost>17321</Cost>", "<Cost>" + cents + "</Cost>");
        java.nio.file.Files.writeString(xml, body);
        var independent = new org.mpxj.reader.UniversalProjectReader().read(xml.toFile());
        var original = independent.getResourceAssignments().getFirst();
        assertEquals("ManualCostWorker", original.getResource().getName());
        assertEquals(amount, original.getActualCost(), "independent source actual cost");
        assertEquals(amount, original.getCost(), "independent source total cost");
        var importer = new MspImporter();
        Project project = importer.importProject(xml.toString(), (value, label) -> {});
        opened.open(project);
        Assignment imported = manualCostWorker(project);
        assertTrue(project.isManualActualCostMode());
        assertEquals(amount == null ? 0D : amount, imported.getCost(null), 0.005D);
        assertEquals(0D, imported.getRemainingCost(null), 0.005D);
        assertEquals(amount, imported.getManualActualCost());
        assertEquals(amount == null ? 0D : amount, imported.getActualCost(null), 0.005D);
        Path mpo = caseDirectory.resolve("saved.mpo");
        var writer = new MpoFileImporter();
        writer.setProject(project); writer.setFileName(mpo.toString()); writer.exportFile();
        var reader = new MpoFileImporter();
        reader.setProjectFactory(ProjectFactory.getInstance()); reader.setFileName(mpo.toString()); reader.importFile();
        opened.open(reader.getProject());
        Assignment reopened = manualCostWorker(reader.getProject());
        assertTrue(reader.getProject().isManualActualCostMode());
        assertEquals(amount == null ? 0D : amount, reopened.getCost(null), 0.005D);
        assertEquals(0D, reopened.getRemainingCost(null), 0.005D);
        assertEquals(amount, reopened.getManualActualCost());
        assertEquals(amount == null ? 0D : amount, reopened.getActualCost(null), 0.005D);
        Path out = caseDirectory.resolve("roundtrip.xml");
        var xmlWriter = new MicrosoftImporter();
        xmlWriter.setProject(reader.getProject()); xmlWriter.setFileName(out.toString()); xmlWriter.exportFile();
        var independentlyRead = new org.mpxj.reader.UniversalProjectReader().read(out.toFile());
        assertTrue(independentlyRead.getProjectProperties().getEditableActualCosts());
        var outputRow = independentlyRead.getResourceAssignments().stream()
            .filter(row -> "ManualCostWorker".equals(row.getResource().getName())).findFirst().orElseThrow();
        assertEquals(amount, outputRow.getActualCost());

        // Old files omitted the editable switch; normal rate-based calculation still applies.
        Path oldXml = caseDirectory.resolve("legacy.xml");
        java.nio.file.Files.writeString(oldXml, body.replace("<EditableActualCosts>1</EditableActualCosts>", ""));
        Project automatic = openXml(oldXml);
        assertTrue(!automatic.isManualActualCostMode());
        assertEquals(400D, manualCostWorker(automatic).getActualCost(null), 0.005D);
        }
    }

    @Test
    void unsupportedManualCostsRefuseBeforeAdmissionWithoutChangingSource(@TempDir Path directory) throws Exception {
        String base = manualActualCostXml();
        String row = "<TimephasedData><Type>6</Type><UID>1</UID>"
            + "<Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish>"
            + "<Unit>2</Unit><Value>17321</Value></TimephasedData>";
        String validProfile = base.replace("</Assignment>", row + "</Assignment>");
        String missingDate = validProfile.replace("<Finish>2026-03-02T17:00:00</Finish><Unit>2</Unit>", "<Unit>2</Unit>");
        String mismatchedTask = base.replace("<ActualDuration>PT8H0M0S</ActualDuration><ActualCost>17321</ActualCost>",
            "<ActualDuration>PT8H0M0S</ActualDuration><ActualCost>99900</ActualCost>");
        String mismatchedAssignment = base.replace("<ActualWork>PT8H0M0S</ActualWork><Cost>17321</Cost>",
            "<ActualWork>PT8H0M0S</ActualWork><Cost>99900</Cost>");
        List<String> fixtures = List.of(validProfile, missingDate, mismatchedTask, mismatchedAssignment);
        List<String> expected = List.of("timephased", "timephased", "source 999.0", "source 999.0");
        for (int i = 0; i < fixtures.size(); i++) {
            Path file = directory.resolve("unsupported-" + i + ".xml");
            java.nio.file.Files.writeString(file, fixtures.get(i));
            byte[] original = java.nio.file.Files.readAllBytes(file);
            if (i == 0) {
                var source = new org.mpxj.reader.UniversalProjectReader().read(file.toFile());
                var rows = source.getResourceAssignments().getFirst().getRawTimephasedActualCost();
                assertEquals(1, rows.size());
                assertEquals(173.21D, rows.getFirst().getTotalAmount().doubleValue(), 0.005D);
            }
            var importer = new MspImporter();
            var error = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
                () -> importer.importProject(file.toString(), (value, label) -> {}));
            assertTrue(error.getMessage().contains("ManualCostTask"), error.getMessage());
            assertTrue(error.getMessage().contains(expected.get(i)), error.getMessage());
            if (i != 2) assertTrue(error.getMessage().contains("ManualCostWorker"), error.getMessage());
            org.junit.jupiter.api.Assertions.assertArrayEquals(original, java.nio.file.Files.readAllBytes(file));
        }

        Path automatic = directory.resolve("automatic.xml");
        java.nio.file.Files.writeString(automatic, validProfile.replace("<EditableActualCosts>1</EditableActualCosts>",
            "<EditableActualCosts>0</EditableActualCosts>"));
        Project project = openXml(automatic);
        assertTrue(!project.isManualActualCostMode());
        assertEquals(400D, manualCostWorker(project).getActualCost(null), 0.005D);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = { "total", "6", "06", "+0006", " 6 ", "6.0", "six" })
    void rejectedManualImportLeavesRegisteredOwnerAndHistoryUnchanged(String problem, @TempDir Path directory)
            throws Exception {
        Path current = directory.resolve("current.xml");
        java.nio.file.Files.writeString(current, manualActualCostXml()
            .replace("<EditableActualCosts>1</EditableActualCosts>", "<EditableActualCosts>0</EditableActualCosts>")
            .replace("ManualCostWorker", "ExistingResource"));
        Project owner = openXml(current);
        var pool = owner.getResourcePool();
        var factory = com.microproject.model.resource.ResourcePoolFactory.getInstance();
        assertTrue(ProjectFactory.createInstance().addProject(owner, false, false));
        try {
            var resource = com.microproject.model.resource.ResourcePool.findResource("ExistingResource");
            assertTrue(resource != null);
            assertTrue(pool.getResourceList().stream().anyMatch(candidate -> candidate == resource));
            var history = owner.getUndoController();
            history.addEdit(new javax.swing.undo.AbstractUndoableEdit() {
                @Override public String getPresentationName() { return "prior owner marker"; }
            });
            assertTrue(history.canUndo());
            var dirty = owner.captureDirtyState();
            long revision = owner.getMutationState().revision();
            long poolRevision = pool.getCoordinationRevision();
            String undo = history.getUndoPresentationName();

            Path bad = directory.resolve("contradictory-manual.xml");
            java.nio.file.Files.writeString(bad, "total".equals(problem) ? manualActualCostXml()
                .replace("<ActualDuration>PT8H0M0S</ActualDuration><ActualCost>17321</ActualCost>",
                    "<ActualDuration>PT8H0M0S</ActualDuration><ActualCost>99900</ActualCost>")
                // Without a finish date the reader drops the row, so only the raw XML still holds it.
                : manualActualCostXml(problem).replace("<Finish>2026-03-02T17:00:00</Finish><Unit>2</Unit>", "<Unit>2</Unit>"));
            byte[] original = java.nio.file.Files.readAllBytes(bad);
            var importer = new MicrosoftImporter();
            importer.setProjectFactory(ProjectFactory.getInstance());
            importer.setFileName(bad.toString());
            var failure = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, importer::importFile);
            assertTrue(failure.getMessage().contains("ManualCostTask"), failure.getMessage());
            if (!"total".equals(problem))
                assertTrue(failure.getMessage().contains("timephased"), failure.getMessage());
            org.junit.jupiter.api.Assertions.assertSame(resource,
                com.microproject.model.resource.ResourcePool.findResource("ExistingResource"));
            assertTrue(com.microproject.model.resource.ResourcePool.findResource("ManualCostWorker") == null);
            assertEquals(dirty, owner.captureDirtyState());
            assertEquals(revision, owner.getMutationState().revision());
            assertEquals(poolRevision, pool.getCoordinationRevision());
            org.junit.jupiter.api.Assertions.assertSame(history, owner.getUndoController());
            assertEquals(undo, history.getUndoPresentationName());
            assertTrue(history.canUndo());
            org.junit.jupiter.api.Assertions.assertArrayEquals(original, java.nio.file.Files.readAllBytes(bad));
            assertTrue(!Environment.isImporting());
        } finally {
            pool.removeProject(owner);
            factory.retireClosedPool(pool);
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = { "01", "+0002", "011", "-6", "", "  " })
    void otherTimephasedTypesKeepTheAuthoredManualTotal(String type, @TempDir Path directory) throws Exception {
        Path xml = directory.resolve("manual.xml");
        java.nio.file.Files.writeString(xml, manualActualCostXml(type));
        Project project = openXml(xml);
        Path mpo = directory.resolve("saved.mpo");
        var writer = new MpoFileImporter();
        writer.setProject(project); writer.setFileName(mpo.toString()); writer.exportFile();
        var reader = new MpoFileImporter();
        reader.setProjectFactory(ProjectFactory.getInstance()); reader.setFileName(mpo.toString()); reader.importFile();
        opened.open(reader.getProject());
        assertEquals(173.21D, manualCostWorker(reader.getProject()).getManualActualCost(), 0.005D);
    }

    @Test
    void refusedImportsNeitherDisplaceALaterDocumentNorReturnAnEarlierRefusedOne(@TempDir Path directory) throws Exception {
        String ordinary = manualActualCostXml()
            .replace("<EditableActualCosts>1</EditableActualCosts>", "<EditableActualCosts>0</EditableActualCosts>");
        Path current = directory.resolve("current.xml");
        Path later = directory.resolve("later.xml");
        java.nio.file.Files.writeString(current, ordinary.replace("ManualCostWorker", "ExistingResource"));
        java.nio.file.Files.writeString(later, ordinary.replace("ManualCostWorker", "LaterResource"));
        Project owner = openXml(current);
        assertTrue(ProjectFactory.createInstance().addProject(owner, false, false));
        var pools = com.microproject.model.resource.ResourcePoolFactory.getInstance();
        Project opened = null;
        try {
            var resource = com.microproject.model.resource.ResourcePool.findResource("ExistingResource");
            assertTrue(resource != null);
            try (var _ = DocumentAdmission.begin()) {
                refusedPool("FirstResource");
                try (var _ = DocumentAdmission.begin()) {
                    refusedPool("SecondResource");
                }
                org.junit.jupiter.api.Assertions.assertSame(resource,
                    com.microproject.model.resource.ResourcePool.findResource("ExistingResource"));
            }
            org.junit.jupiter.api.Assertions.assertSame(resource,
                com.microproject.model.resource.ResourcePool.findResource("ExistingResource"));

            // Another document opens on its own thread while this one is still being read.
            try (var _ = DocumentAdmission.begin()) {
                refusedPool("FirstResource");
                opened = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
                    try {
                        Project project = openXml(later);
                        assertTrue(ProjectFactory.createInstance().addProject(project, false, false));
                        return project;
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }).get(60, java.util.concurrent.TimeUnit.SECONDS);
            }
            org.junit.jupiter.api.Assertions.assertSame(
                com.microproject.model.resource.ResourcePool.findResourceByName("LaterResource", opened.getResourcePool()),
                com.microproject.model.resource.ResourcePool.findResource("LaterResource"));
        } finally {
            for (Project project : java.util.Arrays.asList(opened, owner)) {
                if (project == null) continue;
                project.getResourcePool().removeProject(project);
                pools.retireClosedPool(project.getResourcePool());
            }
        }
    }

    private static void refusedPool(String resource) {
        com.microproject.model.resource.ResourcePool.createRourcePool("refused",
            new com.microproject.undo.DataFactoryUndoController()).newResourceInstance().setName(resource);
        assertTrue(com.microproject.model.resource.ResourcePool.findResource(resource) == null);
    }

    @Test
    void explicitZeroOnUnmappedAssignmentIsNotSilentlyDiscarded() throws Exception {
        ProjectFile source = microsoftFile();
        source.getProjectProperties().setEditableActualCosts(true);
        var skipped = source.getResourceAssignments().getFirst();
        skipped.getTask().setNull(true);
        skipped.setActualCost(0D);
        assertEquals(0D, skipped.getActualCost().doubleValue());
        var importer = new MspImporter();
        importer.mpxProjectFile = source;
        var failure = org.junit.jupiter.api.Assertions.assertThrows(java.lang.reflect.InvocationTargetException.class,
            () -> load(importer));
        assertTrue(failure.getCause() instanceof java.io.IOException, String.valueOf(failure.getCause()));
        assertTrue(failure.getCause().getMessage().contains("Planned"), failure.getCause().getMessage());
        assertTrue(failure.getCause().getMessage().contains("Travel"), failure.getCause().getMessage());
    }

    @Test
    void refusedImportCannotRestoreOwnerRetiredDuringImport(@TempDir Path directory) throws Exception {
        Path fallbackFile = directory.resolve("fallback.xml");
        Path priorFile = directory.resolve("prior.xml");
        String ordinary = manualActualCostXml()
            .replace("<EditableActualCosts>1</EditableActualCosts>", "<EditableActualCosts>0</EditableActualCosts>");
        java.nio.file.Files.writeString(fallbackFile, ordinary.replace("ManualCostWorker", "FallbackResource"));
        java.nio.file.Files.writeString(priorFile, ordinary.replace("ManualCostWorker", "PriorResource"));
        Project fallback = openXml(fallbackFile);
        var fallbackPool = fallback.getResourcePool();
        Project prior = openXml(priorFile);
        var priorPool = prior.getResourcePool();
        var factory = com.microproject.model.resource.ResourcePoolFactory.getInstance();
        assertTrue(ProjectFactory.createInstance().addProject(fallback, false, false));
        assertTrue(ProjectFactory.createInstance().addProject(prior, false, false));
        try {
            var expected = com.microproject.model.resource.ResourcePool.findResourceByName("FallbackResource", fallbackPool);
            assertTrue(expected != null);
            try (var _ = DocumentAdmission.begin()) {
                refusedPool("TemporaryResource");
                priorPool.removeProject(prior);
                factory.retireClosedPool(priorPool);
            }
            org.junit.jupiter.api.Assertions.assertSame(expected,
                com.microproject.model.resource.ResourcePool.findResource("FallbackResource"));
            assertTrue(com.microproject.model.resource.ResourcePool.findResource("PriorResource") == null);
        } finally {
            priorPool.removeProject(prior);
            factory.retireClosedPool(priorPool);
            fallbackPool.removeProject(fallback);
            factory.retireClosedPool(fallbackPool);
        }
    }

    @Test
    void contradictoryProjectSummaryManualActualCannotDisappear(@TempDir Path directory) throws Exception {
        String summary = "<Task><UID>0</UID><ID>0</ID><Name>Summary with independently stated cost</Name>"
            + "<OutlineLevel>0</OutlineLevel><Summary>1</Summary><ActualCost>92345</ActualCost></Task>";
        Path xml = directory.resolve("manual-summary.xml");
        java.nio.file.Files.writeString(xml, manualActualCostXml().replace("<Tasks>", "<Tasks>" + summary));
        var parsed = new org.mpxj.reader.UniversalProjectReader().read(xml.toFile());
        assertTrue(parsed.getProjectProperties().getEditableActualCosts());
        assertEquals(923.45D, parsed.getTaskByUniqueID(0).getActualCost().doubleValue(), 0.00001D);
        byte[] source = java.nio.file.Files.readAllBytes(xml);
        var importer = new MicrosoftImporter(); importer.setProjectFactory(ProjectFactory.getInstance()); importer.setFileName(xml.toString());
        var failure = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, importer::importFile);
        assertTrue(failure.getMessage().contains("923.45"), failure.getMessage());
        org.junit.jupiter.api.Assertions.assertArrayEquals(source, java.nio.file.Files.readAllBytes(xml));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"Task", "Resource", "Task/Baseline", "Resource/Baseline", "Assignment/Baseline"})
    void manualAssignmentCostPeriodsCannotBeSilentlyDiscardedFromOtherOwners(String owner, @TempDir Path directory) throws Exception {
        String input = manualActualCostXml();
        String entity = owner.split("/")[0];
        String row = "<TimephasedData><Type>+006</Type><UID>1</UID><Start>2026-03-02T08:00:00</Start>"
            + "<Finish>2026-03-02T17:00:00</Finish><Unit>2</Unit><Value>17321</Value></TimephasedData>";
        Path xml = directory.resolve("wrong-owner-" + owner.replace('/', '-') + ".xml");
        String entry = owner.endsWith("/Baseline") ? "<Baseline><Number>0</Number>" + row + "</Baseline>" : row;
        java.nio.file.Files.writeString(xml, input.replace("</" + entity + ">", entry + "</" + entity + ">"));
        byte[] source = java.nio.file.Files.readAllBytes(xml);
        var importer = new MicrosoftImporter(); importer.setProjectFactory(ProjectFactory.getInstance()); importer.setFileName(xml.toString());
        var failure = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, importer::importFile);
        assertTrue(failure.getMessage().contains(entity + " UID 1"), failure.getMessage());
        if (owner.endsWith("/Baseline")) assertTrue(failure.getMessage().contains("/Baseline"));
        assertTrue(failure.getMessage().contains("17321"), failure.getMessage());
        org.junit.jupiter.api.Assertions.assertArrayEquals(source, java.nio.file.Files.readAllBytes(xml));
    }

    @Test
    void aForeignExtensionPeriodDoesNotCountAsAnAssignmentCost(@TempDir Path directory) throws Exception {
        String extension = "<other:TimephasedData xmlns:other='urn:example:vendor'><other:Type>6</other:Type>"
            + "<other:Value>99900</other:Value></other:TimephasedData>";
        Path file = directory.resolve("foreign-extension.xml");
        java.nio.file.Files.writeString(file, manualActualCostXml().replace("</Task>", extension + "</Task>"));
        assertEquals(173.21D, manualCostWorker(openXml(file)).getActualCost(null), 0.005D);
    }

    private static String manualActualCostXml() {
        return """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Project xmlns="http://schemas.microsoft.com/project">
              <SaveVersion>14</SaveVersion><ScheduleFromStart>1</ScheduleFromStart>
              <StartDate>2026-03-02T08:00:00</StartDate><MinutesPerDay>480</MinutesPerDay>
              <EditableActualCosts>1</EditableActualCosts>
              <Tasks><Task><UID>1</UID><ID>1</ID><Name>ManualCostTask</Name><OutlineLevel>1</OutlineLevel>
                <Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish>
                <Duration>PT8H0M0S</Duration><PercentComplete>100</PercentComplete><PercentWorkComplete>100</PercentWorkComplete>
                <Cost>17321</Cost><ActualStart>2026-03-02T08:00:00</ActualStart><ActualFinish>2026-03-02T17:00:00</ActualFinish>
                <ActualDuration>PT8H0M0S</ActualDuration><ActualCost>17321</ActualCost><ActualWork>PT8H0M0S</ActualWork>
                <RemainingCost>0</RemainingCost><RemainingWork>PT0H0M0S</RemainingWork><Work>PT8H0M0S</Work>
              </Task></Tasks>
              <Resources><Resource><UID>1</UID><ID>1</ID><Name>ManualCostWorker</Name><Type>1</Type>
                <IsCostResource>0</IsCostResource><MaxUnits>1</MaxUnits><StandardRate>50</StandardRate><StandardRateFormat>2</StandardRateFormat>
              </Resource></Resources>
              <Assignments><Assignment><UID>1</UID><TaskUID>1</TaskUID><ResourceUID>1</ResourceUID>
                <PercentWorkComplete>100</PercentWorkComplete><ActualCost>17321</ActualCost>
                <ActualFinish>2026-03-02T17:00:00</ActualFinish><ActualStart>2026-03-02T08:00:00</ActualStart>
                <ActualWork>PT8H0M0S</ActualWork><Cost>17321</Cost>
                <Finish>2026-03-02T17:00:00</Finish><RemainingCost>0</RemainingCost><RemainingWork>PT0H0M0S</RemainingWork>
                <Start>2026-03-02T08:00:00</Start><Units>1</Units><Work>PT8H0M0S</Work>
              </Assignment></Assignments>
            </Project>
            """;
    }

    /** The manual-cost file with one assignment timephased row of the given Type text. */
    private static String manualActualCostXml(String type) {
        return manualActualCostXml().replace("</Assignment>", "<TimephasedData><Type>" + type + "</Type><UID>1</UID>"
            + "<Start>2026-03-02T08:00:00</Start><Finish>2026-03-02T17:00:00</Finish>"
            + "<Unit>2</Unit><Value>17321</Value></TimephasedData></Assignment>");
    }

    private static Assignment manualCostWorker(Project project) {
        for (NormalTask task : tasks(project))
            if ("ManualCostTask".equals(task.getName()))
                for (Object value : task.getAssignments())
                    if (value instanceof Assignment a && "ManualCostWorker".equals(a.getResource().getName()))
                        return a;
        throw new AssertionError("Missing ManualCostTask/ManualCostWorker assignment");
    }

	@Test
	void unsupportedManualCostExportsRefuseBeforePublishing(@TempDir Path directory) throws Exception {
		Path xml = directory.resolve("manual.xml");
		java.nio.file.Files.writeString(xml, manualActualCostXml());
		Project project = openXml(xml);
		assertTrue(project.isManualActualCostMode());
		var mppFailure = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
			() -> com.microproject.exchange.mpp.Mpp14Export.snapshot(project));
		assertTrue(mppFailure.getMessage().contains("Manual actual costs"));
		var raw = new org.mpxj.reader.UniversalProjectReader().read(xml.toFile());
		assertTrue(raw.getProjectProperties().getEditableActualCosts());
		var out = new java.io.ByteArrayOutputStream();
		org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
			() -> new com.microproject.exchange.mpp.Mpp14Writer().write(raw, out));
		assertEquals(0, out.size());
		org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
			() -> new com.microproject.exchange.xlsx.MicroProjectXlsxWriter().writeMicroProjectProject(project, out));
		assertEquals(0, out.size());
		org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class,
			() -> new com.microproject.exchange.xlsx.MicroProjectXlsxWriter().write(raw, out));
		assertEquals(0, out.size());
		var xlsx = new com.microproject.exchange.xlsx.MicroProjectXlsxWriter();
		var existing = directory.resolve("existing.xlsx");
		byte[] original = { 1, 2, 3, 4 };
		java.nio.file.Files.write(existing, original);
		for (boolean list : new boolean[] { false, true }) {
			org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> {
				if (list) xlsx.write(List.of(raw), existing.toFile()); else xlsx.write(raw, existing.toFile());
			});
			org.junit.jupiter.api.Assertions.assertArrayEquals(original, java.nio.file.Files.readAllBytes(existing));
			Path missing = directory.resolve("missing-" + list + ".xlsx");
			org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> {
				if (list) xlsx.write(List.of(raw), missing.toString()); else xlsx.write(raw, missing.toString());
			});
			assertTrue(!java.nio.file.Files.exists(missing));
		}
		for (String extension : List.of("mpx", "pmxml", "planner", "json", "sdef", "xlsx")) {
			Path destination = directory.resolve("existing." + extension);
			java.nio.file.Files.write(destination, original);
			var exporter = new MicrosoftImporter();
			exporter.setProject(project);
			exporter.setFileName(destination.toString());
			org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, exporter::exportFile);
			org.junit.jupiter.api.Assertions.assertArrayEquals(original, java.nio.file.Files.readAllBytes(destination));
		}
		assertEquals(173.21D, manualCostWorker(project).getActualCost(null), 0.005D);
	}

	private static Project load(MspImporter importer) throws Exception {
		java.lang.reflect.Method load = MspImporter.class.getDeclaredMethod("importProject_", MspImporter.ProgressClosure.class);
		load.setAccessible(true);
		return (Project) load.invoke(importer, (MspImporter.ProgressClosure) (value, label) -> { });
	}

	private static void assertAmounts(Project project) {
		double total = 0.0D;
		double expectedTotal = 0.0D;
		List<NormalTask> tasks = tasks(project);
		assertEquals(TASKS.length, tasks.size());
		for (int index = 0; index < TASKS.length; index++) {
			Object[] expected = TASKS[index];
			NormalTask task = tasks.get(index);
			double cost = (Double) expected[1];
			double actual = (Double) expected[2];
			double fixed = (Double) expected[3];
			Assignment assignment = (Assignment) task.getAssignments().getFirst();
			assertEquals(ResourceType.Kind.COST, ((ResourceImpl) assignment.getResource()).getResourceTypeKind());
			assertEquals(cost, assignment.getCost(null), 0.005D, expected[0] + " cost");
			assertEquals(actual, assignment.getActualCost(null), 0.005D, expected[0] + " actual cost");
			assertEquals(cost - actual, assignment.getRemainingCost(null), 0.005D, expected[0] + " remaining cost");
			assertEquals(cost + fixed, task.getCost(null), 0.005D, expected[0] + " task cost");
			total += task.getCost(null);
			expectedTotal += cost + fixed;
		}
		assertEquals(expectedTotal, total, 0.01D, "project total");
	}

	private static List<NormalTask> tasks(Project project) {
		List<NormalTask> tasks = new ArrayList<>();
		for (java.util.Iterator<?> iterator = project.getTaskOutlineIterator(); iterator.hasNext();)
			if (iterator.next() instanceof NormalTask task && !task.isSummary()) tasks.add(task);
		return tasks;
	}

	private static List<Assignment> assignments(Project project) {
		return tasks(project).stream().map(task -> (Assignment) task.getAssignments().getFirst()).toList();
	}

	/** A file as Microsoft Project writes one: no rate on the cost resource, an amount on each assignment. */
	private static ProjectFile microsoftFile() {
		ProjectFile file = new ProjectFile();
		file.getProjectProperties().setStartDate(MONDAY);
		file.getProjectProperties().setMinutesPerDay(Integer.valueOf(480));
		org.mpxj.ProjectCalendar calendar = file.addDefaultBaseCalendar();
		file.getProjectProperties().setDefaultCalendar(calendar);
		org.mpxj.Resource travel = file.addResource();
		travel.setName("Travel");
		travel.setType(org.mpxj.ResourceType.COST);
		for (Object[] row : TASKS) {
			org.mpxj.Task task = file.addTask();
			task.setName((String) row[0]);
			task.setStart(MONDAY);
			task.setFinish(FRIDAY);
			task.setDuration(Duration.getInstance(5, TimeUnit.DAYS));
			task.setFixedCost((Double) row[3]);
			double cost = (Double) row[1];
			double actual = (Double) row[2];
			org.mpxj.ResourceAssignment assignment = task.addResourceAssignment(travel);
			assignment.setStart(MONDAY);
			assignment.setFinish(FRIDAY);
			assignment.setUnits(Double.valueOf(100.0D));
			assignment.setWork(Duration.getInstance(0, TimeUnit.HOURS));
			assignment.setCost(Double.valueOf(cost));
			assignment.setRemainingCost(Double.valueOf(cost - actual));
			if (actual > 0.0D) {
				assignment.setActualCost(Double.valueOf(actual));
				// Microsoft Project gives the progress on the task and on the assignment.
				double share = actual / cost;
				task.setPercentageComplete(Double.valueOf(100.0D * share));
				task.setActualStart(MONDAY);
				assignment.setActualStart(MONDAY);
				if (share == 1.0D) {
					task.setActualFinish(FRIDAY);
					assignment.setActualFinish(FRIDAY);
				} else {
					assignment.setStop(share == 0.5D ? LocalDateTime.of(2026, 3, 4, 12, 0)
						: LocalDateTime.of(2026, 3, 3, 10, 0));
				}
			}
		}
		return file;
	}

	private static Path write(ProjectFile file, Path path) throws Exception {
		new MSPDIWriter().write(file, path.toFile());
		return path;
	}

	private Project openXml(Path path) throws Exception {
		var reader = new MicrosoftImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(path.toString());
		reader.importFile();
		opened.open(reader.getProject());
		return reader.getProject();
	}
}
