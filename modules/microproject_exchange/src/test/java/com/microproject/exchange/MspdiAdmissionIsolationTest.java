/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CancellationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.exchange.mpx.MspImporter;
import com.microproject.job.JobQueue;
import com.microproject.model.calendar.BaseCalendarChoicesFixture;
import com.microproject.model.calendar.CalendarService;
import com.microproject.model.calendar.WorkingCalendar;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.resource.ResourcePoolFactory;
import com.microproject.model.task.Project;
import com.microproject.persistence.data.DataUtil;
import com.microproject.persistence.data.ProjectData;
import com.microproject.exchange.serialize.ResourceData;
import com.microproject.session.LocalSession;
import com.microproject.session.SessionFactory;
import com.microproject.testsupport.OpenedProjectContext;

/** Issue #4110: a document that is read but not opened leaves the open ones and the shared choices alone. */
class MspdiAdmissionIsolationTest {
	@RegisterExtension final BaseCalendarChoicesFixture choices = new BaseCalendarChoicesFixture();
	@RegisterExtension final OpenedProjectContext opened = new OpenedProjectContext();
	@TempDir Path dir;
	private Path owner;
	private Path refused;
	private Path accepted;

	@BeforeEach void files() throws Exception {
		owner = Files.writeString(dir.resolve("owner.xml"), OpenDocumentProbe.ownerXml());
		refused = Files.writeString(dir.resolve("refused.xml"), OpenDocumentProbe.foreignXml("8"));
		accepted = Files.writeString(dir.resolve("accepted.xml"), OpenDocumentProbe.foreignXml("0"));
	}

	@Test void refusedFileLeavesTheOpenDocumentUntouchedAndTheReaderUsable() throws Exception {
		byte[] original = Files.readAllBytes(refused);
		try (var a = OpenDocumentProbe.open(owner, new MicrosoftImporter())) {
			var importer = new MicrosoftImporter();
			importer.setFileName(refused.toString());
			var failure = assertThrows(IllegalArgumentException.class, importer::importFile);
			assertTrue(failure.getMessage().contains("incomplete timephased work data"), failure.getMessage());
			assertNull(importer.getProject());
			a.assertUntouched();
			assertArrayEquals(original, Files.readAllBytes(refused));

			importer.setFileName(accepted.toString());
			importer.importFile();
			Project c = importer.getProject();
			a.assertUntouched(c);
			assertTrue(a.factory.addProject(c, false, false));
			var resource = ResourcePool.findResource(OpenDocumentProbe.FOREIGN_RESOURCE);
			assertSame(c.getResourcePool().findById(1L), resource);
			var calendar = (WorkingCalendar) CalendarService.findBaseCalendar(OpenDocumentProbe.FOREIGN_CALENDAR);
			assertNotNull(calendar);
			assertSame(calendar, ((WorkingCalendar) resource.getWorkCalendar()).getBaseCalendar());
			assertTrue(CalendarService.getInstance().getDerivedCalendars().contains(resource.getWorkCalendar()));
			assertTrue(ResourcePoolFactory.getInstance().getResourcePools().contains(c.getResourcePool()));
			assertSame(a.calendar(), CalendarService.findBaseCalendar(OpenDocumentProbe.CALENDAR));
			a.assertUnchanged();
		}
	}

	@ParameterizedTest
	@ValueSource(floats = { 0.2f, 0.3f, 0.4f, 0.5f, 0.7f, 0.8f, 0.9f, 1f })
	void cancellingAtAnyStageLeavesNothing(float stage) throws Exception {
		try (var a = OpenDocumentProbe.open(owner, new MicrosoftImporter())) {
			assertThrows(CancellationException.class, () -> new MspImporter().importProject(accepted.toString(), (done, label) -> {
				if (done >= stage) throw new CancellationException(label);
			}));
			a.assertUntouched();
		}
	}

	@Test void readingWithoutOpeningPublishesNothing() throws Exception {
		try (var a = OpenDocumentProbe.open(owner, new MicrosoftImporter())) {
			var importer = new MicrosoftImporter();
			importer.setFileName(accepted.toString());
			importer.importFile();
			a.assertUntouched(importer.getProject());
			importer.getProject().dispose();
			a.assertUntouched();
		}
	}

	/** The shared built-in calendar must not pass an edit on to the model of a refused file. */
	@Test void sharedCalendarForgetsTheRefusedDocument() throws Exception {
		try (var a = OpenDocumentProbe.open(owner, new MicrosoftImporter())) {
			var service = CalendarService.getInstance();
			var builtIn = service.getDefaultInstance();
			var before = builtIn.getObjectsUsing();
			var importer = new MicrosoftImporter();
			importer.setFileName(refused.toString());
			assertThrows(IllegalArgumentException.class, importer::importFile);
			assertEquals(before, builtIn.getObjectsUsing());
			a.assertUntouched();
		}
	}

	@Test void refusedAndUnwantedFilesOfTheOpenCommandLeaveNothing() throws Exception {
		var session = SessionFactory.getInstance().getLocalSession();
		var previous = session.getJobQueue();
		session.setJobQueue(new JobQueue("admission", false));
		try (var a = OpenDocumentProbe.open(owner, new MicrosoftImporter())) {
			assertNull(a.openCommand(LocalSession.MICROSOFT_PROJECT_IMPORTER, refused));
			a.assertUntouched();
			// Same document name as the open one: without the user's agreement the open one stays.
			Path sameName = Files.writeString(dir.resolve("same name.xml"), OpenDocumentProbe.foreignXml("0")
				.replace("<Name>Foreign</Name>", "<Name>" + a.project.getName() + "</Name>"));
			assertNull(a.openCommand(LocalSession.MICROSOFT_PROJECT_IMPORTER, sameName));
			a.assertUntouched();
			Project c = a.openCommand(LocalSession.MICROSOFT_PROJECT_IMPORTER, accepted);
			assertNotNull(c);
			assertSame(c.getResourcePool().findById(1L), ResourcePool.findResource(OpenDocumentProbe.FOREIGN_RESOURCE));
			a.assertUnchanged();
		} finally {
			session.setJobQueue(previous);
		}
	}

	/** A POD registers its project calendar and resource pool before the rest of the document is read. */
	@Test void incompletePodLeavesNothing() throws Exception {
		var source = new MicrosoftImporter();
		source.setFileName(accepted.toString());
		source.importFile();
		var document = (ProjectData) new DataUtil().serializeDocument(source.getProject());
		for (var resource : document.getResources())
			((ResourceData) resource).getEnterpriseResource().setSerialized(null);
		source.getProject().dispose();
		Path pod = dir.resolve("broken.pod");
		try (var out = new ObjectOutputStream(Files.newOutputStream(pod))) {
			out.writeObject(LocalFileImporter.VERSION);
			out.writeObject(document);
		}
		try (var a = OpenDocumentProbe.open(owner, new MicrosoftImporter())) {
			var importer = new LocalFileImporter();
			importer.setFileName(pod.toString());
			assertThrows(java.io.IOException.class, importer::importFile);
			a.assertUntouched();
			importer.setFileName(Path.of("..", "..", "samples", "June_1_sample.pod").toString());
			importer.importFile();
			assertNotNull(importer.getProject());
			a.assertUntouched(importer.getProject());
		}
	}
}
