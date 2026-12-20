/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame.workspace;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.nio.file.Files;
import java.nio.file.Path;

import javax.imageio.ImageIO;

import javax.swing.ImageIcon;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import com.microproject.document.ObjectEvent;
import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.frame.DocumentFrame;
import com.microproject.ui.frame.GraphicManager;
import com.microproject.ui.frame.MainRibbonFrame;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.Project;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.WindowAcceptanceAssertions;
import com.microproject.undo.DataFactoryUndoController;

/** GUI-NC-11: switch between two open project frames with real keyboard/mouse input. */
class DefaultFrameManagerGuiAcceptanceTest {
	private JFrame window;
	private DefaultFrameManager desktopWindowManager;

	@AfterEach
	void closeWindow() throws Exception {
		if (desktopWindowManager != null)
			SwingUtilities.invokeAndWait(() -> desktopWindowManager.cleanUp());
		if (window != null)
			SwingUtilities.invokeAndWait(() -> window.dispose());
	}

	@Test
	void mainApplicationUsesIndependentDesktopWindowsAndPromotesTheRemainingProjectOnClose() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DocumentFrame[] frames = new DocumentFrame[2];
		DesktopWindowGraphicManager[] graphicManagers = new DesktopWindowGraphicManager[1];
		SwingUtilities.invokeAndWait(() -> {
			MainRibbonFrame mainWindow = new MainRibbonFrame("Multiple-project desktop acceptance", null);
			window = mainWindow;
			DesktopWindowGraphicManager graphicManager = new DesktopWindowGraphicManager(mainWindow);
			graphicManagers[0] = graphicManager;
			mainWindow.setGraphicManager(graphicManager);
			desktopWindowManager = new DefaultFrameManager(mainWindow, new JPanel(), graphicManager);
			graphicManager.setFrameManager(desktopWindowManager);
			frames[0] = createDocumentFrame(graphicManager, "Desktop Alpha");
			frames[1] = createDocumentFrame(graphicManager, "Desktop Beta");
			desktopWindowManager.addFrame(frames[0]);
			graphicManager.activateDocumentWindow(frames[0]);
			mainWindow.setSize(800, 500);
			mainWindow.setVisible(true);
			desktopWindowManager.addFrame(frames[1]);
		});
		GuiAcceptanceSupport.await(() -> desktopWindowManager.getIndependentWindowCount() == 1
				&& desktopWindowManager.getIndependentWindow(frames[1]).isShowing(), "second project did not receive its own desktop window");
		JFrame secondary = desktopWindowManager.getIndependentWindow(frames[1]);
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(secondary instanceof MainRibbonFrame);
			assertFalse(secondary.isUndecorated(),
				"secondary document windows must retain native FlatLaf decorations");
			assertEquals(Boolean.TRUE,
				secondary.getRootPane().getClientProperty("JRootPane.useWindowDecorations"));
			assertEquals(Boolean.TRUE,
				secondary.getRootPane().getClientProperty("FlatLaf.fullWindowContent"));
			assertTrue(secondary.getWidth() > 0 && secondary.getHeight() > 0,
				"secondary window must have a real restore bounds before it is shown");
		});
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		Point location = secondary.getLocationOnScreen();
		robot.mouseMove(location.x + secondary.getWidth() / 2, location.y + secondary.getHeight() / 2);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> graphicManagers[0].getCurrentFrame() == frames[1], "desktop focus did not activate the second project");
		SwingUtilities.invokeAndWait(() -> {
			assertSame(frames[1], desktopWindowManager.getActiveFrame(),
				"the frame manager must be the source of the active document state");
			assertTrue(frames[0].isShowing());
			assertTrue(frames[1].isShowing());
			assertTrue(frames[1].isActive());
			assertFalse(frames[0].isActive());
			assertTrue(window.getTitle().contains("Desktop Alpha"),
					"The primary window title must continue to identify the document it contains");
			assertTrue(secondary.getTitle().contains("Desktop Beta"));
			assertFalse(secondary.getTitle().startsWith("●"),
					"selection marker belongs in the project selector, not the OS title bar");
			assertFalse(secondary.getTitle().contains("desktop-beta.mpo"),
					"window titles must not expose the absolute project path");
			desktopWindowManager.activateFrame(frames[0]);
			assertSame(frames[0], desktopWindowManager.getActiveFrame());
			assertTrue(frames[1].isShowing(), "switching back must not blank or hide the secondary window");
			desktopWindowManager.arrangeAll(FrameManager.WindowArrangement.TILE);
			assertEquals(FrameManager.WindowArrangement.TILE, desktopWindowManager.getCurrentArrangement());
		});
		captureDesktopWindows(robot, window, secondary, "msp-independent-project-windows-tiled.png");
		SwingUtilities.invokeAndWait(() -> {
			secondary.toFront();
			secondary.requestFocus();
		});
		WindowAcceptanceAssertions.assertWithinUsableWorkArea(secondary,
			"secondary project window immediately before physical title-bar close");
		Rectangle secondaryBounds = secondary.getBounds();
		robot.mouseMove(secondaryBounds.x + secondaryBounds.width - 22, secondaryBounds.y + 15);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		GuiAcceptanceSupport.await(() -> desktopWindowManager.getIndependentWindowCount() == 0,
			"physical secondary window title-bar close did not remove the document window");
		SwingUtilities.invokeAndWait(() -> {
			assertEquals(0, desktopWindowManager.getIndependentWindowCount());
			assertSame(frames[0], desktopWindowManager.getSelectedFrame());
			assertSame(frames[0], desktopWindowManager.getActiveFrame());
			assertFalse(secondary.isShowing(), "the closed secondary window must no longer be visible");
		});
	}

	@Test
	void promotedPrimaryWindowFocusTracksTheCurrentDocumentAfterOriginalPrimaryCloses() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DocumentFrame[] frames = new DocumentFrame[3];
		DesktopWindowGraphicManager[] graphicManagers = new DesktopWindowGraphicManager[1];
		SwingUtilities.invokeAndWait(() -> {
			MainRibbonFrame mainWindow = new MainRibbonFrame("Promoted primary focus acceptance", null);
			window = mainWindow;
			DesktopWindowGraphicManager graphicManager = new DesktopWindowGraphicManager(mainWindow);
			graphicManagers[0] = graphicManager;
			mainWindow.setGraphicManager(graphicManager);
			desktopWindowManager = new DefaultFrameManager(mainWindow, new JPanel(), graphicManager);
			graphicManager.setFrameManager(desktopWindowManager);
			frames[0] = createDocumentFrame(graphicManager, "Focus Primary " + java.util.UUID.randomUUID());
			frames[1] = createDocumentFrame(graphicManager, "Focus Promoted");
			frames[2] = createDocumentFrame(graphicManager, "Focus Secondary");
			desktopWindowManager.addFrame(frames[0]);
			graphicManager.activateDocumentWindow(frames[0]);
			mainWindow.setSize(800, 500);
			mainWindow.setVisible(true);
			desktopWindowManager.addFrame(frames[1]);
			desktopWindowManager.addFrame(frames[2]);
		});
		GuiAcceptanceSupport.await(() -> desktopWindowManager.getIndependentWindowCount() == 2
				&& desktopWindowManager.getIndependentWindow(frames[1]).isShowing()
				&& desktopWindowManager.getIndependentWindow(frames[2]).isShowing(),
				"the second and third projects did not receive independent windows");
		SwingUtilities.invokeAndWait(() -> {
			Dimension screen = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
			window.setBounds(20, 20, 400, 350);
			desktopWindowManager.getIndependentWindow(frames[1]).setBounds(Math.max(430, screen.width - 420), 20, 400, 350);
			desktopWindowManager.getIndependentWindow(frames[2]).setBounds(Math.max(430, screen.width - 420), 20, 400, 350);
		});

		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		Rectangle primaryBounds = window.getBounds();
		java.util.concurrent.atomic.AtomicBoolean windowClosingReached = new java.util.concurrent.atomic.AtomicBoolean();
		boolean windowsCloseRoute = System.getProperty("os.name", "").startsWith("Windows");
		SwingUtilities.invokeAndWait(() -> window.addWindowListener(new WindowAdapter() {
			@Override public void windowClosing(WindowEvent event) { windowClosingReached.set(true); }
		}));
		SwingUtilities.invokeAndWait(() -> {
			window.toFront();
			window.requestFocus();
		});
		GuiAcceptanceSupport.await(window::isActive,
			"original primary window did not become active before its physical close route");
		try {
			if (windowsCloseRoute) {
				postWindowsCloseToOwnedFrame(window);
			} else {
				WindowAcceptanceAssertions.clickNativeTitleButton(robot, window, "Close");
			}
			GuiAcceptanceSupport.await(windowClosingReached::get,
				"the original primary did not receive WINDOW_CLOSING from the physical close route");
			GuiAcceptanceSupport.await(() -> desktopWindowManager.getIndependentWindowCount() == 1
					&& !desktopWindowManager.getAllFrames().contains(frames[0])
					&& desktopWindowManager.getIndependentWindow(frames[2]) != null
					&& frames[1].getParent() == window.getContentPane(),
					"closing the original primary did not promote the remaining secondary project");
		} catch (AssertionError failure) {
			String[] diagnostics = new String[1];
			SwingUtilities.invokeAndWait(() -> {
				JFrame secondary = desktopWindowManager.getIndependentWindow(frames[2]);
				String windows = java.util.Arrays.stream(java.awt.Window.getWindows())
						.map(candidate -> candidate.getClass().getSimpleName() + "[title="
								+ (candidate instanceof JFrame ? ((JFrame) candidate).getTitle() : "n/a")
								+ ", showing=" + candidate.isShowing() + "]")
							.collect(java.util.stream.Collectors.joining(", "));
				StringBuilder activeFrames = new StringBuilder();
				for (Object candidate : desktopWindowManager.getAllFrames()) {
					DocumentFrame documentFrame = (DocumentFrame) candidate;
					if (activeFrames.length() > 0) activeFrames.append(", ");
					activeFrames.append(documentFrame.getProject().getName()).append("[active=")
							.append(documentFrame.isActive()).append(", parent=")
							.append(documentFrame.getParent() == window.getContentPane()
									? "primary" : String.valueOf(documentFrame.getParent())).append("]");
				}
				diagnostics[0] = "Promotion predicates: independentWindowCount==1: "
						+ (desktopWindowManager.getIndependentWindowCount() == 1)
						+ "; original frame removed from getAllFrames: "
						+ !desktopWindowManager.getAllFrames().contains(frames[0])
						+ "; secondary mapping exists and is showing: " + (secondary != null)
						+ "/" + (secondary != null && secondary.isShowing())
						+ "; promoted frame parent is primary content pane: "
						+ (frames[1].getParent() == window.getContentPane())
						+ "; current windows: [" + windows + "]; active frames: [" + activeFrames
						+ "]; selected=" + desktopWindowManager.getSelectedFrame()
						+ "; active=" + desktopWindowManager.getActiveFrame()
					+ "; graphic current=" + graphicManagers[0].getCurrentFrame()
					+ "; primaryBounds=" + primaryBounds
					+ "; screen=" + window.getGraphicsConfiguration().getBounds()
					+ "; defaultTransform=" + window.getGraphicsConfiguration().getDefaultTransform()
					+ "; close route=" + (windowsCloseRoute ? "Windows owned HWND WM_CLOSE" : "native Close button")
					+ "; physical windowClosing reached JFrame=" + windowClosingReached.get()
					+ "; promotion predicates={independentWindowCount==1:" + (desktopWindowManager.getIndependentWindowCount() == 1)
					+ ", originalRemoved:" + !desktopWindowManager.getAllFrames().contains(frames[0])
					+ ", secondaryMapping:" + (secondary != null)
					+ ", promotedParent:" + (frames[1].getParent() == window.getContentPane()) + "}";
			});
			throw new AssertionError(failure.getMessage() + "\n" + diagnostics[0], failure);
		}
		JFrame remainingSecondary = desktopWindowManager.getIndependentWindow(frames[2]);
		clickWindowCenter(robot, remainingSecondary);
		GuiAcceptanceSupport.await(() -> graphicManagers[0].getCurrentFrame() == frames[2]
				&& desktopWindowManager.getActiveFrame() == frames[2],
				"activating the other secondary project did not update both active-frame sources");

		clickWindowCenter(robot, window);
		GuiAcceptanceSupport.await(() -> graphicManagers[0].getCurrentFrame() == frames[1]
				&& desktopWindowManager.getActiveFrame() == frames[1],
				"refocusing the promoted primary did not update both active-frame sources");
		SwingUtilities.invokeAndWait(() -> {
			assertSame(frames[1], desktopWindowManager.getActiveFrame());
			assertSame(frames[1], graphicManagers[0].getCurrentFrame());
			assertTrue(window.getTitle().contains("Focus Promoted"),
				"the primary window title must identify the promoted document");
			assertTrue(remainingSecondary.getTitle().contains("Focus Secondary"));
			assertTrue(frames[1].isActive());
			assertFalse(frames[2].isActive());
		});
	}

	/** Post the native close message to this test's unique, process-owned top-level frame. */
	private static void postWindowsCloseToOwnedFrame(JFrame frame) throws Exception {
		String[] title = new String[1];
		SwingUtilities.invokeAndWait(() -> {
			assertTrue(frame.isShowing() && frame.isActive(), "original primary must still be active");
			title[0] = frame.getTitle();
			assertTrue(title[0].contains("Focus Primary "), "unexpected original primary title: " + title[0]);
		});
		try (var arena = java.lang.foreign.Arena.ofConfined()) {
			var linker = java.lang.foreign.Linker.nativeLinker();
			var user32 = java.lang.foreign.SymbolLookup.libraryLookup("user32", arena);
			var address = java.lang.foreign.ValueLayout.ADDRESS;
			var integer = java.lang.foreign.ValueLayout.JAVA_INT;
			var word = java.lang.foreign.ValueLayout.JAVA_LONG;
			var find = linker.downcallHandle(user32.findOrThrow("FindWindowW"),
				java.lang.foreign.FunctionDescriptor.of(address, address, address));
			var pidOf = linker.downcallHandle(user32.findOrThrow("GetWindowThreadProcessId"),
				java.lang.foreign.FunctionDescriptor.of(integer, address, address));
			var titleOf = linker.downcallHandle(user32.findOrThrow("GetWindowTextW"),
				java.lang.foreign.FunctionDescriptor.of(integer, address, address, integer));
			var visible = linker.downcallHandle(user32.findOrThrow("IsWindowVisible"),
				java.lang.foreign.FunctionDescriptor.of(integer, address));
			var post = linker.downcallHandle(user32.findOrThrow("PostMessageW"),
				java.lang.foreign.FunctionDescriptor.of(integer, address, integer, word, word));
			var encoding = java.nio.charset.StandardCharsets.UTF_16LE;
			var expected = arena.allocateFrom(title[0], encoding);
			var hwnd = (java.lang.foreign.MemorySegment) find.invokeExact(java.lang.foreign.MemorySegment.NULL, expected);
			assertTrue(hwnd.address() != 0L, "no native top-level window with exact title " + title[0]);
			var actual = arena.allocate(2L * (title[0].length() + 2), 2);
			assertEquals(title[0].length(), (int) titleOf.invokeExact(hwnd, actual, title[0].length() + 2));
			assertEquals(title[0], actual.getString(0, encoding), "native title must identify the exact fixture");
			assertTrue((int) visible.invokeExact(hwnd) != 0, "owned HWND must still be visible");
			var pid = arena.allocate(integer);
			assertTrue((int) pidOf.invokeExact(hwnd, pid) != 0, "could not resolve HWND owner PID");
			assertEquals(ProcessHandle.current().pid(), Integer.toUnsignedLong(pid.get(integer, 0)),
				"do not post WM_CLOSE to a different process");
			assertTrue((int) post.invokeExact(hwnd, 0x0010, 0L, 0L) != 0, "WM_CLOSE was not posted");
		} catch (RuntimeException | Error e) {
			throw e;
		} catch (Throwable e) {
			throw new AssertionError("Could not close the exact owned Windows frame", e);
		}
	}

	private static void clickWindowCenter(Robot robot, JFrame target) {
		Point location = target.getLocationOnScreen();
		robot.mouseMove(location.x + target.getWidth() / 2, location.y + target.getHeight() / 2);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
	}

	private static DocumentFrame createDocumentFrame(GraphicManager graphicManager, String name) {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project project = Project.createProject(ResourcePool.createRourcePool(name + " pool", undo), undo);
		project.setName(name);
		project.setFileName("C:/fixtures/" + name.toLowerCase().replace(' ', '-') + ".mpo");
		TestDocumentFrame frame = new TestDocumentFrame(graphicManager, project, name.toLowerCase().replace(' ', '-'));
		project.setDirty(false);
		project.setGroupDirty(false);
		return frame;
	}

	@Test
	void cleanedUpDocumentFrameNoLongerReceivesGlobalPreferenceUpdates() throws Exception {
		TestDocumentFrame[] frames = new TestDocumentFrame[2];
		GlobalPreferences[] preferences = new GlobalPreferences[1];
		JFrame[] oldOwner = new JFrame[1];
		try {
			SwingUtilities.invokeAndWait(() -> {
				MainRibbonFrame mainWindow = new MainRibbonFrame("Preference listener lifecycle", null);
				window = mainWindow;
				DesktopWindowGraphicManager graphicManager = new DesktopWindowGraphicManager(mainWindow);
				mainWindow.setGraphicManager(graphicManager);
				preferences[0] = graphicManager.getPreferences();
				frames[0] = (TestDocumentFrame) createDocumentFrame(graphicManager, "Preference Old");
				frames[1] = (TestDocumentFrame) createDocumentFrame(graphicManager, "Preference Live");
				oldOwner[0] = new JFrame("Closed document owner");
				oldOwner[0].setContentPane(frames[0]);
				frames[0].callbackCount = 0;
				frames[1].callbackCount = 0;
				frames[0].cleanUp();
				oldOwner[0].dispose();
				preferences[0].fireUpdateEvent(this, preferences[0]);
			});
			SwingUtilities.invokeAndWait(() -> {
				assertEquals(0, frames[0].callbackCount, "cleaned-up document must be removed from global preference listeners");
				assertEquals(1, frames[1].callbackCount, "the live document must receive the preference update once");
			});
		} finally {
			if (frames[1] != null) SwingUtilities.invokeAndWait(frames[1]::cleanUp);
			if (oldOwner[0] != null) SwingUtilities.invokeAndWait(oldOwner[0]::dispose);
		}
	}

	private static final class DesktopWindowGraphicManager extends GraphicManager {
		private DocumentFrame currentFrame;

		DesktopWindowGraphicManager(JFrame frame) {
			super(frame);
		}

		@Override public void activateDocumentWindow(DocumentFrame frame) {
			currentFrame = frame;
			getFrameManager().activateFrame(frame);
		}

		@Override public DocumentFrame getCurrentFrame() {
			return currentFrame;
		}
	}

	private static final class TestDocumentFrame extends DocumentFrame {
		private static final long serialVersionUID = 1L;
		private int callbackCount;

		TestDocumentFrame(GraphicManager manager, Project project, String id) {
			super(manager, project, id);
			removeAll();
			setLayout(new BorderLayout());
			add(new JLabel(project.getName() + " independent project window", SwingConstants.CENTER), BorderLayout.CENTER);
		}

		@Override public void activateGanttView() {
			// The window-management test deliberately does not construct a full ribbon toolbar.
		}

		@Override public void objectChanged(ObjectEvent event) {
			callbackCount++;
		}
	}

	@Test
	void robotSwitchesBetweenTwoOpenProjectsWithoutMixingFrames() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "A desktop session is required for Robot acceptance coverage.");
		DefaultFrameManager[] manager = new DefaultFrameManager[1];
		TestNamedFrame first = new TestNamedFrame("first", "Project Alpha");
		TestNamedFrame second = new TestNamedFrame("second", "Project Beta");
		JComboBox<?>[] selector = new JComboBox<?>[1];
		JPanel[] container = new JPanel[1];
		SwingUtilities.invokeAndWait(() -> {
			container[0] = new JPanel(new BorderLayout());
			manager[0] = new DefaultFrameManager(container[0], new JPanel(), new GraphicManager(container[0]));
			manager[0].addFrame(first);
			manager[0].addFrame(second);
			selector[0] = (JComboBox<?>) manager[0].getProjectComboPanel().getComponent(0);
			window = new JFrame("Multiple project GUI acceptance");
			window.setAlwaysOnTop(true);
			window.add(manager[0].getProjectComboPanel(), BorderLayout.NORTH);
			window.add(container[0], BorderLayout.CENTER);
			window.setPreferredSize(new Dimension(800, 420));
			window.pack();
			window.setVisible(true);
		});
		GuiAcceptanceSupport.await(() -> window.isShowing() && selector[0].isShowing(), "project selector was not visible");
		Robot robot = new com.microproject.ui.testsupport.GuiRobot();
		robot.setAutoDelay(40);
		click(robot, selector[0]);
		robot.keyPress(KeyEvent.VK_HOME);
		robot.keyRelease(KeyEvent.VK_HOME);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> manager[0].getSelectedFrame() == first, "Robot selection did not activate the first project");
		SwingUtilities.invokeAndWait(() -> {
			assertSame(first, container[0].getComponent(0));
			assertTrue(first.isActive() && first.isVisible());
			assertFalse(second.isActive() || second.isVisible());
		});

		click(robot, selector[0]);
		robot.keyPress(KeyEvent.VK_END);
		robot.keyRelease(KeyEvent.VK_END);
		robot.keyPress(KeyEvent.VK_ENTER);
		robot.keyRelease(KeyEvent.VK_ENTER);
		GuiAcceptanceSupport.await(() -> manager[0].getSelectedFrame() == second, "Robot selection did not activate the second project");
		SwingUtilities.invokeAndWait(() -> {
			assertSame(second, container[0].getComponent(0));
			assertTrue(second.isActive() && second.isVisible());
			assertFalse(first.isActive() || first.isVisible());
		});

		var arrange = (javax.swing.JButton) java.util.Arrays.stream(manager[0].getProjectComboPanel().getComponents())
			.filter(component -> "windowArrangementMenu".equals(component.getName())).findFirst().orElseThrow();
		WindowAcceptanceAssertions.clickComponent(robot, arrange);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(javax.swing.MenuSelectionManager.defaultManager()
			.getSelectedPath()).anyMatch(entry -> entry instanceof javax.swing.JPopupMenu popup
				&& popup.isShowing() && popup.getInvoker() == arrange), "Windows menu didn't open");
		WindowAcceptanceAssertions.clickComponent(robot, arrange);
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(javax.swing.MenuSelectionManager.defaultManager()
			.getSelectedPath()).noneMatch(entry -> entry instanceof javax.swing.JPopupMenu popup
				&& popup.isShowing() && popup.getInvoker() == arrange), "repeated Windows button must close its menu");
		assertSame(second, manager[0].getSelectedFrame());
		assertEquals(FrameManager.WindowArrangement.SINGLE, manager[0].getCurrentArrangement());
		WindowAcceptanceAssertions.clickComponent(robot, arrange);
		var horizontal = new java.util.concurrent.atomic.AtomicReference<javax.swing.JMenuItem>();
		GuiAcceptanceSupport.await(() -> java.util.Arrays.stream(javax.swing.MenuSelectionManager.defaultManager()
			.getSelectedPath()).filter(entry -> entry instanceof javax.swing.JPopupMenu popup
				&& popup.isShowing() && popup.getInvoker() == arrange).map(javax.swing.JPopupMenu.class::cast)
			.flatMap(popup -> java.util.Arrays.stream(popup.getComponents()))
			.filter(entry -> entry instanceof javax.swing.JMenuItem item && "arrangeHORIZONTAL".equals(item.getName()))
			.map(javax.swing.JMenuItem.class::cast).findFirst().map(item -> { horizontal.set(item); return true; })
			.orElse(false), "reopening Windows must expose its arrange command");
		WindowAcceptanceAssertions.clickComponent(robot, horizontal.get());
		GuiAcceptanceSupport.await(() -> manager[0].getCurrentArrangement() == FrameManager.WindowArrangement.HORIZONTAL,
				"horizontal arrangement was not applied");
		capture(robot, "msp-window-switch-horizontal.png");

		SwingUtilities.invokeAndWait(() -> manager[0].arrangeAll(FrameManager.WindowArrangement.VERTICAL));
		GuiAcceptanceSupport.await(() -> manager[0].getCurrentArrangement() == FrameManager.WindowArrangement.VERTICAL,
				"vertical arrangement was not applied");
		capture(robot, "msp-window-switch-vertical.png");

		SwingUtilities.invokeAndWait(() -> manager[0].arrangeAll(FrameManager.WindowArrangement.CASCADE));
		GuiAcceptanceSupport.await(() -> manager[0].getCurrentArrangement() == FrameManager.WindowArrangement.CASCADE,
				"cascade arrangement was not applied");
		capture(robot, "msp-window-switch-cascade.png");

		// MSP's maximized active-project view returns from every multi-window
		// arrangement without closing or losing either project frame.
		SwingUtilities.invokeAndWait(() -> manager[0].arrangeAll(FrameManager.WindowArrangement.SINGLE));
		GuiAcceptanceSupport.await(() -> manager[0].getCurrentArrangement() == FrameManager.WindowArrangement.SINGLE,
				"active-project-only arrangement was not applied");
		SwingUtilities.invokeAndWait(() -> {
			assertSame(second, container[0].getComponent(0));
			assertTrue(second.isActive() && second.isVisible());
			assertFalse(first.isActive() || first.isVisible());
		});
		capture(robot, "msp-window-switch-active-project-only.png");
	}

	private void capture(Robot robot, String fileName) throws Exception {
		Path artifact = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), fileName);
		Files.createDirectories(artifact.getParent());
		ImageIO.write(robot.createScreenCapture(window.getBounds()), "png", artifact.toFile());
	}

	private static void captureDesktopWindows(Robot robot, JFrame primary, JFrame secondary, String fileName) throws Exception {
		Rectangle[] bounds = new Rectangle[2];
		SwingUtilities.invokeAndWait(() -> {
			bounds[0] = primary.getBounds();
			bounds[1] = secondary.getBounds();
		});
		Rectangle captureArea = bounds[0].union(bounds[1]);
		Path artifact = Path.of(System.getProperty("microproject.gui.artifacts.dir", "build/guiTest-artifacts"), fileName);
		Files.createDirectories(artifact.getParent());
		ImageIO.write(robot.createScreenCapture(captureArea), "png", artifact.toFile());
	}

	private static void click(Robot robot, JComboBox<?> combo) throws Exception {
		Point[] center = new Point[1];
		SwingUtilities.invokeAndWait(() -> {
			Point location = combo.getLocationOnScreen();
			center[0] = new Point(location.x + combo.getWidth() / 2, location.y + combo.getHeight() / 2);
		});
		robot.mouseMove(center[0].x, center[0].y);
		robot.mousePress(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
	}

	private static final class TestNamedFrame extends NamedFrame {
		private TestNamedFrame(String id, String title) {
			super(id, new ImageIcon());
			setTabTitle(title);
			setLayout(new BorderLayout());
			setBackground("first".equals(id) ? new Color(230, 242, 255) : new Color(236, 250, 232));
			setOpaque(true);
			setBorder(BorderFactory.createTitledBorder(title + " — GUI fixture"));
			add(new JLabel(title + " project window", SwingConstants.CENTER), BorderLayout.CENTER);
		}
	}
}
