/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;

import com.microproject.datatype.Duration;
import com.microproject.datatype.TimeUnit;
import com.microproject.exchange.serialize.MPXConverter;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.persistence.FileImporter;
import com.microproject.schedule.ConstraintType;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

class IntegerPercentDependencyLagTest {
	private static final long PROJECT_START = Instant.parse("2030-06-03T08:00:00Z").toEpochMilli();
	private static final long PREDECESSOR_START = Instant.parse("2030-06-05T10:00:00Z").toEpochMilli();

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	@Test
	void convertsWholePercentagesWithoutTruncation() {
		for (int unit : new int[] {TimeUnit.PERCENT, TimeUnit.ELAPSED_PERCENT}) {
			for (int percent = -100; percent <= 100; percent++) {
				long lag = Duration.getInstance(percent / 100d, unit);
				var converted = MPXConverter.toMPXDependencyLag(lag);
				assertEquals(percent, converted.getDuration(), "percent: " + percent);
				// MPXJ returns a cached zero duration; leave its unit normalization unchanged.
				if (percent == 0) {
					assertEquals(MPXConverter.toMPXDuration(lag).getUnits(), converted.getUnits());
				} else {
					assertEquals(unit == TimeUnit.PERCENT ? org.mpxj.TimeUnit.PERCENT : org.mpxj.TimeUnit.ELAPSED_PERCENT,
						converted.getUnits());
				}
			}
		}
	}

	@Test
	void doesNotRoundRealFractionsOrGuessAmbiguousLargeValues() {
		// 16,777,215% and 16,777,216% share a single stored float.
		assertEquals((float) (16_777_215 / 100d), (float) (16_777_216 / 100d));
		for (float fraction : new float[] {0.505f, 0.2899f, Math.nextDown(0.29f), Math.nextUp(0.29f),
				Float.MIN_VALUE, 167772.15625f, 30_000_000f}) {
			for (int unit : new int[] {TimeUnit.PERCENT, TimeUnit.ELAPSED_PERCENT}) {
				for (float signed : new float[] {fraction, -fraction}) {
					long lag = Duration.getInstance(signed, unit);
					var converted = MPXConverter.toMPXDependencyLag(lag);
					assertEquals(signed * 100d, converted.getDuration());
					assertEquals(MPXConverter.toMPXDuration(lag).getUnits(), converted.getUnits());
				}
			}
		}
	}

	@Test
	void rejectsFractionalPercentageInMspdiBeforeWritingAndKeepsOriginalFile(@TempDir Path directory) throws Exception {
		for (int unit : new int[] {TimeUnit.PERCENT, TimeUnit.ELAPSED_PERCENT}) for (double percent : new double[] {-0.505d, 0.505d}) {
			long lag = Duration.getInstance(percent, unit);
			Project project = projectWithLag(lag);
			try {
				ByteArrayOutputStream output = new ByteArrayOutputStream();
				assertThrows(IOException.class, () -> new MSPDISerializer().saveProjectOrThrow(project, output));
				assertEquals(0, output.size());
				assertEquals(lag, edge(project).getLag());
				Path existing = directory.resolve("existing-" + unit + "-" + (percent < 0 ? "negative" : "positive") + ".xml");
				byte[] original = "original project".getBytes(java.nio.charset.StandardCharsets.UTF_8);
				Files.write(existing, original);
				assertFalse(new MSPDISerializer().saveProject(project, existing.toString()));
				assertArrayEquals(original, Files.readAllBytes(existing));
				assertEquals(lag, edge(project).getLag());
			} finally {
				project.dispose();
			}
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {TimeUnit.PERCENT, TimeUnit.ELAPSED_PERCENT})
	void fractionalPercentageLagSurvivesMpoReloadAndRecalculation(int unit, @TempDir Path directory) throws Exception {
		for (double percent : new double[] {-0.505d, 0.505d}) {
			long lag = Duration.getInstance(percent, unit);
			Path file = directory.resolve("fractional-" + unit + "-" + (percent < 0 ? "negative" : "positive") + ".mpo");
			Project project = projectWithLag(lag);
			long expectedStart = project.findByUniqueId(22L).getStart();
			try {
				FileImporter writer = new MpoFileImporter();
				writer.setFileName(file.toString());
				writer.setProject(project);
				writer.exportFile();
			} finally {
				project.dispose();
			}
			FileImporter reader = new MpoFileImporter();
			reader.setFileName(file.toString());
			reader.setProjectFactory(ProjectFactory.getInstance());
			reader.importFile();
			Project reopened = opened.open(reader.getProject());
			try {
				assertEquals(lag, edge(reopened).getLag());
				reopened.recalculate();
				assertEquals(PREDECESSOR_START, reopened.findByUniqueId(11L).getStart());
				assertEquals(expectedStart, reopened.findByUniqueId(22L).getStart());
			} finally {
				reopened.dispose();
			}
		}
	}

	@Test
	void preservesTimeBasedLagUnitsAndPrecision() {
		long lag = Duration.getInstance(-120.01, TimeUnit.MINUTES);
		assertEquals(-120.01, MPXConverter.toMPXDependencyLag(lag).getDuration());
		assertEquals(org.mpxj.TimeUnit.MINUTES, MPXConverter.toMPXDependencyLag(lag).getUnits());
		var elapsed = MPXConverter.toMPXDependencyLag(Duration.setAsElapsed(lag));
		assertEquals(-120.01, elapsed.getDuration());
		assertEquals(org.mpxj.TimeUnit.ELAPSED_MINUTES, elapsed.getUnits());
	}

	private static Stream<Arguments> wholePercentages() {
		var cases = Stream.<Arguments>builder();
		for (int percent : new int[] {1, -1, 29, -29, 50, 25, 33, 10, -50}) {
			for (int unit : new int[] {TimeUnit.PERCENT, TimeUnit.ELAPSED_PERCENT}) {
				cases.add(Arguments.of(percent, unit, "mpo"));
				cases.add(Arguments.of(percent, unit, "xml"));
			}
		}
		return cases.build();
	}

	@ParameterizedTest
	@MethodSource("wholePercentages")
	void preservesWireLagAndRecalculatedStart(int percent, int unit, String extension,
			@TempDir Path directory) throws Exception {
		Path file = directory.resolve("lag." + extension);
		boolean nativeMpo = extension.equals("mpo");
		long lag = Duration.getInstance(percent / 100d, unit);
		Project project = projectWithLag(lag);
		long start;
		try {
			start = project.findByUniqueId(22L).getStart();
			assertEquals(PREDECESSOR_START, project.findByUniqueId(11L).getStart());
			assertTrue(start > PROJECT_START, "the project start must not mask a lead");
			assertEquals(Integer.signum(percent), Long.compare(start, PREDECESSOR_START),
				"the SS lag must move the successor in the requested direction");
			FileImporter writer = nativeMpo ? new MpoFileImporter() : new MicrosoftImporter();
			writer.setFileName(file.toString());
			writer.setProject(project);
			writer.exportFile();
			if (writer instanceof MpoFileImporter mpo) assertTrue(mpo.markSavedAfterConfirmation(project));
			assertEquals(lag, edge(project).getLag());
		} finally {
			project.dispose();
		}
		assertWire(nativeMpo ? contentXml(file) : Files.readAllBytes(file), percent,
			unit == TimeUnit.PERCENT ? 19 : 20);

		FileImporter reader = nativeMpo ? new MpoFileImporter() : new MicrosoftImporter();
		reader.setFileName(file.toString());
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.importFile();
		Project reopened = opened.open(reader.getProject());
		try {
			assertEquals(lag, edge(reopened).getLag());
			reopened.recalculate();
			assertEquals(PREDECESSOR_START, reopened.findByUniqueId(11L).getStart());
			assertEquals(start, reopened.findByUniqueId(22L).getStart());
		} finally {
			reopened.dispose();
		}
	}

	private Project projectWithLag(long lag) throws Exception {
		var history = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("lag", history), history);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(PROJECT_START);
		project.setStartConstraint(PROJECT_START);
		var from = (NormalTask) project.createLocalTaskNode(null).getImpl();
		var to = (NormalTask) project.createLocalTaskNode(null).getImpl();
		from.setName("A");
		to.setName("B");
		// Wednesday leaves room before the predecessor, so Monday's floor cannot mask negative lags.
		configureTask(from, PREDECESSOR_START);
		configureTask(to, PROJECT_START);
		project.recalculate();
		var service = DependencyService.getInstance();
		var dependency = service.newDependency(from, to, DependencyType.Kind.FS, 0L, this);
		project.recalculate();
		service.setFields(dependency, lag, DependencyType.Kind.SS, this);
		to.setManuallyScheduled(false);
		project.recalculate();
		from.setUniqueId(11L);
		to.setUniqueId(22L);
		assertEquals(lag, edge(project).getLag());
		return project;
	}

	private static void configureTask(NormalTask task, long start) {
		task.setDuration(4L * 3_600_000);
		task.setScheduleConstraint(ConstraintType.Kind.SNET, start);
		task.getCurrentSchedule().setStart(start);
	}

	private static Dependency edge(Project project) {
		var from = project.findByUniqueId(11L);
		var to = project.findByUniqueId(22L);
		assertEquals(1, to.getPredecessorList().size());
		var edge = (Dependency) to.getPredecessorList().findLeft(from);
		assertSame(edge, from.getSuccessorList().findRight(to));
		assertEquals(DependencyType.Kind.SS, edge.getDependencyKind());
		return edge;
	}

	private static void assertWire(byte[] xml, int percent, int format) throws Exception {
		var links = MspdiProjectBoundary.parseSecureDocument(xml).getElementsByTagNameNS("*", "PredecessorLink");
		assertEquals(1, links.getLength());
		var link = (Element) links.item(0);
		assertEquals(String.valueOf(percent), MspdiProjectBoundary.childText(link, "LinkLag", link.getNamespaceURI()));
		assertEquals(String.valueOf(format), MspdiProjectBoundary.childText(link, "LagFormat", link.getNamespaceURI()));
	}

	private static byte[] contentXml(Path file) throws Exception {
		try (var zip = new ZipFile(file.toFile());
				var in = zip.getInputStream(zip.getEntry(MpoFileImporter.PROJECT_ENTRY))) {
			return in.readAllBytes();
		}
	}
}
