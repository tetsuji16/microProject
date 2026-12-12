/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.ui.testsupport.TestAwait;
import com.microproject.ui.util.SwingAlertPresenter;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.AlertPresenter;
import com.microproject.util.Environment;
import com.microproject.util.OpenProjectFileIdentity;
import com.microproject.util.UiServices;

/** Save As onto the file of another open document stops before any write, in the real application. */
class SaveAsOpenDocumentTargetGuiAcceptanceTest {
	@Test
	void saveAsOntoAnotherOpenDocumentsFileStopsBeforeWritingAndLaterSavesStillWork(@TempDir Path folder) throws Exception {
		var factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		var previousFactory = ProjectFactory.getInstance();
		var factory = ProjectFactory.createInstance();
		factoryField.set(null, factory);
		boolean wasClientSide = Environment.isClientSide();
		Environment.setClientSide(true);
		try {
			Path aFile = folder.resolve("a.mpo");
			Path bFile = folder.resolve("b.mpo");
			Path cFile = folder.resolve("c.mpo");
			Project a = createSavedProject(factory, "A", aFile);
			Project b = createSavedProject(factory, "B", bFile);
			byte[] aBytes = Files.readAllBytes(aFile);
			byte[] bBytes = Files.readAllBytes(bFile);

			try (GuiProjectWindow app = GuiProjectWindow.open(a)) {
				RecordingAlerts alerts = new RecordingAlerts();
				Alert.setPresenter(alerts);
				GraphicManager manager = app.manager();
				var selected = new AtomicReference<>(bFile);
				UiServices.setFileChooserProvider(new UiServices.FileChooserProvider() {
					@Override public String chooseFileName(boolean save, String hint, Object parent) {
						return save ? selected.get().toString() : null;
					}
				});
				var frames = new DocumentFrame[2];
				SwingUtilities.invokeAndWait(() -> {
					frames[0] = manager.getFrameForProject(a);
					frames[1] = manager.addProjectFrame(b);
					rename(a, "Edited A");
					rename(b, "Edited B");
				});
				assertNotNull(frames[0]);
				assertNotNull(frames[1]);
				assertTrue(onEdt(() -> frames[0] != frames[1]));

				// Scenario 1: Save As from A onto B's open file.
				SwingUtilities.invokeAndWait(() -> manager.activateDocumentWindow(frames[0]));
				assertTrue(onEdt(() -> manager.getCurrentFrame().getProject() == a));
				onEdt(() -> manager.saveLocalProject(true, null));
				String expected = Messages.format("Message.saveTargetOpenInAnotherWindow", "b.mpo");
				TestAwait.awaitTrue(() -> alerts.warnings.contains(expected), Duration.ofSeconds(10),
					"the warning that b.mpo is open in another window");
				SwingUtilities.invokeAndWait(() -> { });
				assertEquals(List.of(expected), alerts.warnings);
				assertTrue(onEdt(() -> !manager.getJobQueue().hasExecutingJobs()));
				assertArrayEquals(aBytes, Files.readAllBytes(aFile));
				assertArrayEquals(bBytes, Files.readAllBytes(bFile));
				assertEquals(aFile.toString(), onEdt(a::getFileName));
				assertEquals(bFile.toString(), onEdt(b::getFileName));
				assertTrue(onEdt(a::needsSaving));
				assertTrue(onEdt(b::needsSaving));
				assertEquals("Edited B", onEdt(() -> b.getTaskOutlineIterator().next().getName()));
				assertEquals(2, onEdt(() -> manager.getFrameManager().getDocumentFrames().size()));
				assertTrue(onEdt(() -> manager.getFrameForProject(a) == frames[0] && manager.getFrameForProject(b) == frames[1]));

				// Scenario 2: Save As from A to a file no document has open still works.
				alerts.warnings.clear();
				selected.set(cFile);
				onEdt(() -> manager.saveLocalProject(true, null));
				TestAwait.awaitTrue(() -> Files.isRegularFile(cFile) && onEdt(() -> !manager.getJobQueue().hasExecutingJobs()),
					Duration.ofSeconds(15), "Save As to a file that is not open");
				assertEquals("Edited A", readMpo(cFile).getTaskOutlineIterator().next().getName());
				assertEquals(cFile.toString(), onEdt(a::getFileName));
				assertArrayEquals(bBytes, Files.readAllBytes(bFile));
				assertTrue(alerts.warnings.isEmpty(), "a free target shows no warning: " + alerts.warnings);

				// Scenario 3: an ordinary Save of B writes its own file without a warning.
				SwingUtilities.invokeAndWait(() -> manager.activateDocumentWindow(frames[1]));
				assertTrue(onEdt(() -> manager.getCurrentFrame().getProject() == b));
				onEdt(() -> manager.saveLocalProject(false, null));
				TestAwait.awaitTrue(() -> onEdt(() -> !b.needsSaving() && !manager.getJobQueue().hasExecutingJobs()),
					Duration.ofSeconds(15), "the ordinary Save of b.mpo");
				assertFalse(java.util.Arrays.equals(bBytes, Files.readAllBytes(bFile)), "Save wrote B's edit");
				assertEquals("Edited B", readMpo(bFile).getTaskOutlineIterator().next().getName());
				assertEquals(bFile.toString(), onEdt(b::getFileName));
				assertTrue(alerts.warnings.isEmpty(), "an ordinary Save shows no warning: " + alerts.warnings);
			} finally {
				Alert.setPresenter(new SwingAlertPresenter());
			}
		} finally {
			Environment.setClientSide(wasClientSide);
			factoryField.set(null, previousFactory);
		}
	}

	private static void rename(Project project, String name) {
		project.getTaskOutlineIterator().next().setName(name);
		project.setDirty(true);
	}

	private static Project createSavedProject(ProjectFactory factory, String name, Path file) throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		ResourcePool pool = ResourcePool.createRourcePool("Save As " + name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setName("Save As " + name);
		project.setLocal(true);
		project.initialize(false, false);
		var task = project.createScriptedTask();
		task.setName("Task " + name);
		project.connectTask(task);
		project.getTaskOutlines().addToAll(task, null);
		var writer = new MpoFileImporter();
		writer.setProject(project);
		writer.setFileName(file.toString());
		writer.exportFile();
		project.setFileName(file.toString());
		project.setOpenedFileIdentity(OpenProjectFileIdentity.capture(file.toString()));
		project.markSaved();
		factory.addProject(project, false, false);
		return project;
	}

	private static Project readMpo(Path file) throws Exception {
		var reader = new MpoFileImporter();
		reader.setProjectFactory(ProjectFactory.getInstance());
		reader.setFileName(file.toString());
		reader.importFile();
		return reader.getProject();
	}

	private static final class RecordingAlerts implements AlertPresenter {
		final List<Object> warnings = new CopyOnWriteArrayList<>();
		@Override public void warn(Object message, Object parent) { warnings.add(message); }
		@Override public void error(Object message, Object parent) { warnings.add("error: " + message); }
		@Override public int confirmYesNo(Object message) { return Alert.YES_OPTION; }
		@Override public int confirm(Object message) { return Alert.YES_OPTION; }
		@Override public boolean okCancel(Object message) { return true; }
		@Override public String renameProject(String name, Set<String> projectNames, boolean saveAs) { return name; }
		@Override public void warnWithOnceOption(Object message, String preference, Object parent) { }
	}
}
