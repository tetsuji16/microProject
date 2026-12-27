/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import java.awt.KeyboardFocusManager;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.Window;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.awt.geom.AffineTransform;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.opentest4j.TestAbortedException;

/** Shared last-resort desktop cleanup for every GUI acceptance fixture. */
public final class GuiEnvironmentExtension implements BeforeAllCallback, AfterAllCallback, BeforeEachCallback,
	AfterEachCallback, TestExecutionExceptionHandler {
	private static final ExtensionContext.Namespace SESSION_NAMESPACE =
		ExtensionContext.Namespace.create(GuiEnvironmentExtension.class);
	private static final String SESSION_LEASE = "desktop-session-lease";
	private static final String OVERLAP_MARK = "foreground-overlap-mark";
	private static final String TEST_FAILURE = "original-test-failure";
	private static final long COLLABORATION_CLOSE_WAIT_MILLIS = 10_000L;
	/** Sidecars already reported as still held; later tests do not wait on them again. */
	private static final Set<String> REPORTED_HELD_SIDECARS = ConcurrentHashMap.newKeySet();

	private record DesktopSession(GuiDesktopSessionCoordinator.Lease lease,
		GuiDesktopSessionCoordinator.ForegroundMonitor monitor) {
		private void close() throws Exception {
			Exception failure = null;
			if (monitor != null) {
				try {
					monitor.close();
				} catch (Exception closeFailure) {
					failure = closeFailure;
				}
			}
			try {
				lease.close();
			} catch (Exception closeFailure) {
				if (failure == null) failure = closeFailure;
				else failure.addSuppressed(closeFailure);
			}
			if (failure != null) throw failure;
		}
	}

	@Override
	public void beforeAll(ExtensionContext context) throws Exception {
		GuiDesktopSessionCoordinator.failIfEnvironmentContended();
		GuiDesktopSessionCoordinator.Lease lease;
		try {
			lease = GuiDesktopSessionCoordinator.acquireForCurrentProject();
		} catch (Exception | Error failure) {
			try {
				GuiDesktopSessionCoordinator.markEnvironmentContended("GUI_ENVIRONMENT_CONTENDED: "
					+ failure.getClass().getSimpleName() + ": " + failure.getMessage());
			} catch (IOException markerFailure) {
				failure.addSuppressed(markerFailure);
			}
			throw failure;
		}
		GuiDesktopSessionCoordinator.ForegroundMonitor monitor = null;
		try {
			String localAppData = System.getenv("LOCALAPPDATA");
			if (localAppData != null) clearIsolatedUserData(Path.of(localAppData), Path.of("build"));
			String configuredDirectory = System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts");
			monitor = GuiDesktopSessionCoordinator.monitorForegroundOverlaps(Path.of(configuredDirectory));
			context.getStore(SESSION_NAMESPACE).put(SESSION_LEASE, new DesktopSession(lease, monitor));
		} catch (Exception | Error failure) {
			try {
				GuiDesktopSessionCoordinator.markEnvironmentContended("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: "
					+ failure.getClass().getSimpleName() + ": " + failure.getMessage());
			} catch (IOException markerFailure) {
				failure.addSuppressed(markerFailure);
			}
			if (monitor != null) {
				try {
					monitor.close();
				} catch (Exception closeFailure) {
					failure.addSuppressed(closeFailure);
				}
			}
			try {
				lease.close();
			} catch (Exception closeFailure) {
				failure.addSuppressed(closeFailure);
			}
			throw failure;
		}
	}

	/**
	 * Each class starts without user data left by an earlier class, whatever order Gradle runs them in.
	 * A directory outside the build is left alone, so this can never delete a real user profile.
	 */
	static void clearIsolatedUserData(Path userData, Path buildDirectory) throws IOException {
		Path directory = userData.toAbsolutePath().normalize();
		Path build = buildDirectory.toAbsolutePath().normalize();
		if (directory.equals(build) || !directory.startsWith(build) || !Files.isDirectory(directory)) return;
		try (Stream<Path> paths = Files.walk(directory)) {
			for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
				if (!path.equals(directory)) Files.delete(path);
			}
		}
	}

	@Override
	public void afterAll(ExtensionContext context) throws Exception {
		Throwable failure = null;
		try {
			cleanupDesktop("GUI fixture class desktop cleanup");
		} catch (Throwable cleanupFailure) {
			failure = cleanupFailure;
		}
		DesktopSession session = context.getStore(SESSION_NAMESPACE).remove(SESSION_LEASE, DesktopSession.class);
		if (session != null) {
			try {
				session.close();
			} catch (Throwable closeFailure) {
				if (failure == null) failure = closeFailure;
				else failure.addSuppressed(closeFailure);
			}
		}
		if (failure instanceof Exception checked) throw checked;
		if (failure instanceof Error error) throw error;
		if (failure != null) throw new AssertionError("GUI desktop session cleanup failed", failure);
	}

	@Override
	public void beforeEach(ExtensionContext context) throws Exception {
		GuiDesktopSessionCoordinator.failIfEnvironmentContended();
		cleanupDesktop("GUI fixture pre-test cleanup");
		if (Boolean.getBoolean("microproject.gui.focusedRibbonMatrix")) {
			String configured = System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts");
			String name = "focused-" + context.getRequiredTestClass().getSimpleName() + "-" + context.getRequiredTestMethod().getName();
			writeEnvironmentSnapshot(Path.of(configured), name);
			if (GraphicsEnvironment.isHeadless()) throw new AssertionError("Focused ribbon matrix requires a real desktop");
			var actual = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
				.getDefaultConfiguration().getDefaultTransform();
			double requested = Double.parseDouble(System.getProperty("sun.java2d.uiScale"));
			if (Math.abs(actual.getScaleX() - requested) > 0.001 || Math.abs(actual.getScaleY() - requested) > 0.001)
				throw new AssertionError("Requested Java UI scale " + requested + " but actual transform was " + actual);
			if (!Locale.getDefault().getLanguage().equals(System.getProperty("user.language"))
					|| !Locale.getDefault().getCountry().equals(System.getProperty("user.country")))
				throw new AssertionError("Requested locale differs from actual default locale: " + Locale.getDefault());
		}
		// Historical Linux runs requested 1.5 from X11, which only exposes integral
		// Java transforms. This separate diagnostic records the actual 1.0 display;
		// it is not a focused/native 150% pass and cannot weaken the strict guard above.
		if ("true".equals(System.getenv("GUI_LEGACY_REQUESTED_SCALE_DIAGNOSTIC"))) {
			String method = context.getRequiredTestMethod().getName();
			if (!"Linux".equals(System.getProperty("os.name"))
					|| !"com.microproject.ui.ribbon.RibbonTabGuiAcceptanceTest".equals(context.getRequiredTestClass().getName())
					|| !java.util.Set.of("narrowRibbonExposesCollapsedCommandsThroughMousePopup",
							"highDpiRibbonCommandFamiliesRemainContainedAndNonOverlapping").contains(method)
					|| Boolean.getBoolean("microproject.gui.focusedRibbonMatrix")
					|| GraphicsEnvironment.isHeadless())
				throw new AssertionError("Historical requested-only Linux ribbon diagnostic has the wrong environment or target");
			String configured = System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts");
			writeEnvironmentSnapshot(Path.of(configured), "historical-requested-1.5-actual-1.0-" + method);
			var transform = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
				.getDefaultConfiguration().getDefaultTransform();
			if (!"1.5".equals(System.getProperty("sun.java2d.uiScale"))
					|| Math.abs(transform.getScaleX() - 1.0) > 0.001 || Math.abs(transform.getScaleY() - 1.0) > 0.001
					|| !Locale.JAPAN.equals(Locale.getDefault()))
				throw new AssertionError("Historical requested-only diagnostic requires requested 1.5, actual 1.0, ja-JP: " + transform);
		}
		// The application installs this dispatcher once at startup. Some fixtures put the default back when
		// they close, so install it for every test: UI callbacks then run on the EDT as in the product.
		com.microproject.util.UiDispatch.setDispatcher(new com.microproject.ui.util.SwingUiDispatcher());
		DesktopSession session = context.getParent().map(parent -> parent.getStore(SESSION_NAMESPACE)
			.get(SESSION_LEASE, DesktopSession.class)).orElse(null);
		// A window in front disturbs only a test that uses the mouse, the keyboard or a picture of the desktop.
		if (session != null && session.monitor() != null && !context.getRequiredTestClass().isAnnotationPresent(WithoutDesktop.class)) {
			long overlapMark = GuiDesktopSessionCoordinator.beginRobotTest(session.monitor());
			context.getStore(ExtensionContext.Namespace.create(GuiEnvironmentExtension.class, context.getUniqueId()))
				.put(OVERLAP_MARK, overlapMark);
		}
	}

	@Override
	public void afterEach(ExtensionContext context) throws Exception {
		String overlapEvents = "";
		IOException monitorFailure = null;
		try {
			overlapEvents = foregroundOverlapEvents(context);
		} catch (IOException failure) {
			monitorFailure = failure;
			overlapEvents = "GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: " + failure.getMessage();
		}
		DesktopSession session = context.getParent().map(parent -> parent.getStore(SESSION_NAMESPACE)
			.get(SESSION_LEASE, DesktopSession.class)).orElse(null);
		if (session != null) GuiDesktopSessionCoordinator.endRobotTest(session.monitor());
		if (!overlapEvents.isBlank() || monitorFailure != null) {
			String reason = monitorFailure != null
				? "GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: desktop ownership could not be verified. "
					+ monitorFailure.getMessage()
				: "GUI_ENVIRONMENT_CONTENDED: a foreign foreground window overlapped a test window during physical acceptance.";
			GuiDesktopSessionCoordinator.DesktopContendedException contention =
				new GuiDesktopSessionCoordinator.DesktopContendedException(reason
					+ " The original assertion is retained and no retry was applied. See the foreground-overlap artifact.");
			if (monitorFailure != null) contention.addSuppressed(monitorFailure);
			Throwable testFailure = context.getStore(ExtensionContext.Namespace.create(
				GuiEnvironmentExtension.class, context.getUniqueId())).get(TEST_FAILURE, Throwable.class);
			if (testFailure == null) testFailure = context.getExecutionException().orElse(null);
			try {
				captureFailure(context);
			} catch (Throwable captureFailure) {
				contention.addSuppressed(captureFailure);
			}
			try {
				GuiDesktopSessionCoordinator.markEnvironmentContended(contention.getMessage()
					+ System.lineSeparator() + overlapEvents);
			} catch (IOException markerFailure) {
				contention.addSuppressed(markerFailure);
			}
			try {
				cleanupDesktop("GUI fixture contended-test cleanup");
			} catch (Throwable cleanupFailure) {
				contention.addSuppressed(cleanupFailure);
			}
			if (testFailure != null) {
				testFailure.addSuppressed(contention);
				return;
			}
			throw contention;
		}
		cleanupDesktop("GUI fixture desktop cleanup");
		awaitClosedProjectFilesReleased();
	}

	/**
	 * A project closed by the test can still finish its collaboration close work, or a last
	 * metadata poll, on another thread. On Windows a file it holds keeps the test's temporary
	 * folder from being deleted, so wait for that work before JUnit removes the folder.
	 * A fixture that deletes its own saved-project folder calls this first, because its
	 * {@code @AfterEach} or {@code close()} runs before this extension's {@code afterEach}.
	 */
	public static void awaitClosedProjectFilesReleased() throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(COLLABORATION_CLOSE_WAIT_MILLIS);
		java.util.List<String> pending;
		while (!(pending = heldSidecarsNotYetReported()).isEmpty() && System.nanoTime() < deadline)
			Thread.sleep(20L);
		if (pending.isEmpty()) return;
		REPORTED_HELD_SIDECARS.addAll(pending);
		System.out.println("[GUI_COLLABORATION_CLOSE_PENDING] closed projects still hold files after "
			+ COLLABORATION_CLOSE_WAIT_MILLIS + " ms: " + pending);
	}

	private static java.util.List<String> heldSidecarsNotYetReported() {
		return com.microproject.collaboration.CollaborationSession.stoppedSessionsStillHoldingFiles().stream()
			.filter(sidecar -> !REPORTED_HELD_SIDECARS.contains(sidecar)).toList();
	}

	@Override
	public void handleTestExecutionException(ExtensionContext context, Throwable failure) throws Throwable {
		context.getStore(ExtensionContext.Namespace.create(GuiEnvironmentExtension.class, context.getUniqueId()))
			.put(TEST_FAILURE, failure);
		if (failure instanceof TestAbortedException) throw failure;
		try {
			captureFailure(context);
		} catch (Throwable captureFailure) {
			failure.addSuppressed(captureFailure);
		}
		throw failure;
	}

	private static void captureFailure(ExtensionContext context) throws Exception {
		String configuredDirectory = System.getProperty("microproject.gui.artifacts.dir", "build/reports/guiTest-artifacts");
		Path directory = Path.of(configuredDirectory);
		Files.createDirectories(directory);
		String safeName = (context.getRequiredTestClass().getSimpleName() + "-" + context.getDisplayName())
			.replaceAll("[^A-Za-z0-9_.-]", "_");
		writeEnvironmentSnapshot(directory, safeName);
		writeDesktopSessionSnapshot(directory, safeName);
		writeForegroundOverlapEvidence(context, directory, safeName);
		if (GraphicsEnvironment.isHeadless()) return;
		captureShowingWindows(directory, safeName + ".failure");
		StringBuilder windows = new StringBuilder();
		for (Window window : Window.getWindows()) {
			windows.append(window.getClass().getName())
				.append(" showing=").append(window.isShowing())
				.append(" displayable=").append(window.isDisplayable())
				.append(" bounds=").append(window.getBounds())
				.append(" title=").append(window instanceof java.awt.Frame frame ? frame.getTitle() : "")
				.append(System.lineSeparator());
		}
		Files.writeString(directory.resolve(safeName + ".windows.txt"), windows.toString());
		captureNativeDesktopState(directory, safeName);
	}

	/**
	 * Writes one PNG per showing application window, covering only that window's bounds, and never the desktop.
	 * Writes nothing and logs when no application window is showing.
	 * The first window is {@code baseName.png}; further windows are {@code baseName-2.png}, {@code baseName-3.png}, ...
	 */
	public static java.util.List<Path> captureShowingWindows(Path directory, String baseName) throws Exception {
		java.util.List<Path> written = new java.util.ArrayList<>();
		if (GraphicsEnvironment.isHeadless()) return written;
		Robot robot = null;
		int index = 0;
		for (Window window : Window.getWindows()) {
			if (!window.isShowing()) continue;
			Rectangle bounds = window.getBounds();
			if (bounds.width <= 0 || bounds.height <= 0) continue;
			if (robot == null) robot = new Robot();
			index++;
			Path file = directory.resolve(index == 1 ? baseName + ".png" : baseName + "-" + index + ".png");
			ImageIO.write(robot.createScreenCapture(bounds), "png", file.toFile());
			written.add(file);
		}
		if (written.isEmpty()) {
			System.err.println("GUI failure screenshot skipped for " + baseName
				+ ": no showing application window; the desktop is never captured.");
		}
		return written;
	}

	/** Union of the bounds of every showing application window, or null when none is showing. */
	public static Rectangle showingWindowsBounds() {
		Rectangle union = null;
		for (Window window : Window.getWindows()) {
			if (!window.isShowing() || window.getWidth() <= 0 || window.getHeight() <= 0) continue;
			union = union == null ? window.getBounds() : union.union(window.getBounds());
		}
		return union;
	}

	/**
	 * Captures {@code region} but keeps pixels only inside showing application windows; everything else is white,
	 * so other applications and the desktop never reach the image.
	 */
	public static BufferedImage captureShowingWindowsOnly(Robot robot, Rectangle region) {
		BufferedImage image = new BufferedImage(region.width, region.height, BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D graphics = image.createGraphics();
		try {
			graphics.setColor(java.awt.Color.WHITE);
			graphics.fillRect(0, 0, region.width, region.height);
			for (Window window : Window.getWindows()) {
				if (!window.isShowing()) continue;
				Rectangle part = window.getBounds().intersection(region);
				if (part.isEmpty()) continue;
				graphics.drawImage(robot.createScreenCapture(part), part.x - region.x, part.y - region.y, null);
			}
		} finally {
			graphics.dispose();
		}
		return image;
	}

	private static void writeDesktopSessionSnapshot(Path directory, String safeName) throws IOException {
		Path lockFile = Path.of(System.getProperty("java.io.tmpdir"), "microproject-gui-acceptance.lock");
		Path ownerFile = lockFile.resolveSibling(lockFile.getFileName() + ".owner");
		String state = "lockFile=" + lockFile + System.lineSeparator()
			+ "testProcessPid=" + ProcessHandle.current().pid() + System.lineSeparator()
			+ "lockOwner=" + (Files.exists(ownerFile) ? Files.readString(ownerFile) : "unavailable")
			+ System.lineSeparator();
		Files.writeString(directory.resolve(safeName + ".desktop-session.txt"), state);
	}

	private static void writeForegroundOverlapEvidence(ExtensionContext context, Path directory, String safeName) {
		try {
			DesktopSession session = context.getParent().map(parent -> parent.getStore(SESSION_NAMESPACE)
				.get(SESSION_LEASE, DesktopSession.class)).orElse(null);
			if (session == null || session.monitor() == null) return;
			String observed = foregroundOverlapEvents(context);
			String classification = observed.contains("GUI_ENVIRONMENT_MONITOR_UNAVAILABLE")
				? "GUI_ENVIRONMENT_MONITOR_UNAVAILABLE: desktop contention could not be ruled out."
				: observed.isBlank()
					? "No foreign foreground window overlapping a test window was observed during this test."
				: "GUI_ENVIRONMENT_CONTENDED_CANDIDATE: a foreign foreground window overlapped a test window during this test. "
					+ "The original assertion remains a failure; no retry or suppression was applied.";
			String process = session.monitor().processDiagnostics();
			String evidence = classification + System.lineSeparator() + observed + System.lineSeparator()
				+ "monitorProcessOutput=" + process;
			Files.writeString(directory.resolve(safeName + ".foreground-overlap.txt"), evidence);
		} catch (Exception diagnosticFailure) {
			try {
				Files.writeString(directory.resolve(safeName + ".foreground-overlap.txt"),
					"Foreground overlap evidence unavailable: " + diagnosticFailure.getClass().getSimpleName());
			} catch (IOException ignored) {
				// Preserve the original GUI assertion if diagnostic storage also fails.
			}
		}
	}

	private static String foregroundOverlapEvents(ExtensionContext context) throws IOException {
		DesktopSession session = context.getParent().map(parent -> parent.getStore(SESSION_NAMESPACE)
			.get(SESSION_LEASE, DesktopSession.class)).orElse(null);
		if (session == null || session.monitor() == null) return "";
		Long mark = context.getStore(ExtensionContext.Namespace.create(GuiEnvironmentExtension.class, context.getUniqueId()))
			.get(OVERLAP_MARK, Long.class);
		return mark == null ? "" : session.monitor().eventsSince(mark);
	}

	private static void captureNativeDesktopState(Path directory, String safeName) throws IOException {
		if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows")) return;
		Path projectDirectory = Path.of(System.getProperty("microproject.project.dir", "."));
		Path script = projectDirectory.resolve(".github/scripts/capture-gui-desktop-state.ps1");
		Path output = directory.resolve(safeName + ".native-desktop.txt");
		if (!Files.isRegularFile(script)) {
			Files.writeString(output, "native window snapshot unavailable: " + script + " not found");
			return;
		}
		Process process = null;
		try {
			process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
				"-ExecutionPolicy", "Bypass", "-File", script.toString(), "-TargetPid",
				Long.toString(ProcessHandle.current().pid())).redirectErrorStream(true).start();
			if (!process.waitFor(5, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				Files.writeString(output, "native window snapshot timed out after 5 seconds");
				return;
			}
			String snapshot = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
			Files.writeString(output, "exitCode=" + process.exitValue() + System.lineSeparator() + snapshot);
		} catch (InterruptedException interrupted) {
			if (process != null) process.destroyForcibly();
			Thread.currentThread().interrupt();
			Files.writeString(output, "native window snapshot interrupted");
		} catch (IOException exception) {
			Files.writeString(output, "native window snapshot failed: " + exception.getClass().getSimpleName());
		}
	}

	static void writeEnvironmentSnapshot(Path directory, String safeName) throws Exception {
		Files.createDirectories(directory);
		StringBuilder environment = new StringBuilder()
			.append("os.name=").append(System.getProperty("os.name")).append(System.lineSeparator())
			.append("os.version=").append(System.getProperty("os.version")).append(System.lineSeparator())
			.append("os.kernelVersion=").append(windowsKernelVersion()).append(System.lineSeparator())
			.append("os.arch=").append(System.getProperty("os.arch")).append(System.lineSeparator())
			.append("java.version=").append(System.getProperty("java.version")).append(System.lineSeparator())
			.append("locale.default=").append(Locale.getDefault().toLanguageTag()).append(System.lineSeparator())
			.append("locale.language=").append(System.getProperty("user.language")).append(System.lineSeparator())
			.append("locale.country=").append(System.getProperty("user.country")).append(System.lineSeparator())
			.append("java2d.uiScale=").append(System.getProperty("sun.java2d.uiScale", "default"))
				.append(System.lineSeparator());
		if (!GraphicsEnvironment.isHeadless()) {
			for (GraphicsDevice device : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
				var configuration = device.getDefaultConfiguration();
				Rectangle bounds = configuration.getBounds();
				java.awt.Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration);
				Rectangle usable = new Rectangle(bounds.x + insets.left, bounds.y + insets.top,
					bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom);
				AffineTransform transform = configuration.getDefaultTransform();
				environment.append("screen=").append(device.getIDstring())
					.append(" bounds=").append(bounds)
					.append(" insets=").append(insets)
					.append(" usable=").append(usable)
					.append(" scale=").append(transform.getScaleX()).append('x').append(transform.getScaleY())
					.append(System.lineSeparator());
			}
		}
		Files.writeString(directory.resolve(safeName + ".environment.txt"), environment.toString());
	}

	private static String windowsKernelVersion() {
		if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows")) return "not-applicable";
		Process process = null;
		try {
			process = new ProcessBuilder("cmd.exe", "/c", "ver").redirectErrorStream(true).start();
			if (!process.waitFor(3, TimeUnit.SECONDS)) {
				process.destroyForcibly();
				return "query timed out";
			}
			String output = new String(process.getInputStream().readAllBytes(), java.nio.charset.Charset.defaultCharset())
				.replace('\r', ' ').replace('\n', ' ').trim();
			return process.exitValue() == 0 ? output : "query failed: " + output;
		} catch (Exception exception) {
			if (process != null) process.destroyForcibly();
			return "query failed: " + exception.getClass().getSimpleName();
		}
	}

	private static void cleanupDesktop(String description) throws Exception {
		GuiAcceptanceSupport.runOnEdtWithTimeout(() -> {
			// Disposing a popup's window does not clear Swing's menu selection. A selection left by one
			// test keeps the popup's mouse grabber listening, and it can take the next test's first press
			// (#2530). Record it so the run shows which test left it, then clear it.
			javax.swing.MenuElement[] leftoverMenuPath = javax.swing.MenuSelectionManager.defaultManager().getSelectedPath();
			if (leftoverMenuPath.length > 0) {
				StringBuilder elements = new StringBuilder();
				for (javax.swing.MenuElement element : leftoverMenuPath)
					elements.append(elements.isEmpty() ? "" : ":").append(element.getComponent().getClass().getName());
				System.out.println("[GUI_LEFTOVER_MENU_PATH] cleanup=" + description + " elements=" + elements);
				javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath();
			}
			for (Window window : Window.getWindows()) {
				if (window.isDisplayable()) window.dispose();
			}
			KeyboardFocusManager.getCurrentKeyboardFocusManager().clearGlobalFocusOwner();
			Toolkit.getDefaultToolkit().sync();
		}, description);
	}
}
