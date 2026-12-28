/*
 * MIT License
 * Copyright (c) 2026 microProject
 */
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

import com.microproject.collaboration.ProjectMergeService;
import com.microproject.job.Job;
import com.microproject.job.JobQueue;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.persistence.PodFormatIdentifiers;
import com.microproject.port.ExportPort;
import com.microproject.port.ImportPort;
import com.microproject.port.PortRegistry;
import com.microproject.session.LoadOptions;
import com.microproject.session.LocalSession;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class PodReadPathsTest {
	private static final byte[] SEPARATOR =
		PodFormatIdentifiers.EMBEDDED_XML_SEPARATOR.getBytes(StandardCharsets.US_ASCII);

	enum Representation { NATIVE, EMBEDDED_XML, PLAIN_XML }

	@ParameterizedTest
	@EnumSource(Representation.class)
	void desktopSessionTypedPortAndMergeAgreeWithoutRewritingPod(Representation format, @TempDir Path temp)
			throws Exception {
		Path sample = Path.of("samples", "June_1_sample.pod");
		if (!Files.isRegularFile(sample)) sample = Path.of("..", "..", sample.toString());
		byte[] nativePod = Files.readAllBytes(sample);
		int boundary = findSeparator(nativePod);
		assertTrue(boundary >= 0, "historical fixture includes its MSPDI copy");
		byte[] mspdi = Arrays.copyOfRange(nativePod, boundary + SEPARATOR.length, nativePod.length);
		byte[] bytes = switch (format) {
			case NATIVE -> nativePod;
			case EMBEDDED_XML -> join("Legacy POD envelope\n".getBytes(StandardCharsets.US_ASCII), SEPARATOR, mspdi);
			case PLAIN_XML -> mspdi;
		};
		Path source = Files.write(temp.resolve(format + ".pod"), bytes);
		Files.setLastModifiedTime(source, FileTime.from(Instant.parse("2021-01-02T03:04:05Z")));
		FileTime modified = Files.getLastModifiedTime(source);

		var registry = new PortRegistry();
		new DefaultFileImporterProvider().registerPorts(registry);
		var typed = registry.importPort(LocalSession.LOCAL_PROJECT_IMPORTER)
			.importProject(new ImportPort.ImportRequest(source, ProjectFactory.getInstance()));
		assertTrue(typed.succeeded(), () -> "typed path: " + typed.diagnostics());
		var merge = new ProjectMergeService().loadExternalProjectResult(source.toString());
		assertTrue(merge.isSuccess(), () -> "merge path: " + merge.getCause());
		Project desktop = loadAsDesktopSession(source);

		Project expected = typed.value();
		assertEquals("June 1 Sample Project", expected.getName());
		assertTrue(expected.getTaskList().stream().anyMatch(task -> "Kickoff".equals(task.getName())));
		assertTrue(expected.getTaskList().stream().anyMatch(task -> "Scope check".equals(task.getName())));
		assertEquals(witness(expected), witness(merge.getProject()));
		assertEquals(witness(expected), witness(desktop));
		assertEquals(source.toString(), desktop.getFileName());
		assertFalse(desktop.needsSaving(), "the successful open must leave a clean starting model");

		expected.getTaskList().stream().filter(task -> "Kickoff".equals(task.getName())).findFirst()
			.orElseThrow().setName("POD recovery verification edit");
		Path target = temp.resolve("edited.mpo");
		var save = registry.exportPort(LocalSession.MPO_PROJECT_IMPORTER)
			.exportProject(expected, new ExportPort.ExportRequest(target, true));
		assertTrue(save.succeeded(), () -> save.diagnostics().toString());
		try (ZipFile archive = new ZipFile(target.toFile());
				InputStream meta = archive.getInputStream(archive.getEntry(MpoFileImporter.META_ENTRY))) {
			assertTrue(new String(meta.readAllBytes(), StandardCharsets.UTF_8)
				.contains("formatVersion=\"" + MpoFileImporter.FORMAT_VERSION + "\""));
		}
		var reopened = registry.importPort(LocalSession.MPO_PROJECT_IMPORTER)
			.importProject(new ImportPort.ImportRequest(target, ProjectFactory.getInstance()));
		assertTrue(reopened.succeeded(), () -> reopened.diagnostics().toString());
		assertEquals(witness(expected), witness(reopened.value()));
		assertArrayEquals(bytes, Files.readAllBytes(source));
		assertEquals(modified, Files.getLastModifiedTime(source));
	}

	@Test
	void implicitLoadRecoversFromCorruptMpoAndPreservesDescriptorAndExplicitImporter(@TempDir Path temp)
			throws Exception {
		Path sample = Path.of("samples", "June_1_sample.pod");
		if (!Files.isRegularFile(sample)) sample = Path.of("..", "..", sample.toString());
		byte[] nativePod = Files.readAllBytes(sample);
		int boundary = findSeparator(nativePod);
		assertTrue(boundary >= 0);
		Path xml = Files.write(temp.resolve("valid.XML"),
				Arrays.copyOfRange(nativePod, boundary + SEPARATOR.length, nativePod.length));
		Path corrupt = Files.writeString(temp.resolve("bad.MPO"), "not a project archive");
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("default-load-routes", false));

		LoadOptions bad = new LoadOptions();
		bad.setFileName(corrupt.toString());
		assertThrows(Exception.class, () -> runLocalLoad(session, bad));
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, bad.getImporter());

		LoadOptions ordinary = new LoadOptions();
		ordinary.setFileName(xml.toString());
		Project imported = runLocalLoad(session, ordinary);
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, ordinary.getImporter());
		assertEquals("June 1 Sample Project", imported.getName());
		assertFalse(imported.needsSaving());
		long id = session.registerProjectFile(xml.toString());
		assertTrue(id > 0);
		LoadOptions descriptor = new LoadOptions();
		descriptor.setId(id);
		assertEquals(witness(imported), witness(runLocalLoad(session, descriptor)));
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, descriptor.getImporter());

		Path mpo = temp.resolve("valid.MPO");
		try (var output = Files.newOutputStream(mpo)) {
			assertTrue(new MpoFileImporter().saveProject(imported, output));
		}
		LoadOptions nativeOptions = new LoadOptions();
		nativeOptions.setFileName(mpo.toString());
		Project reopened = runLocalLoad(session, nativeOptions);
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, nativeOptions.getImporter());
		assertFalse(reopened.needsSaving());
		assertEquals(witness(imported), witness(reopened));

		Path alias = Files.copy(mpo, temp.resolve("valid.unknown"));
		LoadOptions explicit = new LoadOptions();
		explicit.setFileName(alias.toString());
		explicit.setImporter(LocalSession.MPO_PROJECT_IMPORTER);
		assertEquals(witness(reopened), witness(runLocalLoad(session, explicit)));
		assertEquals(LocalSession.MPO_PROJECT_IMPORTER, explicit.getImporter());

		LoadOptions fallback = new LoadOptions();
		fallback.setFileName(alias.toString());
		assertNotNull(session.getLoadProjectJob(fallback));
		assertEquals(LocalSession.MICROSOFT_PROJECT_IMPORTER, fallback.getImporter());
	}

	private static Project runLocalLoad(LocalSession session, LoadOptions options) throws Exception {
		options.setLocal(true);
		options.setSync(true);
		Job load = session.getLoadProjectJob(options);
		load.addSync();
		session.schedule(load);
		return assertInstanceOf(Project.class, load.waitResult());
	}

	@Test
	void embeddedXmlIsStreamedAcrossTheReadBuffer() throws Exception {
		byte[] envelope = new byte[64 * 1024 - SEPARATOR.length + 3];
		Arrays.fill(envelope, (byte) 'x');
		byte[] xml = "<Project><Tasks/></Project>".getBytes(StandardCharsets.UTF_8);
		try (var in = new ByteArrayInputStream(join(envelope, SEPARATOR, xml));
				var embedded = PodXmlRecovery.openEmbeddedXml(in)) {
			assertNotNull(embedded);
			assertArrayEquals(xml, embedded.readAllBytes());
		}
	}

	@Test
	void absentTrailerDoesNotProduceAnXmlStream() throws Exception {
		try (var in = new ByteArrayInputStream("POD without an embedded XML copy".getBytes(StandardCharsets.UTF_8))) {
			assertNull(PodXmlRecovery.openEmbeddedXml(in));
		}
	}

	private static Project loadAsDesktopSession(Path source) throws Exception {
		LocalSession session = new LocalSession();
		session.setJobQueue(new JobQueue("pod-read-paths", false));
		LoadOptions options = new LoadOptions();
		options.setLocal(true);
		options.setFileName(source.toString());
		options.setSync(true);
		Job load = session.getLoadProjectJob(options);
		load.addSync();
		session.schedule(load);
		return assertInstanceOf(Project.class, load.waitResult());
	}

	private record TaskWitness(String name, long start, long end, long duration) { }
	private record ProjectWitness(String name, List<TaskWitness> tasks) { }

	private static ProjectWitness witness(Project project) {
		return new ProjectWitness(project.getName(), project.getTaskList().stream().map(PodReadPathsTest::witness).toList());
	}

	private static TaskWitness witness(Task task) {
		return new TaskWitness(task.getName(), task.getStart(), task.getEnd(), task.getDuration());
	}

	private static int findSeparator(byte[] source) {
		for (int i = 0; i + SEPARATOR.length <= source.length; i++) {
			if (Arrays.equals(source, i, i + SEPARATOR.length, SEPARATOR, 0, SEPARATOR.length))
				return i;
		}
		return -1;
	}

	private static byte[] join(byte[]... chunks) {
		byte[] result = new byte[Arrays.stream(chunks).mapToInt(chunk -> chunk.length).sum()];
		int offset = 0;
		for (byte[] chunk : chunks) {
			System.arraycopy(chunk, 0, result, offset, chunk.length);
			offset += chunk.length;
		}
		return result;
	}
}
