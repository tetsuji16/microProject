/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.click;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.onEdt;
import static com.microproject.ui.testsupport.NetworkDiagramGuiSupport.screenBounds;
import static org.junit.jupiter.api.Assertions.*;

import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.KeyEvent;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.swing.JOptionPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.i18n.Messages;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.task.ProjectFactory;
import com.microproject.ui.dialog.ProjectDialog;
import com.microproject.ui.menu.testsupport.MenuDefinitionSupport;
import com.microproject.ui.menu.testsupport.UiComponentWalker;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiProjectWindow;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.Alert;
import com.microproject.util.Environment;

/** A document that another one of the same name should replace, driven through the real questions. */
class DocumentReplacementGuiAcceptanceTest {
	/** Lower case, so that the keyboard can type it. */
	private static final String NAME = "plan";
	/** Places of the buttons in a question that also offers "Cancel". */
	private static final int YES = 0;
	private static final int CANCEL = 2;

	private final ProjectFactory previousFactory = ProjectFactory.getInstance();
	private final boolean previousClientSide = Environment.isClientSide();
	private Field factoryField;

	/** Names are compared with every open document, so projects left by other tests must stay out of it. */
	@BeforeEach
	void isolatePortfolio() throws Exception {
		factoryField = ProjectFactory.class.getDeclaredField("projectFactory");
		factoryField.setAccessible(true);
		factoryField.set(null, ProjectFactory.createInstance());
		Environment.setClientSide(true);
		Alert.setPresenter(new SwingAlertPresenter());
	}

	@AfterEach
	void restorePortfolio() throws Exception {
		Environment.setClientSide(previousClientSide);
		factoryField.set(null, previousFactory);
	}

	/** Issue #3525: "Yes" to the replacement, then "Cancel" at the save prompt. */
	@Test
	void cancellingTheSavePromptOpensNeitherADroppedFileNorANewProject(@TempDir Path temp) throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A visible desktop is required");
		Path dropped = write(temp.resolve(NAME + ".mpo"), NAME, "Task in the file");
		Path other = write(temp.resolve("other.mpo"), "other", "Task in another file");
		Project project = project(NAME, "Unsaved task");
		ProjectFactory.getInstance().addProject(project, false, false);
		try (GuiProjectWindow window = GuiProjectWindow.open(project)) {
			window.activate();
			var frame = onEdt(window.manager()::getCurrentFrame);
			onEdt(() -> {
				project.setDirty(true);
				project.setGroupDirty(true);
				return null;
			});

			drop(window, dropped);
			answer(window, Messages.getString("Message.projectAlreadyExists"), YES);
			answer(window, savePrompt(project), CANCEL);
			assertOnlyDocument(window, frame, project, "dropping a file");

			createProjectNamed(window, NAME);
			answer(window, Messages.getString("Message.projectAlreadyExists"), YES);
			answer(window, savePrompt(project), CANCEL);
			assertOnlyDocument(window, frame, project, "File > New");

			drop(window, other);
			GuiAcceptanceSupport.await(() -> onEdt(() -> window.manager().findFrameForProjectFile(other.toString()) != null),
				"a file of another name must still open");
			assertSame(frame, onEdt(() -> window.manager().getFrameForProject(project)));
		}
	}

	private static void assertOnlyDocument(GuiProjectWindow window, DocumentFrame frame, Project project, String route)
			throws Exception {
		GuiAcceptanceSupport.await(() -> !window.manager().getJobQueue().hasExecutingJobs(), "work left after " + route);
		GuiAcceptanceSupport.awaitInputAndEventQueueIdle(window.robot(), route);
		assertEquals(List.of(frame), onEdt(window.manager()::getOpenDocumentFrames), "Cancel must not open anything: " + route);
		assertEquals(1, onEdt(DocumentReplacementGuiAcceptanceTest::openProjects).size(), route);
		assertTrue(onEdt(project::needsSaving), "Cancel must keep the unsaved changes: " + route);
		assertEquals("Unsaved task", onEdt(() -> project.getTaskOutlineIterator().next().getName()), route);
	}

	private static List<Project> openProjects() {
		var projects = new ArrayList<Project>();
		ProjectFactory.getInstance().getPortfolio().forProjects(projects::add);
		return projects;
	}

	/** What the desktop calls when a file is dropped on the window. */
	private static void drop(GuiProjectWindow window, Path file) {
		var files = new Transferable() {
			@Override public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[] { DataFlavor.javaFileListFlavor }; }
			@Override public boolean isDataFlavorSupported(DataFlavor flavor) { return DataFlavor.javaFileListFlavor.equals(flavor); }
			@Override public Object getTransferData(DataFlavor flavor) { return List.of(file.toFile()); }
		};
		var root = window.window().getRootPane();
		SwingUtilities.invokeLater(() -> new ProjectFileDropTransferHandler(window.manager()).importData(root, files));
	}

	private static void createProjectNamed(GuiProjectWindow window, String name) throws Exception {
		var robot = window.robot();
		window.activate();
		String fileTab = MenuDefinitionSupport.menuBundle(Locale.getDefault()).getString("FileRibbonTask.title");
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(window.window(), fileTab)));
		clickNamed(window, "officeBackstageNav-new");
		clickNamed(window, "officeBackstageCommand-RibbonNewProject");
		GuiAcceptanceSupport.await(() -> onEdt(DocumentReplacementGuiAcceptanceTest::projectDialog) != null,
			"the New Project dialog did not open");
		ProjectDialog dialog = onEdt(DocumentReplacementGuiAcceptanceTest::projectDialog);
		var field = onEdt(() -> UiComponentWalker.flatten(dialog).stream().filter(JTextField.class::isInstance)
			.map(JTextField.class::cast).filter(text -> text.isShowing() && text.isEditable()).findFirst().orElseThrow());
		click(robot, screenBounds(field));
		robot.keyPress(KeyEvent.VK_CONTROL);
		press(window, KeyEvent.VK_A);
		robot.keyRelease(KeyEvent.VK_CONTROL);
		for (char c : name.toCharArray()) press(window, KeyEvent.getExtendedKeyCodeForChar(c));
		GuiAcceptanceSupport.await(() -> onEdt(() -> name.equals(field.getText())), "the name was not typed");
		click(robot, screenBounds(GuiAcceptanceSupport.findShowingButtonByText(dialog, Messages.getString("ButtonText.OK"))));
	}

	private static ProjectDialog projectDialog() {
		for (Window window : Window.getWindows())
			if (window instanceof ProjectDialog dialog && dialog.isShowing()) return dialog;
		return null;
	}

	private static void clickNamed(GuiProjectWindow window, String name) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> named(window.window(), name)) != null, name + " did not show");
		click(window.robot(), screenBounds(onEdt(() -> named(window.window(), name))));
	}

	private static Component named(Component root, String name) {
		return UiComponentWalker.flatten(root).stream().filter(c -> c.isShowing() && name.equals(c.getName()))
			.findFirst().orElse(null);
	}

	private static void press(GuiProjectWindow window, int key) {
		window.robot().keyPress(key);
		window.robot().keyRelease(key);
		window.robot().waitForIdle();
	}

	private static String savePrompt(Project project) {
		return Messages.format("Format.threeParts", Messages.getString("Message.saveProjectBeforeClosing1"),
			ProjectFactory.getDisplayNameForSavePrompt(project), Messages.getString("Message.saveProjectBeforeClosing2"));
	}

	private static void answer(GuiProjectWindow window, String message, int button) throws Exception {
		GuiAcceptanceSupport.await(() -> onEdt(() -> question(message)) != null, "no question: " + message);
		JOptionPane question = onEdt(() -> question(message));
		click(window.robot(), screenBounds((Component) onEdt(() -> question.getOptions()[button])));
		GuiAcceptanceSupport.await(() -> onEdt(() -> !question.isShowing()), "the question did not close: " + message);
	}

	private static JOptionPane question(String message) {
		for (Window window : Window.getWindows())
			for (Component child : UiComponentWalker.flatten(window))
				if (child instanceof JOptionPane pane && pane.isShowing() && message.equals(String.valueOf(pane.getMessage())))
					return pane;
		return null;
	}

	private static Project project(String name, String task) {
		var undo = new DataFactoryUndoController();
		var pool = ResourcePool.createRourcePool(name, undo);
		pool.setLocal(true);
		Project project = Project.createProject(pool, undo);
		project.setLocal(true);
		project.setName(name);
		project.initialize(false, false);
		((NormalTask) project.createLocalTaskNode(null).getImpl()).setName(task);
		project.recalculate();
		return project;
	}

	private static Path write(Path file, String name, String task) throws Exception {
		var writer = new MpoFileImporter();
		writer.setProject(project(name, task));
		writer.setFileName(file.toString());
		writer.exportFile();
		assertTrue(Files.isRegularFile(file));
		return file;
	}
}
