/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.microproject.datatype.Duration;
import com.microproject.datatype.DurationFormat;
import com.microproject.datatype.TimeUnit;
import com.microproject.exchange.normalize.ExternalDuration;
import com.microproject.exchange.serialize.MSPDISerializer;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.testsupport.OpenedProjectContext;
import com.microproject.undo.DataFactoryUndoController;

/** A working year is 52 working weeks wherever it is entered, saved or read (#3024). */
class YearLengthRoundTripTest {
	private static final long START = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli();
	private static final long DAY = 8L * 3_600_000L;

	@RegisterExtension
	final OpenedProjectContext opened = new OpenedProjectContext();

	private enum Format { MPO, MSPDI }

	@ParameterizedTest
	@EnumSource(Format.class)
	void enteredYearKeepsItsLengthAndDatesAfterReopening(Format format) throws Exception {
		long year = ((Duration) DurationFormat.getInstance().parseObject("1y")).getEncodedMillis();
		assertEquals(260L * DAY, Duration.millis(year));
		assertReopensUnchanged(year, year, format);
	}

	/** A lag saved while a year counted 365 working days keeps that length, so its dates do not move. */
	@ParameterizedTest
	@EnumSource(Format.class)
	void lagSavedWithTheFormerYearKeepsItsLength(Format format) throws Exception {
		assertReopensUnchanged(DAY, Duration.setAsTimeUnit(365L * DAY, TimeUnit.YEARS), format);
	}

	@Test
	void oldEncodedWorkbookLagKeepsItsLength() {
		long former = Duration.setAsTimeUnit(365L * DAY, TimeUnit.YEARS);
		assertEquals(365L * DAY, Duration.millis(ExternalDuration.toMillis(ExternalDuration.xlsxEncodedLag(former),
			new org.mpxj.ProjectFile().getProjectProperties())));
	}

	private void assertReopensUnchanged(long duration, long lag, Format format) throws Exception {
		Project project = project(duration, lag);
		NormalTask first = task(project, "First");
		NormalTask second = task(project, "Second");
		Project reopened = reopen(project, format);
		NormalTask firstAgain = task(reopened, "First");
		NormalTask secondAgain = task(reopened, "Second");
		assertEquals(Duration.millis(duration), Duration.millis(firstAgain.getDuration()));
		assertEquals(Duration.millis(lag),
			Duration.millis(((Dependency) secondAgain.getPredecessorList().iterator().next()).getLag()));
		assertEquals(first.getEnd(), firstAgain.getEnd());
		assertEquals(second.getStart(), secondAgain.getStart());
	}

	private Project project(long duration, long lag) throws Exception {
		var undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool("Years", undo), undo);
		project.initialize(false, false);
		opened.open(project);
		project.setStart(START);
		project.setStartConstraint(START);
		NormalTask first = (NormalTask) project.createLocalTaskNode(null).getImpl();
		first.setName("First");
		first.setDuration(duration);
		NormalTask second = (NormalTask) project.createLocalTaskNode(null).getImpl();
		second.setName("Second");
		second.setDuration(DAY);
		DependencyService.getInstance().newDependency(first, second, Kind.FS, lag, this);
		project.recalculate();
		return project;
	}

	private Project reopen(Project project, Format format) throws Exception {
		var out = new ByteArrayOutputStream();
		if (format == Format.MPO) {
			assertTrue(new MpoFileImporter().saveProject(project, out));
			var reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			return opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
		}
		new MSPDISerializer().saveProjectOrThrow(project, out);
		var reader = new MicrosoftImporter();
		reader.setFileName("years.xml");
		reader.setProjectFactory(ProjectFactory.getInstance());
		return opened.open(reader.loadProject(new ByteArrayInputStream(out.toByteArray())));
	}

	private static NormalTask task(Project project, String name) {
		return project.getTaskList().stream().filter(NormalTask.class::isInstance).map(NormalTask.class::cast)
			.filter(task -> name.equals(task.getName())).findFirst().orElseThrow();
	}
}
