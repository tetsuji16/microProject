/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.exchange;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.model.calendar.WorkingHours;
import com.microproject.model.dependency.Dependency;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType.Kind;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.model.task.Task;
import com.microproject.collaboration.OperationLog;

class MpoTransactionBoundaryTest {
	@Test
	void validatedSnapshotPlanProducesReloadableArchive() throws Exception {
		Project project = loadSample();
		Path target = Files.createTempFile("mpof-plan-", ".mpo");
		try {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(target.toString());
			writer.setProject(project);
			writer.exportFile();
			assertTrue(Files.size(target) > 0L);
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project reopened = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			assertTrue(reopened.getTaskList().size() > 0, "planned archive must retain the MSP task snapshot");
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void failedReplacementLeavesExistingArchiveUntouched() throws Exception {
		Project project = loadSample();
		Path target = Files.createTempFile("mpof-plan-failure-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString());
			initial.setProject(project);
			initial.exportFile();
			byte[] before = Files.readAllBytes(target);
			MpoFileImporter failing = new MpoFileImporter() {
				@Override
				protected void moveTemporary(Path temporary, Path destination) throws IOException {
					throw new IOException("injected replacement failure");
				}
			};
			failing.setFileName(target.toString());
			failing.setProject(project);
			assertThrows(IOException.class, failing::exportFile);
			assertArrayEquals(before, Files.readAllBytes(target));
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	/** Windows can refuse to replace a file while another program reads it, and that is usually a moment (#4140). */
	@Test
	void aBriefRefusalToReplaceTheDocumentDoesNotFailTheSave(@TempDir Path folder) throws Exception {
		Project project = loadSample();
		Path target = folder.resolve("busy.mpo");
		export(new MpoFileImporter(), project, target);
		((Task) project.getTaskOutlineIterator().next()).setName("Edited");
		int[] moves = new int[1];
		export(new MpoFileImporter() {
			@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
				if (++moves[0] <= 2) throw new AccessDeniedException(destination.toString());
				super.moveTemporary(temporary, destination);
			}
		}, project, target);
		assertEquals(3, moves[0]);
		assertSavedName("Edited", target);
	}

	/** The same with a real reader; whether the system refuses the first move then is up to the platform. */
	@Test
	void aReaderThatHasTheDocumentOpenForAMomentDoesNotFailTheSave(@TempDir Path folder) throws Exception {
		Project project = loadSample();
		Path target = folder.resolve("read.mpo");
		export(new MpoFileImporter(), project, target);
		((Task) project.getTaskOutlineIterator().next()).setName("Edited");
		int[] moves = new int[1];
		export(new MpoFileImporter() {
			@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
				if (moves[0]++ > 0) {
					super.moveTemporary(temporary, destination);
					return;
				}
				try (var reader = Files.newByteChannel(destination)) {
					super.moveTemporary(temporary, destination);
				}
			}
		}, project, target);
		assertSavedName("Edited", target);
	}

	@Test
	void aLastingRefusalKeepsTheDocumentAndReportsTheRefusal(@TempDir Path folder) throws Exception {
		Project project = loadSample();
		Path target = folder.resolve("denied.mpo");
		export(new MpoFileImporter(), project, target);
		byte[] before = Files.readAllBytes(target);
		((Task) project.getTaskOutlineIterator().next()).setName("Edited");
		var denied = new MpoFileImporter() {
			@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
				throw new AccessDeniedException(destination.toString());
			}
		};
		assertThrows(AccessDeniedException.class, () -> export(denied, project, target));
		assertArrayEquals(before, Files.readAllBytes(target));
		try (var files = Files.list(folder)) {
			assertEquals(List.of(), files.filter(file -> file.toString().endsWith(".tmp")).toList(), "a staged archive was left");
		}
	}

	/** A sync client refuses the move while it puts another editor's version there; that version must not be overwritten. */
	@Test
	void aFileThatArrivesDuringTheWaitIsNotOverwritten(@TempDir Path folder) throws Exception {
		Project project = loadSample();
		Path target = folder.resolve("synced.mpo");
		export(new MpoFileImporter(), project, target);
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		Project remote = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
		var remoteTasks = remote.getTaskOutlineIterator();
		remoteTasks.next();
		((Task) remoteTasks.next()).setName("Edited elsewhere");
		Path arriving = folder.resolve("arriving.mpo");
		Files.copy(target, arriving);
		export(new MpoFileImporter(), remote, arriving);
		byte[] arrived = Files.readAllBytes(arriving);

		((Task) project.getTaskOutlineIterator().next()).setName("Edited here");
		var synced = new MpoFileImporter() {
			@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
				if (Files.exists(arriving)) {
					Files.move(arriving, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
					throw new AccessDeniedException(destination.toString());
				}
				super.moveTemporary(temporary, destination);
			}
		};
		assertThrows(AccessDeniedException.class, () -> export(synced, project, target));
		assertArrayEquals(arrived, Files.readAllBytes(target));

		export(new MpoFileImporter(), project, target);
		try (var in = Files.newInputStream(target)) {
			var tasks = new MpoFileImporter().loadProject(in).getTaskOutlineIterator();
			assertEquals("Edited here", ((Task) tasks.next()).getName());
			assertEquals("Edited elsewhere", ((Task) tasks.next()).getName());
		}
	}

	private static void export(MpoFileImporter writer, Project project, Path target) throws Exception {
		writer.setFileName(target.toString());
		writer.setProject(project);
		writer.exportFile();
	}

	private static void assertSavedName(String expected, Path target) throws Exception {
		try (var in = Files.newInputStream(target)) {
			assertEquals(expected, ((Task) new MpoFileImporter().loadProject(in).getTaskOutlineIterator().next()).getName());
		}
	}

	@Test
	void failedMergedReplacementKeepsArchiveModelAndReservedOperationIds() throws Exception {
		Project project = loadSample();
		Path target = Files.createTempFile("mpof-merge-failure-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString());
			initial.setProject(project);
			initial.exportFile();
			byte[] archiveBefore = Files.readAllBytes(target);
			Object state = operationState(project);
			int operationCountBefore = ((List<?>) field(state, "operations")).size();
			Task task = (Task) project.getTaskOutlineIterator().next();
			String changedName = task.getName() + " (local edit)";
			task.setName(changedName);

			MpoFileImporter failing = new MpoFileImporter() {
				@Override
				protected void moveTemporary(Path temporary, Path destination) throws IOException {
					throw new IOException("injected replacement failure");
				}
			};
			failing.setFileName(target.toString());
			failing.setProject(project);
			assertThrows(IOException.class, failing::exportFile);
			assertArrayEquals(archiveBefore, Files.readAllBytes(target));
			assertEquals(changedName, task.getName(), "a failed merge must not replace the live project");
			List<String> reserved = operationIds(state);
			assertEquals(operationCountBefore + 1, reserved.size(), "the edit keeps one reserved operation");
			assertThrows(IOException.class, failing::exportFile);
			assertEquals(reserved, operationIds(state), "a retry must not issue new operation IDs");

			MpoFileImporter retry = new MpoFileImporter();
			retry.setFileName(target.toString());
			retry.setProject(project);
			retry.exportFile();
			assertEquals(reserved, operationIds(state), "the successful retry must write the reserved IDs");
			assertEquals(reserved, archivedOperationIds(target));
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void partialApplyIsExplicitAndRetryableAfterArchiveReplacement() throws Exception {
		Project original = loadSample();
		Path target = Files.createTempFile("mpof-partial-apply-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString());
			initial.setProject(original);
			initial.exportFile();

			// A second editor produces a committed operation in the archive.
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project concurrent = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			Task concurrentTask = (Task) concurrent.getTaskOutlineIterator().next();
			concurrentTask.setName(concurrentTask.getName() + " (concurrent)");
			MpoFileImporter concurrentWriter = new MpoFileImporter();
			concurrentWriter.setFileName(target.toString());
			concurrentWriter.setProject(concurrent);
			concurrentWriter.exportFile();

			AtomicBoolean failOnce = new AtomicBoolean(true);
			MpoFileImporter retrying = new MpoFileImporter() {
				@Override
				protected void applyMergedOperationsOnEdt(Project project,
						java.util.List<OperationLog.Operation> operations,
						java.util.Set<String> alreadyAppliedOperationIds) throws IOException {
					if (project == original && failOnce.getAndSet(false))
						throw new IOException("injected apply failure");
					super.applyMergedOperationsOnEdt(project, operations, alreadyAppliedOperationIds);
				}
			};
			retrying.setFileName(target.toString());
			retrying.setProject(original);
			assertThrows(MpoPartialApplyException.class, retrying::exportFile,
				"a post-replacement apply failure must be explicit and retryable");
			retrying.exportFile();
			assertTrue(Files.size(target) > 0L, "retry must leave a readable archive");
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void reopeningAndEditingTheSameFieldAgainIsNotAConflict() throws Exception {
		Path target = Files.createTempFile("mpof-reopen-edit-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString()); initial.setProject(loadSample()); initial.exportFile();
			for (String name : List.of("first session", "second session", "third session")) {
				MpoFileImporter reader = new MpoFileImporter();
				reader.setProjectFactory(ProjectFactory.getInstance());
				Project session = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
				((Task) session.getTaskOutlineIterator().next()).setName(name);
				MpoFileImporter writer = new MpoFileImporter();
				writer.setFileName(target.toString()); writer.setProject(session); writer.exportFile();
				MpoFileImporter check = new MpoFileImporter();
				check.setProjectFactory(ProjectFactory.getInstance());
				Project reloaded = check.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
				assertEquals(name, ((Task) reloaded.getTaskOutlineIterator().next()).getName());
			}
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void laterEditMustSurviveRemoteMergeCommit() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-later-edit-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString()); initial.setProject(local); initial.exportFile();
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project remote = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			Task remoteTask = (Task) remote.getTaskOutlineIterator().next();
			remoteTask.setName("remote edit");
			MpoFileImporter remoteWriter = new MpoFileImporter();
			remoteWriter.setFileName(target.toString()); remoteWriter.setProject(remote); remoteWriter.exportFile();
			Task localTask = (Task) local.getTaskOutlineIterator().next();
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
					super.moveTemporary(temporary, destination);
					localTask.setName("later local edit");
				}
			};
			writer.setFileName(target.toString()); writer.setProject(local);
			assertThrows(MpoPartialApplyException.class, writer::exportFile);
			assertEquals("later local edit", localTask.getName());
			assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
			assertEquals("later local edit", localTask.getName());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void laterDifferentFieldSurvivesMergeAndRetry() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-later-notes-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString()); initial.setProject(local); initial.exportFile();
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project remote = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			((Task) remote.getTaskOutlineIterator().next()).setName("remote edit");
			MpoFileImporter remoteWriter = new MpoFileImporter();
			remoteWriter.setFileName(target.toString()); remoteWriter.setProject(remote); remoteWriter.exportFile();
			Task localTask = (Task) local.getTaskOutlineIterator().next();
			AtomicBoolean editOnce = new AtomicBoolean(true);
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
					super.moveTemporary(temporary, destination);
					if (editOnce.getAndSet(false)) localTask.setNotes("later notes");
				}
			};
			writer.setFileName(target.toString()); writer.setProject(local);
			assertThrows(MpoPartialApplyException.class, writer::exportFile,
				"the later notes are not in the archive, so this save must not report success");
			assertEquals("later notes", localTask.getNotes());
			writer.exportFile();
			assertTrue(writer.confirmSavedState(), "a merged save must leave the project confirmed as saved");
			assertEquals("remote edit", localTask.getName());
			assertEquals("later notes", localTask.getNotes());
			Project reopened = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			Task reopenedTask = (Task) reopened.getTaskOutlineIterator().next();
			assertEquals("remote edit", reopenedTask.getName());
			assertEquals("later notes", reopenedTask.getNotes());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void laterDurationEditMustNotBeReportedAsSaved() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-later-duration-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString()); initial.setProject(local); initial.exportFile();
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project remote = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			((Task) remote.getTaskOutlineIterator().next()).setName("remote edit");
			MpoFileImporter remoteWriter = new MpoFileImporter();
			remoteWriter.setFileName(target.toString()); remoteWriter.setProject(remote); remoteWriter.exportFile();
			Task localTask = (Task) local.getTaskOutlineIterator().next();
			long laterDuration = localTask.getDuration() + 8L * 60 * 60 * 1000;
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
					super.moveTemporary(temporary, destination);
					localTask.setDuration(laterDuration);
				}
			};
			writer.setFileName(target.toString()); writer.setProject(local);
			assertThrows(MpoPartialApplyException.class, writer::exportFile);
			assertEquals(laterDuration, localTask.getDuration());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}
	@Test
	void failedMergePreflightRemovesStagedArchive() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-preflight-cleanup-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString()); initial.setProject(local); initial.exportFile();
			byte[] before = Files.readAllBytes(target);
			Path[] stage = new Path[1];
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected java.io.File createTemporaryFile(java.io.File destination) throws IOException {
					java.io.File file = super.createTemporaryFile(destination);
					stage[0] = file.toPath();
					return file;
				}
				@Override protected void verifyMergeApplicability(Project source, MpoCapture captured,
						List<OperationLog.Operation> operations, java.util.Set<String> applied) throws IOException {
					throw new IOException("injected preflight failure");
				}
			};
			writer.setFileName(target.toString()); writer.setProject(local);
			assertThrows(IOException.class, writer::exportFile);
			assertTrue(stage[0] != null && !Files.exists(stage[0]));
			assertArrayEquals(before, Files.readAllBytes(target));
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void laterNotesOnSameFieldMustSurviveRemoteMerge() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-later-same-notes-", ".mpo");
		try {
			MpoFileImporter initial = new MpoFileImporter();
			initial.setFileName(target.toString()); initial.setProject(local); initial.exportFile();
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project remote = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			((Task) remote.getTaskOutlineIterator().next()).setNotes("remote notes");
			MpoFileImporter remoteWriter = new MpoFileImporter();
			remoteWriter.setFileName(target.toString()); remoteWriter.setProject(remote); remoteWriter.exportFile();
			Task localTask = (Task) local.getTaskOutlineIterator().next();
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
					super.moveTemporary(temporary, destination);
					localTask.setNotes("later local notes");
				}
			};
			writer.setFileName(target.toString()); writer.setProject(local);
			assertThrows(MpoPartialApplyException.class, writer::exportFile);
			assertEquals("later local notes", localTask.getNotes());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void editDuringInitialSaveMustNotBeReportedAsSaved() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-initial-later-edit-", ".mpo");
		try {
			Task localTask = (Task) local.getTaskOutlineIterator().next();
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
					super.moveTemporary(temporary, destination);
					localTask.setName("later local edit");
				}
			};
			writer.setFileName(target.toString()); writer.setProject(local);
			assertThrows(MpoPartialApplyException.class, writer::exportFile);
			assertEquals("later local edit", localTask.getName());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void editBeforeReplacementIsNotReportedAsSaved() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-edit-before-replace-", ".mpo");
		try {
			Task localTask = (Task) local.getTaskOutlineIterator().next();
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected java.io.File createTemporaryFile(java.io.File destination) throws IOException {
					localTask.setName("edit while staging");
					return super.createTemporaryFile(destination);
				}
			};
			writer.setFileName(target.toString()); writer.setProject(local);
			assertThrows(MpoPartialApplyException.class, writer::exportFile);
			assertEquals("edit while staging", localTask.getName());
			assertFalse(writer.confirmSavedState());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void linkedChildSaveMarksSavedOnlyWhenNoEditRacedTheExport() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-child-save-", ".mpo");
		try {
			local.setGroupDirty(true);
			var clean = new FileImporterPortAdapter("mpo", MpoFileImporter::new);
			assertTrue(clean.exportProject(local, new com.microproject.port.ExportPort.ExportRequest(target, true)).succeeded());
			assertFalse(local.needsSaving(), "an unraced save marks the project saved");

			Task task = (Task) local.getTaskOutlineIterator().next();
			var racing = new FileImporterPortAdapter("mpo", () -> new MpoFileImporter() {
				@Override public void exportFile() throws Exception {
					super.exportFile();
					task.setNotes("edited after the commit");
					local.setDirty(true); // the edit route marks the project modified
				}
			});
			var result = racing.exportProject(local, new com.microproject.port.ExportPort.ExportRequest(target, true));
			assertFalse(result.succeeded());
			assertTrue(local.needsSaving(), "an edit made after the save must stay unsaved");
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void editAfterCommitLeavesProjectUnconfirmed() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-edit-after-commit-", ".mpo");
		try {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(target.toString()); writer.setProject(local); writer.exportFile();
			assertTrue(writer.confirmSavedState());
			((Task) local.getTaskOutlineIterator().next()).setNotes("after the commit");
			assertFalse(writer.confirmSavedState());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}


	@Test
	void authoredActualsAfterReplacementDoNotAcknowledgeTheEarlierArchive() throws Exception {
		AuthoredProgressFixture fixture = authoredProgressFixture();
		Path target = Files.createTempFile("mpof-progress-after-replacement-", ".mpo");
		try {
			MpoFileImporter writer = new MpoFileImporter() {
				@Override protected void moveTemporary(Path temporary, Path destination) throws IOException {
					super.moveTemporary(temporary, destination);
					try {
						javax.swing.SwingUtilities.invokeAndWait(() -> applyAuthoredProgress(fixture.task()));
					} catch (InterruptedException failure) {
						Thread.currentThread().interrupt();
						throw new IOException("Interrupted before native save validation", failure);
					} catch (java.lang.reflect.InvocationTargetException failure) {
						throw new IOException("Could not stage the late actual progress", failure.getCause());
					}
				}
			};
			writer.setFileName(target.toString());
			writer.setProject(fixture.project());
			assertThrows(MpoPartialApplyException.class, writer::exportFile);
			assertTrue(Files.size(target) > 0);
			assertFalse(writer.confirmSavedState());
			assertTrue(fixture.project().needsSaving());
			assertEquals(0.5D, fixture.task().getPercentComplete(), 0.00001D);
			assertEquals(2L * fixture.day(), fixture.assignment().getActualWork(null));
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project reopened = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			NormalTask saved = (NormalTask) reopened.getTaskList().stream()
				.filter(t -> "Authored progress".equals(t.getName())).findFirst().orElseThrow();
			assertEquals(0.5D, saved.getPercentComplete(), 0.00001D);
			assertEquals(0L, saved.getActualWork(null));
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void authoredActualsAfterArchiveCommitCannotBeConfirmedByUnchangedDisplayProgress() throws Exception {
		AuthoredProgressFixture fixture = authoredProgressFixture();
		Project project = fixture.project();
		NormalTask task = fixture.task();
		var assignment = fixture.assignment();
		long day = fixture.day();
		Path target = Files.createTempFile("mpof-progress-after-commit-", ".mpo");
		try {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(target.toString());
			writer.setProject(project);
			writer.exportFile();
			assertTrue(writer.confirmSavedState(), "unraced archive must confirm");
			byte[] before = Files.readAllBytes(target);
			List<String> originalJournal = archivedOperationIds(target);
			// The real task-sheet workflow does not rely on the cell editor's visible-value
			// shortcut: actuals can change while its already-visible scalar stays at 50%.
			javax.swing.SwingUtilities.invokeAndWait(() -> applyAuthoredProgress(task));
			assertEquals(0.5D, task.getPercentComplete(), 0.00001D);
			assertEquals(2L * day, assignment.getActualWork(null));
			assertArrayEquals(before, Files.readAllBytes(target), "late actuals are only in the live model");
			assertFalse(writer.confirmSavedState(), "the saved scalar did not capture this authored actual progress");
			assertTrue(project.needsSaving());

			// A retry owns the live committed generation and preserves the existing
			// scalar journal meaning. There was no new scalar operation to append.
			var typed = new FileImporterPortAdapter("mpo", MpoFileImporter::new);
			assertTrue(typed.exportProject(project, new com.microproject.port.ExportPort.ExportRequest(target, true)).succeeded());
			assertFalse(project.needsSaving());
			assertEquals(originalJournal, archivedOperationIds(target));
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project reopened = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			NormalTask saved = (NormalTask) reopened.getTaskList().stream()
				.filter(t -> "Authored progress".equals(t.getName())).findFirst().orElseThrow();
			assertEquals(0.5D, saved.getPercentComplete(), 0.00001D);
			assertEquals(2L * day, saved.getActualWork(null));
			assertEquals(2L * day, saved.getRemainingWork());

			long ackedRevision = project.getMutationState().authoredProgressRevision();
			javax.swing.SwingUtilities.invokeAndWait(() -> applyAuthoredProgress(task));
			assertEquals(ackedRevision, project.getMutationState().authoredProgressRevision(),
				"repeating an already-materialized percentage does not invalidate a save");
			var noOpWriter = new MpoFileImporter();
			noOpWriter.setFileName(target.toString());
			noOpWriter.setProject(project);
			noOpWriter.exportFile();
			assertTrue(noOpWriter.confirmSavedState());
			assertEquals(originalJournal, archivedOperationIds(target));
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}



	@Test
	void typedSaveDoesNotClearOffEdtActualEditBetweenConfirmationAndMarkSaved() throws Exception {
		AuthoredProgressFixture fixture = authoredProgressFixture();
		fixture.project().setDirty(true);
		var firstCheck = new AtomicBoolean();
		var typed = new FileImporterPortAdapter("mpo", () -> new MpoFileImporter() {
			@Override public boolean confirmSavedState() {
				boolean accepted = super.confirmSavedState();
				assertTrue(accepted);
				assertFalse(javax.swing.SwingUtilities.isEventDispatchThread());
				firstCheck.set(true);
				applyAuthoredProgress(fixture.task());
				return accepted;
			}
		});
		Path target = Files.createTempFile("mpof-progress-typed-race-", ".mpo");
		try {
			var result = typed.exportProject(fixture.project(),
				new com.microproject.port.ExportPort.ExportRequest(target, true));
			assertTrue(firstCheck.get());
			assertFalse(result.succeeded());
			assertTrue(fixture.project().needsSaving());
			assertEquals(2L * fixture.day(), fixture.assignment().getActualWork(null));
			assertTrue(Files.size(target) > 0L);
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@Test
	void interruptedTypedSaveCannotQueueADeferredCleanAcknowledgment() throws Exception {
		AuthoredProgressFixture fixture = authoredProgressFixture();
		fixture.project().setDirty(true);
		var confirmedBeforeInterruption = new AtomicBoolean();
		var typed = new FileImporterPortAdapter("mpo", () -> new MpoFileImporter() {
			@Override public boolean confirmSavedState() {
				boolean accepted = super.confirmSavedState();
				assertFalse(javax.swing.SwingUtilities.isEventDispatchThread());
				confirmedBeforeInterruption.set(accepted);
				Thread.currentThread().interrupt();
				return accepted;
			}
		});
		Path target = Files.createTempFile("mpof-interrupted-typed-ack-", ".mpo");
		var edtPaused = new java.util.concurrent.CountDownLatch(1);
		var releaseEdt = new java.util.concurrent.CountDownLatch(1);
		javax.swing.SwingUtilities.invokeLater(() -> {
			edtPaused.countDown();
			try {
				releaseEdt.await(15L, java.util.concurrent.TimeUnit.SECONDS);
			} catch (InterruptedException failure) {
				Thread.currentThread().interrupt();
			}
		});
		try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
			try {
				assertTrue(edtPaused.await(5L, java.util.concurrent.TimeUnit.SECONDS));
				var result = worker.submit(() -> {
					try {
						return typed.exportProject(fixture.project(),
							new com.microproject.port.ExportPort.ExportRequest(target, true));
					} finally {
						Thread.interrupted(); // clear only this test's worker before shutting it down
					}
				}).get(8L, java.util.concurrent.TimeUnit.SECONDS);
				assertTrue(confirmedBeforeInterruption.get());
				assertFalse(result.succeeded(), "interrupted caller cannot accept the save");
				assertTrue(fixture.project().needsSaving());
				assertTrue(Files.size(target) > 0L);
			} finally {
				releaseEdt.countDown();
			}
			javax.swing.SwingUtilities.invokeAndWait(() -> { });
			assertTrue(fixture.project().needsSaving(), "draining the EDT must not clean the cancelled acknowledgment");
		} finally {
			releaseEdt.countDown();
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	private static final long ONE_HOUR = com.microproject.datatype.Duration.getInstance(
		60D, com.microproject.datatype.TimeUnit.MINUTES);

	private static Project scalarProject() {
		var history = new com.microproject.undo.DataFactoryUndoController();
		var project = Project.createProject(com.microproject.model.resource.ResourcePool.createRourcePool("local", history), history);
		project.initialize(false, false);
		project.setName("Task scalars");
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setUniqueId(11);
		task.setName("Service");
		task.setDuration(3_600_000L);
		project.recalculate();
		project.setDirty(true);
		return project;
	}

	private static MpoFileImporter exportScalars(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		return writer;
	}

	private static Object scalar(Project project, String field) {
		var task = (NormalTask) project.findByUniqueId(11);
		return switch (field) {
			case "priority" -> Integer.valueOf(task.getPriority());
			case "number" -> Double.valueOf(task.getCustomNumber(0));
			case "cost" -> Double.valueOf(task.getCustomCost(9));
			case "flag" -> Boolean.valueOf(task.getCustomFlag(19));
			case "text" -> task.getCustomText(29);
			default -> Long.valueOf(task.getCustomDuration(0));
		};
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({
		"priority,false", "priority,true", "number,false", "number,true", "duration,false", "duration,true",
		"text,false", "text,true", "cost,false", "cost,true", "flag,false", "flag,true"
	})
	void committedTaskEditsCannotBeAcknowledgedAgainstAnEarlierFile(String field, boolean preliminary,
			@org.junit.jupiter.api.io.TempDir Path directory) throws Exception {
		Project p = scalarProject();
		var task = (NormalTask) p.findByUniqueId(11);
		Path file = directory.resolve("ordinary.mpo");
		var old = scalar(p, field);
		var writer = exportScalars(p, file);
		byte[] bytes = Files.readAllBytes(file);
		var modified = Files.getLastModifiedTime(file);
		if (preliminary) assertTrue(writer.confirmSavedState());
		switch (field) {
			case "priority" -> task.setPriority(901);
			case "number" -> task.getCustomFields().setCustomNumber(0, 0.12);
			case "cost" -> task.getCustomFields().setCustomCost(9, 815D);
			case "flag" -> task.getCustomFields().setCustomFlag(19, true);
			case "duration" -> task.setCustomDuration(0, ONE_HOUR);
			case "text" -> task.getCustomFields().setCustomText(29, " 仕様変更 ");
		}
		var edited = scalar(p, field);
		assertNotEquals(old, edited);
		p.setDirty(true);
		var history = p.getUndoController().getUndoNames(30);
		if (!preliminary) assertFalse(writer.confirmSavedState());
		assertFalse(writer.markSavedAfterConfirmation(p));
		assertTrue(p.needsSaving());
		assertEquals(edited, scalar(p, field));
		assertEquals(history, p.getUndoController().getUndoNames(30));
		assertArrayEquals(bytes, Files.readAllBytes(file));
		assertEquals(modified, Files.getLastModifiedTime(file));
		assertEquals(old, scalar(readProject(bytes), field));
		var retry = exportScalars(p, file);
		assertTrue(retry.confirmSavedState());
		assertTrue(retry.markSavedAfterConfirmation(p));
		assertFalse(p.needsSaving());
		assertEquals(edited, scalar(readProject(Files.readAllBytes(file)), field));
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void taskSheetTextEditSurvivesStagingAndReplacement(boolean replaced,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		var task = p.findByUniqueId(11);
		task.setCustomText(29, "first");
		Path file = dir.resolve("stage.mpo");
		assertTrue(exportScalars(p, file).markSavedAfterConfirmation(p));
		byte[] original = Files.readAllBytes(file);
		task.setCustomText(29, "staged");
		var edit = new java.util.concurrent.FutureTask<Void>(() -> {
			var context = new com.microproject.field.FieldContext();
			context.setTaskSheetUpdate(true);
			var field = com.microproject.configuration.FieldDictionary.getInstance().getFieldFromId("Field.customText30");
			field.setValue(task, this, "late", context);
			return null;
		});
		var writer = new MpoFileImporter() {
			private void editOnEdt() {
				javax.swing.SwingUtilities.invokeLater(edit);
				try {
					edit.get(10, java.util.concurrent.TimeUnit.SECONDS);
				} catch (Exception failure) {
					throw new AssertionError(failure);
				}
			}
			@Override protected java.io.File createTemporaryFile(java.io.File target) throws IOException {
				if (!replaced) editOnEdt();
				return super.createTemporaryFile(target);
			}
			@Override protected void moveTemporary(Path from, Path to) throws IOException {
				super.moveTemporary(from, to);
				if (replaced) editOnEdt();
			}
		};
		writer.setProject(p);
		writer.setFileName(file.toString());
		if (replaced) assertThrows(MpoPartialApplyException.class, writer::exportFile);
		else {
			assertThrows(IOException.class, writer::exportFile);
			assertArrayEquals(original, Files.readAllBytes(file));
		}
		assertFalse(writer.confirmSavedState());
		assertTrue(p.needsSaving());
		assertEquals("late", task.getCustomText(29));
		assertEquals(replaced ? "staged" : "first", readProject(Files.readAllBytes(file)).findByUniqueId(11).getCustomText(29));
		assertTrue(exportScalars(p, file).markSavedAfterConfirmation(p));
		assertEquals("late", readProject(Files.readAllBytes(file)).findByUniqueId(11).getCustomText(29));
	}

	/** Issue #2405: a document-owned task-table layout applied after the file was written stays unsaved. */
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	void columnLayoutChangedAfterWritingIsNotAcknowledged(boolean saveAs, @org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		var p = scalarProject();
		var other = scalarProject();
		p.setFieldArray(nameLayout(310));
		other.setFieldArray(nameLayout(310));
		Path file = dir.resolve("layout.mpo");
		assertTrue(exportScalars(p, file).markSavedAfterConfirmation(p));
		assertEquals(310, readProject(Files.readAllBytes(file)).getFieldArray().getWidth(0));
		p.setDirty(true);
		Path target = saveAs ? dir.resolve("layout-copy.mpo") : file;
		var writer = exportScalars(p, target);
		assertTrue(writer.confirmSavedState(), "preliminary confirmation before the late edit");
		other.setFieldArray(nameLayout(499));
		assertTrue(writer.confirmSavedState(), "another document's preset is not this document's edit");
		p.setFieldArray(nameLayout(499));
		assertFalse(writer.confirmSavedState());
		assertFalse(writer.markSavedAfterConfirmation(p));
		assertTrue(p.needsSaving());
		assertEquals(310, readProject(Files.readAllBytes(target)).getFieldArray().getWidth(0));
		p.setFieldArray(nameLayout(310));
		assertTrue(writer.confirmSavedState(), "returning to the written layout is not an unsaved edit");
		p.setFieldArray(nameLayout(499));
		assertTrue(exportScalars(p, target).markSavedAfterConfirmation(p));
		assertFalse(p.needsSaving());
		assertEquals(499, readProject(Files.readAllBytes(target)).getFieldArray().getWidth(0));
	}

	@Test
	void columnLayoutChangedWhileStagingFailsBeforeReplacement(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		p.setFieldArray(nameLayout(310));
		Path file = dir.resolve("staging.mpo");
		assertTrue(exportScalars(p, file).markSavedAfterConfirmation(p));
		byte[] original = Files.readAllBytes(file);
		p.setDirty(true);
		var writer = new MpoFileImporter() {
			@Override protected java.io.File createTemporaryFile(java.io.File target) throws IOException {
				p.setFieldArray(nameLayout(499));
				return super.createTemporaryFile(target);
			}
		};
		writer.setProject(p);
		writer.setFileName(file.toString());
		assertThrows(IOException.class, writer::exportFile);
		assertFalse(writer.confirmSavedState());
		assertArrayEquals(original, Files.readAllBytes(file));
		assertTrue(p.needsSaving());
	}

	private static com.microproject.view.configuration.SpreadSheetFieldArray nameLayout(int nameWidth) {
		var dictionary = com.microproject.configuration.FieldDictionary.getInstance();
		var layout = new com.microproject.view.configuration.SpreadSheetFieldArray();
		layout.add(dictionary.getFieldFromId("Field.name"));
		layout.add(dictionary.getFieldFromId("Field.duration"));
		layout.setWidths(new java.util.ArrayList<>(List.of(nameWidth, 88)));
		layout.setManualWidths(new java.util.ArrayList<>(List.of(true, false)));
		return layout;
	}

	@Test
	void textReceiptDistinguishesMissingEmptyAndEqualHashes(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		var task = p.findByUniqueId(11);
		task.setCustomText(0, "FB");
		Path path = dir.resolve("text.mpo");
		var writer = exportScalars(p, path);
		task.setCustomText(0, new String("FB"));
		assertTrue(writer.confirmSavedState());
		task.setCustomText(0, "Ea"); // Same String.hashCode(), not the same saved text.
		assertFalse(writer.confirmSavedState());
		task.setCustomText(0, "FB");
		task.setCustomText(29, "");
		assertFalse(writer.confirmSavedState());
		task.setCustomText(29, null);
		assertTrue(writer.markSavedAfterConfirmation(p));
		task.setCustomText(0, "retry");
		p.setDirty(true);
		var retry = exportScalars(p, path);
		task.setCustomText(0, "FB");
		assertFalse(writer.markSavedAfterConfirmation(p), "a retry supersedes the earlier receipt");
		assertTrue(p.needsSaving());
		task.setCustomText(0, "retry");
		assertTrue(retry.markSavedAfterConfirmation(p));
		assertEquals("retry", readProject(Files.readAllBytes(path)).findByUniqueId(11).getCustomText(0));
	}

	@Test
	void rawScalarsDistinguishRoundedValuesButAcceptExactReversals(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		var task = (NormalTask) p.findByUniqueId(11);
		task.setCustomNumber(0, 0.124);
		var writer = exportScalars(p, dir.resolve("a.mpo"));
		assertTrue(writer.confirmSavedState());
		task.setCustomNumber(0, 0.125); // Both project to the same MSPDI number.
		assertFalse(writer.confirmSavedState());
		task.setCustomNumber(0, 0.124);
		task.setCustomNumber(19, -0.0D);
		assertFalse(writer.confirmSavedState());
		task.setCustomNumber(19, 0.0D);
		task.getCustomFields().setCustomDuration(9, ONE_HOUR);
		assertFalse(writer.confirmSavedState());
		task.setCustomDuration(9, 0L);
		task.setPriority(901);
		task.setPriority(500);
		p.setDirty(true);
		assertTrue(writer.markSavedAfterConfirmation(p));
		assertTrue(writer.confirmSavedState());
		task.setPriority(901);
		var newer = exportScalars(p, dir.resolve("b.mpo"));
		assertTrue(newer.confirmSavedState());
		task.setPriority(500);
		p.setDirty(true);
		assertFalse(writer.markSavedAfterConfirmation(p), "a superseded receipt must not clear a new edit");
		assertFalse(newer.markSavedAfterConfirmation(p));
		assertTrue(p.needsSaving());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.CsvSource({"false,true", "true,true", "true,false"})
	void previousReceiptCannotCleanDuringReplacement(boolean preliminary, boolean replace,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project p = scalarProject();
		Task task = p.findByUniqueId(11);
		Path file = dir.resolve("reserved.mpo");
		var previous = exportScalars(p, file);
		byte[] original = Files.readAllBytes(file);
		if (preliminary) assertTrue(previous.confirmSavedState());
		task.setPriority(901);
		p.setDirty(true);
		var entered = new AtomicBoolean();
		var confirmed = new AtomicBoolean();
		var accepted = new AtomicBoolean();
		var next = new MpoFileImporter() {
			@Override protected void moveTemporary(Path from, Path to) throws IOException {
				if (replace) super.moveTemporary(from, to);
				entered.set(true);
				// Run the user edit and an older callback on the EDT, outside the writer.
				var callback = new java.util.concurrent.FutureTask<Void>(() -> {
					task.setPriority(500);
					p.setDirty(true);
					confirmed.set(previous.confirmSavedState());
					accepted.set(previous.markSavedAfterConfirmation(p));
					return null;
				});
				javax.swing.SwingUtilities.invokeLater(callback);
				try {
					callback.get(10, java.util.concurrent.TimeUnit.SECONDS);
				} catch (Exception e) {
					throw new AssertionError("replacement must not hold the mutation coordinator", e);
				}
				if (!replace) throw new IOException("failed replacement");
			}
		};
		next.setProject(p);
		next.setFileName(file.toString());
		if (replace) assertThrows(MpoPartialApplyException.class, next::exportFile);
		else assertEquals("failed replacement", assertThrows(IOException.class, next::exportFile).getMessage());
		assertTrue(entered.get());
		assertFalse(confirmed.get());
		assertFalse(accepted.get());
		assertTrue(p.needsSaving());
		assertFalse(next.confirmSavedState());
		assertFalse(previous.markSavedAfterConfirmation(p), "do not resurrect an older ticket on failure");
		assertEquals(500, task.getPriority());
		assertEquals(replace ? 901 : 500, readProject(Files.readAllBytes(file)).findByUniqueId(11).getPriority());
		if (!replace) assertArrayEquals(original, Files.readAllBytes(file));
		assertTrue(exportScalars(p, file).markSavedAfterConfirmation(p));
		assertFalse(p.needsSaving());
		assertEquals(500, readProject(Files.readAllBytes(file)).findByUniqueId(11).getPriority());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"priority", "name", "manager", "notes", "text"})
	void previousReceiptAcknowledgedDuringStagingPreventsAnObsoleteReplacement(String field,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Project p = scalarProject();
		Task task = p.findByUniqueId(11);
		p.setManager("Manager A");
		p.setNotes("Notes A");
		Path file = dir.resolve("staging.mpo");
		var previous = exportScalars(p, file);
		byte[] original = Files.readAllBytes(file);
		switch (field) {
			case "priority" -> task.setPriority(901);
			case "text" -> task.setCustomText(29, "staged");
			case "name" -> p.setName("Task scalars B");
			case "manager" -> p.setManager("Manager B");
			case "notes" -> p.setNotes("Notes B");
		}
		p.setDirty(true);
		var accepted = new AtomicBoolean();
		var next = new MpoFileImporter() {
			@Override protected java.io.File createTemporaryFile(java.io.File target) throws IOException {
				switch (field) {
					case "priority" -> task.setPriority(500);
					case "text" -> task.setCustomText(29, null);
					case "name" -> p.setName("Task scalars");
					case "manager" -> p.setManager("Manager A");
					case "notes" -> p.setNotes("Notes A");
				}
				p.setDirty(true);
				accepted.set(previous.markSavedAfterConfirmation(p));
				return super.createTemporaryFile(target);
			}
		};
		next.setProject(p);
		next.setFileName(file.toString());
		assertThrows(IOException.class, next::exportFile);
		assertTrue(accepted.get());
		assertFalse(p.needsSaving());
		assertEquals(500, task.getPriority());
		assertEquals("Task scalars", p.getName());
		assertEquals("Manager A", p.getManager());
		assertEquals("Notes A", p.getNotes());
		assertArrayEquals(original, Files.readAllBytes(file));
		assertFalse(next.confirmSavedState());
	}

	@Test
	void typedSavePreservesUnrepresentedLateNumber(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		var typed = new FileImporterPortAdapter("mpo", () -> new MpoFileImporter() {
			@Override public boolean confirmSavedState() {
				assertTrue(super.confirmSavedState());
				p.findByUniqueId(11).setCustomNumber(0, 0.12);
				p.setDirty(true);
				return true;
			}
		});
		Path file = dir.resolve("typed.mpo");
		var result = typed.exportProject(p, new com.microproject.port.ExportPort.ExportRequest(file, true));
		assertFalse(result.succeeded());
		assertEquals(0.12, p.findByUniqueId(11).getCustomNumber(0));
		assertTrue(p.needsSaving());
		assertEquals(0.0, readProject(Files.readAllBytes(file)).findByUniqueId(11).getCustomNumber(0));
	}

	@Test
	void roundedEditAtReplacementRefusesTheCommittedReceipt(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		var task = (NormalTask) p.findByUniqueId(11);
		task.setCustomNumber(0, 0.124);
		var writer = new MpoFileImporter() {
			@Override protected void moveTemporary(Path from, Path to) throws IOException {
				super.moveTemporary(from, to);
				task.setCustomNumber(0, 0.125);
				p.setDirty(true);
			}
		};
		writer.setProject(p);
		writer.setFileName(dir.resolve("replaced.mpo").toString());
		assertThrows(MpoPartialApplyException.class, writer::exportFile);
		assertFalse(writer.confirmSavedState());
		assertEquals(0.125, task.getCustomNumber(0));
		assertTrue(p.needsSaving());
	}

	@Test
	void acceptedRemoteTaskMembershipKeepsLocalRawValues(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		Path path = dir.resolve("shared.mpo");
		var local = scalarProject();
		Task retained = local.findByUniqueId(11);
		retained.setCustomNumber(0, 0.124);
		retained.setCustomText(29, "retained");
		exportScalars(local, path);
		Project remote = readProject(Files.readAllBytes(path));
		Task added = (Task) remote.createLocalTaskNode(null).getImpl();
		added.setUniqueId(22);
		added.setName("Remote");
		remote.findByUniqueId(11).setNotes("Remote notes");
		remote.recalculate();
		exportScalars(remote, path);
		var first = exportScalars(local, path);
		assertTrue(first.markSavedAfterConfirmation(local));
		assertEquals("Remote notes", retained.getNotes());
		assertEquals(0.124, retained.getCustomNumber(0));
		assertEquals("retained", retained.getCustomText(29));
		assertEquals("Remote", local.findByUniqueId(22).getName());
		local.findByUniqueId(22).setCustomText(0, "new local edit");
		assertFalse(first.confirmSavedState());
		local.findByUniqueId(22).setCustomText(0, null);
		assertTrue(first.confirmSavedState());
		local.findByUniqueId(22).setCustomDuration(0, ONE_HOUR);
		assertFalse(first.confirmSavedState());
		local.findByUniqueId(22).setCustomDuration(0, 0);
		// Both editors open the version containing the creation. Otherwise the journal
		// correctly treats an unseen create/delete pair as an unapproved conflict.
		local = readProject(Files.readAllBytes(path));
		retained = local.findByUniqueId(11);
		retained.setCustomNumber(0, 0.124);
		remote = readProject(Files.readAllBytes(path));
		remote.removeExternal(remote.findByUniqueId(22));
		exportScalars(remote, path);
		var second = exportScalars(local, path);
		assertTrue(second.markSavedAfterConfirmation(local));
		org.junit.jupiter.api.Assertions.assertNull(local.findByUniqueId(22));
		assertEquals(0.124, retained.getCustomNumber(0));
	}

	@Test
	void reusedTaskUidAndWrongDocumentAreNotTheCapturedOwner(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		var writer = exportScalars(p, dir.resolve("one.mpo"));
		var other = scalarProject();
		assertFalse(writer.markSavedAfterConfirmation(other));
		assertTrue(other.needsSaving());
		p.removeExternal(p.findByUniqueId(11));
		Task otherRow = (Task) p.createLocalTaskNode(null).getImpl();
		otherRow.setUniqueId(11);
		otherRow.setName("Service");
		p.setDirty(true);
		assertFalse(writer.confirmSavedState());
		assertFalse(writer.markSavedAfterConfirmation(p));
		assertTrue(p.needsSaving());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"priority", "number", "duration", "text", "cost", "flag"})
	void concurrentScalarStoresWaitForFinalClean(String field, @org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var p = scalarProject();
		var task = (NormalTask) p.findByUniqueId(11);
		var writer = exportScalars(p, dir.resolve("clean.mpo"));
		var started = new java.util.concurrent.CountDownLatch(1);
		var edit = new Thread(() -> {
			started.countDown();
			switch (field) {
				case "priority" -> task.setPriority(901);
				case "number" -> task.getCustomFields().setCustomNumber(0, 0.12);
				case "cost" -> task.getCustomFields().setCustomCost(9, 815D);
				case "flag" -> task.getCustomFields().setCustomFlag(19, true);
				case "duration" -> task.getCustomFields().setCustomDuration(0, ONE_HOUR);
				case "text" -> task.getCustomFields().setCustomText(29, "new value");
			}
			p.setDirty(true);
		}, "late-task-store");
		try (var scope = p.getMutationState().begin()) {
			assertTrue(writer.confirmSavedState());
			edit.start();
			assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
			com.microproject.testsupport.TestAwait.awaitTrue(
				() -> !edit.isAlive() || edit.getState() == Thread.State.WAITING, java.time.Duration.ofSeconds(5),
				"the storage setter must wait for the save boundary");
			assertTrue(edit.isAlive());
			assertTrue(writer.markSavedAfterConfirmation(p));
			assertFalse(p.needsSaving());
		} finally {
			edit.join(5_000);
		}
		assertFalse(edit.isAlive());
		assertTrue(p.needsSaving());
		assertFalse(writer.confirmSavedState());
		assertFalse(writer.markSavedAfterConfirmation(p));
		assertTrue(p.needsSaving());
	}

	private AuthoredProgressFixture authoredProgressFixture() {
		var undo = new com.microproject.undo.DataFactoryUndoController();
		var pool = com.microproject.model.resource.ResourcePool.createRourcePool("progress-save-ack", undo);
		Project project = Project.createProject(pool, undo);
		project.initialize(false, false);
		var task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName("Authored progress");
		long day = com.microproject.options.CalendarOption.getInstance().getMillisPerDay();
		task.setDuration(4L * day);
		var resource = pool.createScriptedResource();
		var assignment = com.microproject.model.assignment.AssignmentService.getInstance()
			.newAssignment(task, resource, 1.0D, 0L, this);
		assignment.setWork(4L * day, null);
		project.recalculate();
		// Start with an imported display value that has no real corresponding actuals.
		task.setImportedPercentComplete(0.5D);
		assertEquals(0L, assignment.getActualWork(null));
		return new AuthoredProgressFixture(project, task, assignment, day);
	}

	private static void applyAuthoredProgress(NormalTask task) {
		var context = new com.microproject.field.FieldContext();
		context.setTaskSheetUpdate(true);
		com.microproject.model.task.TaskSheetScheduleWorkflow.applyTaskPercentComplete(task,
			com.microproject.model.task.TaskSheetScheduleWorkflow.PERCENT_COMPLETE_FIELD_ID, context, 0.5D);
		task.setDirty(true);
	}

	private record AuthoredProgressFixture(Project project, NormalTask task,
			com.microproject.model.assignment.Assignment assignment, long day) { }


	/** Every completed save must hold the name the project had when it reported success. */
	@Test
	void concurrentEditsAreSavedOrReported() throws Exception {
		Project local = loadSample();
		Path target = Files.createTempFile("mpof-concurrent-edit-", ".mpo");
		Task localTask = (Task) local.getTaskOutlineIterator().next();
		AtomicBoolean stop = new AtomicBoolean();
		java.util.concurrent.atomic.AtomicInteger edits = new java.util.concurrent.atomic.AtomicInteger();
		Thread editor = new Thread(() -> {
			while (!stop.get()) {
				localTask.setName("edit " + edits.incrementAndGet());
				// Fixed sleep kept: paces a background editor so it keeps mutating while the save runs.
				try { Thread.sleep(5L); } catch (InterruptedException interrupted) { return; }
			}
		});
		editor.start();
		try {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(target.toString()); writer.setProject(local);
			for (int attempt = 0; attempt < 5; attempt++) {
				try {
					writer.exportFile();
				} catch (IOException reported) {
					assertTrue(reported instanceof MpoPartialApplyException
						|| reported.getMessage().contains("kept changing"), reported.toString());
				}
			}
		} finally {
			stop.set(true);
			editor.join();
		}
		try {
			MpoFileImporter writer = new MpoFileImporter();
			writer.setFileName(target.toString()); writer.setProject(local); writer.exportFile();
			MpoFileImporter reader = new MpoFileImporter();
			reader.setProjectFactory(ProjectFactory.getInstance());
			Project reopened = reader.loadProject(new ByteArrayInputStream(Files.readAllBytes(target)));
			assertEquals(localTask.getName(), ((Task) reopened.getTaskOutlineIterator().next()).getName());
		} finally {
			Files.deleteIfExists(target);
			Files.deleteIfExists(target.resolveSibling(target.getFileName() + ".lock"));
		}
	}

	@SuppressWarnings("unchecked")
	private static List<String> operationIds(Object state) throws Exception {
		return ((List<OperationLog.Operation>) field(state, "operations")).stream().map(OperationLog.Operation::id).toList();
	}

	private static List<String> archivedOperationIds(Path target) throws IOException {
		try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(target.toFile())) {
			java.util.zip.ZipEntry entry = zip.getEntry(MpoFileImporter.OPERATIONS_ENTRY);
			try (java.io.InputStream in = zip.getInputStream(entry)) {
				return new OperationLog().readJsonl(in.readAllBytes()).operations().stream()
					.map(OperationLog.Operation::id).toList();
			}
		}
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static Object operationState(Project project) throws Exception {
		Class<?> stateType = Class.forName("com.microproject.exchange.MpoOperationState");
		return project.findTransientDocumentState((Class) stateType);
	}

	private static Object field(Object target, String name) throws Exception {
		Field field = target.getClass().getDeclaredField(name);
		field.setAccessible(true);
		return field.get(target);
	}

	private static Project loadSample() throws Exception {
		Path sample = Path.of("..", "..", "samples", "CCPM path comparison English.mpo");
		if (!Files.isRegularFile(sample)) sample = Path.of("samples", "CCPM path comparison English.mpo");
		MpoFileImporter reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		try (var input = Files.newInputStream(sample)) {
			return reader.loadProject(input);
		}
	}

	@Test
	void conflictCopyKeepsLocalSchedulingInput(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		verifyRecoveryInput(dir, true, false, false, 1, false);
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(ints = {1, 3, 4, 5})
	void lockFailureCopyKeepsLocalSchedulingInput(int hours, @org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		verifyRecoveryInput(dir, false, false, false, hours, false);
	}

	@Test
	void lockFailureKeepsChangedLocalStartInsteadOfOriginal(@org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		verifyRecoveryInput(dir, false, false, false, 1, true);
	}

	@Test
	void lockFailureStillRecoversAfterSwitchToFinish(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		verifyRecoveryInput(dir, false, true, false, 1, false);
	}

	@Test
	void lockFailureStillRecoversManualTask(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		verifyRecoveryInput(dir, false, false, true, 1, false);
	}

	private static void verifyRecoveryInput(Path dir, boolean concurrentEdit, boolean backward, boolean manual,
			int hours, boolean moveStart) throws Exception {
		long monday = java.time.Instant.parse("2026-12-14T08:00:00Z").toEpochMilli();
		long hour = 3_600_000L;
		long friday = java.time.Instant.parse("2026-12-11T17:00:00Z").toEpochMilli();
		Project local = ordinaryLead(monday);
		if (hours != 1) {
			var link = (Dependency) local.findByUniqueId(102L).getPredecessorList().iterator().next();
			DependencyService.getInstance().setFields(link, -hours * hour, Kind.SS, local);
			if (hours == 3) {
				// Keep a real Monday finish even when the short SS successor ends on Friday.
				local.findByUniqueId(101L).setDuration(hour);
				local.findByUniqueId(102L).setDuration(hour);
				var third = local.createScriptedTask();
				third.setName("Independent");
				third.setUniqueId(103L);
				third.setDuration(hour);
			}
			local.recalculate();
		}
		assertEquals(monday, local.getStart());
		assertEquals(monday, local.findByUniqueId(101L).getStart());
		assertEquals(friday - (hours > 4 ? hours + 1 : hours) * hour, local.findByUniqueId(102L).getStart());
		assertTrue(local.getEnd() >= monday);
		Path file = dir.resolve("shared.mpo");
		writeProject(local, file);
		if (moveStart) {
			long priorFinish = local.getEnd();
			assertEquals(new ProjectHeader(monday, priorFinish), header(file));
			long tuesday = monday + 24 * hour;
			local.setStartDate(tuesday);
			local.recalculate();
			assertEquals(tuesday, local.getStart());
			assertTrue(local.getEnd() > priorFinish);
			assertEquals(tuesday, local.findByUniqueId(101L).getStart());
			assertEquals(tuesday + 9 * hour, local.findByUniqueId(101L).getEnd());
			assertEquals(monday + 8 * hour, local.findByUniqueId(102L).getStart());
			assertEquals(tuesday + 8 * hour, local.findByUniqueId(102L).getEnd());
		}
		if (concurrentEdit) {
			Project remote = readProject(Files.readAllBytes(file));
			remote.findByUniqueId(101L).setName("Remote edit");
			writeProject(remote, file);
		} else {
			Files.createDirectory(dir.resolve("shared.mpo.lock"));
		}
		if (backward) {
			local.setForward(false);
			local.setFinishDate(java.time.Instant.parse("2026-12-15T17:00:00Z").toEpochMilli());
			local.recalculate();
		}
		if (manual) {
			local.findByUniqueId(102L).setManuallyScheduled(true);
			local.recalculate();
		}
		local.findByUniqueId(101L).setName("Local edit");
		local.setDirty(true);
		long input = local.getStart(), end = local.getEnd(), successor = local.findByUniqueId(102L).getStart();
		byte[] original = Files.readAllBytes(file);
		var stamp = Files.getLastModifiedTime(file);
		MpoFileImporter writer = new MpoFileImporter();
		writer.setFileName(file.toString());
		writer.setProject(local);
		var failure = assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
		assertEquals(concurrentEdit, !failure.conflicts().isEmpty());
		assertFalse(writer.confirmSavedState());
		assertFalse(writer.markSavedAfterConfirmation(local));
		assertTrue(local.isDirty());
		assertEquals(input, local.getStart());
		assertEquals(end, local.getEnd());
		assertEquals("Local edit", local.findByUniqueId(101L).getName());
		assertEquals(successor, local.findByUniqueId(102L).getStart());
		assertArrayEquals(original, Files.readAllBytes(file));
		assertEquals(stamp, Files.getLastModifiedTime(file));

		Path copy = failure.recoveryCopy();
		assertFalse(Files.isSameFile(file, copy));
		Project recovered = readProject(Files.readAllBytes(copy));
		assertEquals(local.getDocumentId(), recovered.getDocumentId());
		assertEquals("Local edit", recovered.findByUniqueId(101L).getName());
		Task restored = recovered.findByUniqueId(102L);
		assertEquals(manual, restored.isManuallyScheduled());
		assertEquals(successor, restored.getStart());
		assertEquals(-hours * hour, ((Dependency) restored.getPredecessorList().iterator().next()).getLag());
		assertEquals(!backward, recovered.isForward());
		if (backward) assertEquals(end, recovered.getEnd());
		if (!manual && !backward) {
			// The unmarked native reader may still promote the earlier task on reopen.
			// The recovery writer must store the input, not that derived task date.
			assertEquals(new ProjectHeader(input, end), header(copy));
			for (long uid : new long[] {101L, 102L}) {
				assertEquals(local.findByUniqueId(uid).getStart(), recovered.findByUniqueId(uid).getStart());
				assertEquals(local.findByUniqueId(uid).getEnd(), recovered.findByUniqueId(uid).getEnd());
			}
		}
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"2026-03-06", "2026-10-30", "2026-03-13"})
	void recoveryDoesNotProjectADstShiftTwice(String friday, @org.junit.jupiter.api.io.TempDir Path dir)
			throws Exception {
		// -PtestTimeZone=America/Los_Angeles: spring, autumn, ordinary Sunday.
		// In UTC and Tokyo all three are ordinary controls. Never change the worker's zone.
		long input = java.time.Instant.parse(friday + "T08:00:00Z").toEpochMilli();
		Project local = ordinaryLead(input);
		var calendar = com.microproject.model.calendar.WorkingCalendar.getStandardBasedInstance();
		calendar.setName("Working Sunday");
		calendar.setUniqueId(-9_200_009L);
		var day = new com.microproject.model.calendar.WorkDay();
		var hours = new WorkingHours();
		hours.setInterval(0, WorkingHours.hourTime(8), WorkingHours.hourTime(12));
		hours.setInterval(1, WorkingHours.hourTime(13), WorkingHours.hourTime(17));
		day.setWorkingHours(hours);
		calendar.setWeekDay(java.util.Calendar.SUNDAY - 1, day);
		calendar.invalidate();
		local.setWorkCalendar(calendar);
		local.setStartDate(input);
		var independent = local.createScriptedTask();
		independent.setName("Independent");
		independent.setUniqueId(103L);
		independent.setDuration(30_600_000L); // 8.5 hours, ends Sunday at 08:30
		local.recalculate();
		assertEquals(input + 48 * 3_600_000L + 1_800_000L, local.getEnd());
		assertEquals(independent.getEnd(), local.getEnd());
		Path file = dir.resolve("sunday.mpo");
		writeProject(local, file);
		var original = header(file);
		assertEquals(input, original.start());
		Files.createDirectory(dir.resolve("sunday.mpo.lock"));
		local.setDirty(true);
		var writer = new MpoFileImporter();
		writer.setProject(local);
		writer.setFileName(file.toString());
		var failure = assertThrows(MpoConflictRecoveryException.class, writer::exportFile);
		assertTrue(failure.conflicts().isEmpty());
		assertFalse(writer.confirmSavedState());
		assertTrue(local.isDirty());
		var recovery = header(failure.recoveryCopy());
		if (original.finish() == local.getEnd()) {
			assertEquals(original, recovery);
		} else {
			// The original projection already shifted the Sunday finish. Leave the
			// existing recovery path alone instead of applying the offset twice.
			assertEquals(local.findByUniqueId(102L).getStart(), recovery.start());
			assertNotEquals(original.finish() + (original.finish() - local.getEnd()), recovery.finish());
		}
	}

	private record ProjectHeader(long start, long finish) {}

	private static ProjectHeader header(Path file) throws Exception {
		try (var zip = new java.util.zip.ZipFile(file.toFile());
				var in = zip.getInputStream(zip.getEntry(MpoFileImporter.PROJECT_ENTRY))) {
			var root = MspdiProjectBoundary.parseSecureDocument(in.readAllBytes()).getDocumentElement();
			return new ProjectHeader(MspdiProjectBoundary.parseWallTime(
					MspdiProjectBoundary.childText(root, "StartDate", root.getNamespaceURI())),
					MspdiProjectBoundary.parseWallTime(
							MspdiProjectBoundary.childText(root, "FinishDate", root.getNamespaceURI())));
		}
	}

	private static Project ordinaryLead(long start) throws Exception {
		var undo = new com.microproject.undo.DataFactoryUndoController();
		var pool = com.microproject.model.resource.ResourcePool.createRourcePool("Ordinary", undo);
		Project source = Project.createProject(pool, undo);
		source.setName("Ordinary");
		source.setLocal(true);
		source.setMaster(true);
		source.setDurationDefaults(com.microproject.datatype.DurationDefaults.PRODUCT_DEFAULTS);
		source.setStartDate(start);
		var from = source.createScriptedTask();
		from.setUniqueId(101L);
		from.setName("Predecessor");
		var to = source.createScriptedTask();
		to.setUniqueId(102L);
		to.setName("Successor");
		var links = DependencyService.getInstance();
		links.newDependency(from, to, Kind.SS, 3_600_000L, source);
		source.recalculate();
		var stream = new java.io.ByteArrayOutputStream();
		assertTrue(new MpoFileImporter().saveProject(source, stream));
		Project local = readProject(stream.toByteArray());
		local.setStartDate(start);
		var relation = (Dependency) local.findByUniqueId(102L).getPredecessorList().iterator().next();
		links.setFields(relation, -3_600_000L, Kind.SS, local);
		local.recalculate();
		return local;
	}

	private static Project readProject(byte[] data) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		return reader.loadProject(new ByteArrayInputStream(data));
	}

	private static void writeProject(Project project, Path file) throws Exception {
		var writer = new MpoFileImporter();
		writer.setFileName(file.toString());
		writer.setProject(project);
		writer.exportFile();
		assertTrue(writer.markSavedAfterConfirmation(project));
	}
	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(strings = {"create", "replace", "delete"})
	void lateReportPresetEditIsNotAcknowledgedAsSaved(String edit,
			@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
		var project = scalarProject();
		project.putCustomReportPreset("Weekly", "template=table");
		Path file = dir.resolve("reports.mpo");
		var writer = exportScalars(project, file);
		assertTrue(writer.confirmSavedState());
		byte[] earlier = Files.readAllBytes(file);
		switch (edit) {
			case "create" -> project.putCustomReportPreset("Monthly", "template=chart");
			case "replace" -> project.putCustomReportPreset("Weekly", "template=chart");
			case "delete" -> project.removeCustomReportPreset("Weekly");
			default -> throw new AssertionError(edit);
		}
		Map<String, String> edited = Map.copyOf(project.getCustomReportPresets());
		assertFalse(writer.confirmSavedState());
		assertFalse(writer.markSavedAfterConfirmation(project));
		assertTrue(project.needsSaving());
		assertArrayEquals(earlier, Files.readAllBytes(file));
		assertEquals(Map.of("Weekly", "template=table"), readProject(earlier).getCustomReportPresets());

		var retry = exportScalars(project, file);
		assertTrue(retry.markSavedAfterConfirmation(project));
		assertFalse(project.needsSaving());
		var reopened = readProject(Files.readAllBytes(file));
		assertEquals(edited, reopened.getCustomReportPresets());
		var clean = scalarProject();
		clean.markSaved();
		MpoReportPresets.restore(clean, MpoReportPresets.capture(edited, null));
		assertEquals(edited, clean.getCustomReportPresets());
		assertFalse(clean.needsSaving(), "restoring the archive's preset data is not an edit");
	}

}
