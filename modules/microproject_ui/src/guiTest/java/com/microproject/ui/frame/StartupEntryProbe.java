/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.WindowEvent;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.prefs.Preferences;

import javax.swing.JDialog;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/** An isolated child JVM which invokes the actual packaged application entry. */
final class StartupEntryProbe {
	private static final String RESOURCE = "com/microproject/configuration/configuration.xml";
	private static final String MAIN = "com.microproject.ui.app.Main";
	private static final String FRAME_FACTORY = "com.microproject.ui.frame.MainFrameFactory";
	static final String CUSTOM_FONT = "Monospaced-BOLD-19";
	private static final Set<String> STARTUP_FONT_KEYS = Set.of("Label.font", "Button.font");

	record ExpectedDocument(Path file, String taskName) {}
	private record ObservedDocument(Path file, List<String> taskNames) {}

	private static final class GateLoader extends URLClassLoader {
		final CountDownLatch entered = new CountDownLatch(1);
		final CountDownLatch release = new CountDownLatch(1);
		final AtomicReference<Thread> reader = new AtomicReference<>();
		volatile boolean readOnEdt;
		final AtomicInteger opens = new AtomicInteger();
		final String mode;

		GateLoader(URL[] urls, String mode) {
			super(urls, ClassLoader.getPlatformClassLoader());
			this.mode = mode;
		}

		@Override public URL getResource(String name) {
			if (!name.equals(RESOURCE)) return super.getResource(name);
			URL original = super.getResource(name);
			if (original == null) throw new AssertionError("installed classpath lacks the original config");
			if (mode.equals("missing")) {
				awaitResourceGate();
				return null;
			}
			try {
				return URL.of(URI.create("fixture:/configuration.xml"), new URLStreamHandler() {
					@Override protected URLConnection openConnection(URL url) {
						return new URLConnection(url) {
							@Override public void connect() { connected = true; }
							@Override public InputStream getInputStream() throws IOException {
								awaitResourceGate();
								if (!mode.equals("wrong-root") && !mode.equals("empty-graphic") && !mode.equals("malformed"))
									return original.openStream();
								try (InputStream stream = original.openStream()) {
									String config = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
									String modified = switch (mode) {
										case "wrong-root" -> config.replace("<configuration>", "<not-configuration>")
											.replace("</configuration>", "</not-configuration>");
										case "empty-graphic" -> config.replaceFirst("<graphic\\s[^>]*?/>", "<graphic/>");
										default -> config + "\n<malformed-fixture\n";
									};
									check(!modified.equals(config), "config mutation did not affect the installed bytes");
									return new ByteArrayInputStream(modified.getBytes(StandardCharsets.UTF_8));
								}
							}
						};
					}
				});
			} catch (MalformedURLException failure) {
				throw new AssertionError(failure);
			}
		}

		private void awaitResourceGate() {
			reader.set(Thread.currentThread());
			readOnEdt = EventQueue.isDispatchThread();
			opens.incrementAndGet();
			entered.countDown();
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(48);
			boolean interrupted = false;
			try {
				while (release.getCount() != 0) {
					long remaining = deadline - System.nanoTime();
					if (remaining <= 0) throw new AssertionError("test did not release the resource");
					try {
						release.await(remaining, TimeUnit.NANOSECONDS);
					} catch (InterruptedException interruptedRead) {
						// A native read can finish even after cancellation. The timeout case proves it cannot publish.
						interrupted = true;
					}
				}
			} finally {
				if (interrupted) Thread.currentThread().interrupt();
			}
		}
	}

	public static void main(String[] args) {
		try {
			String mode = args[1];
			boolean mixed = mode.equals("healthy-mixed-quoted") || mode.equals("healthy-mixed-legacy");
			List<ExpectedDocument> expected = mixed ? List.of(
				new ExpectedDocument(Path.of(args[2]), args[3]),
				new ExpectedDocument(Path.of(args[4]), args[5])) : List.of();
			run(Path.of(args[0]), mode, Arrays.copyOfRange(args, mixed ? 6 : 2, args.length), expected);
		} catch (Throwable failure) {
			failure.printStackTrace(System.err);
			System.exit(2); // This helper owns only its disposable child process.
		}
	}

	private static void run(Path libs, String mode, String[] applicationArgs, List<ExpectedDocument> expected) throws Exception {
		URL[] jars;
		try (var paths = Files.list(libs)) {
			List<Path> sorted = paths.filter(p -> p.getFileName().toString().endsWith(".jar"))
				.sorted(Comparator.comparingInt((Path p) -> p.getFileName().toString().equals("microproject_ui.jar") ? 0 : 1)
					.thenComparing(p -> p.getFileName().toString()))
				.toList();
			jars = new URL[sorted.size()];
			for (int i = 0; i < jars.length; i++) jars[i] = sorted.get(i).toUri().toURL();
		}
		GateLoader loader = new GateLoader(jars, mode);
		// The native launcher uses the installed classpath on both main and EDT.
		// Give the observer's EDT the same service-loader context as the isolated app.
		Thread.currentThread().setContextClassLoader(loader);
		Set<String> appliedCustomKeys = ConcurrentHashMap.newKeySet();
		AtomicReference<String> fontOrderingFailure = new AtomicReference<>();
		var initialLookAndFeel = onEdt(() -> {
			UIManager.getDefaults().addPropertyChangeListener(event -> {
				String key = event.getPropertyName();
				if (!STARTUP_FONT_KEYS.contains(key) || !(event.getNewValue() instanceof Font font) || !isCustomFont(font))
					return;
				appliedCustomKeys.add(key);
				if (loader.release.getCount() != 0 || !EventQueue.isDispatchThread()
						|| !UIManager.getLookAndFeel().getClass().getName().startsWith("com.formdev.flatlaf.")
						|| Arrays.stream(Window.getWindows()).anyMatch(Frame.class::isInstance))
					fontOrderingFailure.compareAndSet(null, key + " changed before config/FlatLaf, off EDT, or after frame creation");
			});
			return UIManager.getLookAndFeel();
		});
		Preferences counters = Preferences.userRoot().node("/com/microproject/ui/app");
		counters.putInt("microprojectRunNumber", 17);
		AtomicReference<Throwable> unexpected = new AtomicReference<>();
		Thread.ofPlatform().name("test-native-main").start(() -> {
			Thread.currentThread().setContextClassLoader(loader);
			try {
				loader.loadClass(MAIN).getMethod("main", String[].class).invoke(null, (Object) applicationArgs);
			} catch (Throwable failure) {
				unexpected.set(failure);
				failure.printStackTrace(System.err);
			}
		});
		try {
			check(loader.entered.await(15, TimeUnit.SECONDS), "launcher never read required XML: " + unexpected.get());
			check(!loader.readOnEdt, "required configuration was read on the EDT");
			CountDownLatch heartbeat = new CountDownLatch(1);
			EventQueue.invokeLater(heartbeat::countDown);
			check(heartbeat.await(3, TimeUnit.SECONDS), "EDT canary was blocked while the real required resource was held");
			check(onEdt(() -> frame(loader)) == null, "a main frame was allocated before config readiness");
			check(onEdt(UIManager::getLookAndFeel) == initialLookAndFeel, "look and feel was applied before config readiness");
			check(appliedCustomKeys.isEmpty(), "custom Swing font was applied before config readiness: " + fontOrderingFailure.get());
			check(counters.getInt("microprojectRunNumber", -1) == 17
				&& counters.get("microprojectFirstRun", null) == null, "cold prefs were written before required config completed");
			if (mode.equals("healthy") || mode.equals("healthy-font") || !expected.isEmpty()) {
				loader.release.countDown();
				if (expected.isEmpty()) expectHealthy(loader, applicationArgs[mode.equals("healthy-font") ? 1 : 0]);
				else expectMixedDocuments(loader, expected);
				check(fontOrderingFailure.get() == null, fontOrderingFailure.get());
				check(appliedCustomKeys.equals(mode.equals("healthy") ? Set.of() : STARTUP_FONT_KEYS),
					"loaded Swing defaults did not match the startup font option: " + appliedCustomKeys);
				check(counters.getInt("microprojectRunNumber", -1) == 18
					&& counters.get("microprojectFirstRun", null) != null, "success did not record startup exactly once");
				check(loader.opens.get() == 1, "healthy cold startup did not read configuration exactly once");
				String details = expected.isEmpty() ? "canary, legacy file, first physical File action"
					: "XLSX and MPO task data in two showing document windows, in requested order";
				System.out.println("STARTUP_PROBE " + mode + ": " + details + "; startup font keys " + appliedCustomKeys);
				System.exit(0);
			}
			if (!mode.equals("timeout")) loader.release.countDown();
			String title = (String) loader.loadClass("com.microproject.ui.dialog.UsabilityStrings")
				.getMethod("text", String.class).invoke(null, "startup.configuration.title");
			String expectedTitle = Locale.getDefault().getLanguage().equals("ja")
				? "microProjectを起動できません" : "microProject could not start";
			check(title.equals(expectedTitle), "fatal error dialog title is not localized");
			try {
				await(() -> uncheckedEdt(() -> {
					check(frame(loader) == null, "invalid required configuration published an owner before reporting failure");
					return error(title) != null;
				}), mode.equals("timeout") ? 36 : 12, "no terminal startup error");
			} catch (AssertionError terminalFailure) {
				System.err.println("STARTUP_DIAGNOSTIC mode=" + mode + " locale="
					+ Locale.getDefault() + " zone=" + java.time.ZoneId.systemDefault()
					+ " headless=" + java.awt.GraphicsEnvironment.isHeadless() + " expected error title=" + title
					+ " launch exception=" + unexpected.get() + " opens=" + loader.opens.get());
				onEdt(() -> {
					for (Window window : Window.getWindows()) {
						String windowTitle = window instanceof JDialog dialog ? dialog.getTitle()
							: window instanceof Frame frame ? frame.getTitle() : "";
						System.err.println("STARTUP_WINDOW class=" + window.getClass().getName()
							+ " displaying=" + window.isDisplayable() + " showing=" + window.isShowing()
							+ " active=" + window.isActive() + " modal="
							+ (window instanceof JDialog dialog && dialog.isModal()) + " title=" + windowTitle);
					}
					return null;
				});
				Thread.getAllStackTraces().forEach((thread, stack) -> {
					String name = thread.getName();
					if (name.startsWith("AWT-EventQueue") || name.equals("loadConfig") || name.equals("test-native-main")
							|| name.equals("microproject-cold-start")) {
						System.err.println("STARTUP_THREAD name=" + name + " state=" + thread.getState());
						for (StackTraceElement location : stack) System.err.println("  " + location);
					}
				});
				throw terminalFailure;
			}
			if (mode.equals("timeout")) {
				loader.release.countDown();
				loader.reader.get().join(8_000);
				check(!loader.reader.get().isAlive(), "late resource read did not finish in the timeout control");
			}
			check(onEdt(() -> frame(loader)) == null, "a failed startup allocated a late frame");
			check(counters.getInt("microprojectRunNumber", -1) == 17
				&& counters.get("microprojectFirstRun", null) == null, "failure changed startup preferences");
			check(loader.opens.get() == 1, "failure unexpectedly retried required XML");
			System.out.println("STARTUP_PROBE " + mode + ": terminal error, no owner or preference writes");
			System.out.flush();
			onEdt(() -> { JDialog dialog = error(title); dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING)); return null; });
			// The application's main, not the probe, must exit nonzero after the modal report.
		} finally {
			loader.release.countDown();
		}
	}

	private static void expectHealthy(GateLoader loader, String path) throws Exception {
		await(() -> uncheckedEdt(() -> {
			Frame window = frame(loader);
			if (window == null || !window.isShowing()) return false;
			Object manager = window.getClass().getMethod("getGraphicManager").invoke(window);
			List<?> projects = (List<?>) manager.getClass().getMethod("getOpenProjects").invoke(manager);
			if (projects.size() != 1) return false;
			Object document = projects.getFirst();
			Object opened = document.getClass().getMethod("getFileName").invoke(document);
			return opened instanceof String name && Files.isSameFile(Path.of(path), Path.of(name));
		}), 14, "actual CLI launch did not open the single legacy document in a visible window");
		Point target = onEdt(() -> {
			Component tab = named(frame(loader), "microProjectRibbonTab-FileRibbonTask");
			check(tab != null && tab.isShowing(), "first physical File tab is not available");
			Point screen = tab.getLocationOnScreen();
			return new Point(screen.x + tab.getWidth() / 2, screen.y + tab.getHeight() / 2);
		});
		Robot robot = new Robot();
		robot.mouseMove(target.x, target.y);
		robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
		robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
		await(() -> uncheckedEdt(() -> {
			Component overlay = named(frame(loader), "officeBackstageOverlay");
			return overlay != null && overlay.isShowing();
		}), 7, "the first actual File click did not open Backstage");
	}

	private static void expectMixedDocuments(GateLoader loader, List<ExpectedDocument> expected) throws Exception {
		var observation = new AtomicReference<List<ObservedDocument>>();
		Class<?> projectType = loader.loadClass("com.microproject.model.task.Project");
		await(() -> uncheckedEdt(() -> {
			Frame window = frame(loader);
			if (window == null || !window.isShowing()) return false;
			Object manager = window.getClass().getMethod("getGraphicManager").invoke(window);
			List<?> projects = (List<?>) manager.getClass().getMethod("getOpenProjects").invoke(manager);
			check(projects.size() <= expected.size(), "startup opened unintended documents");
			if (projects.size() != expected.size()) return false;
			// getOpenProjects follows the frame manager's actual insertion order.
			// Snapshot the app-owned frames on EDT; perform file identity checks off EDT.
			Set<Window> hosts = new HashSet<>();
			List<ObservedDocument> actual = new ArrayList<>();
			for (Object project : projects) {
				Object frame = manager.getClass().getMethod("getFrameForProject", projectType).invoke(manager, project);
				if (!(frame instanceof Component document) || !document.isShowing()) return false;
				Window host = SwingUtilities.getWindowAncestor(document);
				if (host == null || !host.isShowing() || !hosts.add(host)) return false;
				Object rawPath = projectType.getMethod("getFileName").invoke(project);
				check(rawPath instanceof String, "an opened document has no source path");
				Path file = Path.of((String) rawPath);
				List<?> tasks = (List<?>) projectType.getMethod("getTaskList").invoke(project);
				List<String> taskNames = new ArrayList<>();
				for (Object task : tasks)
					taskNames.add((String) task.getClass().getMethod("getName").invoke(task));
				actual.add(new ObservedDocument(file, List.copyOf(taskNames)));
			}
			observation.set(List.copyOf(actual));
			return true;
		}), 22, "actual Java CLI did not open both synthetic documents in separate showing windows");
		for (int i = 0; i < expected.size(); i++) {
			ExpectedDocument desired = expected.get(i);
			ObservedDocument observed = observation.get().get(i);
			check(Files.isSameFile(desired.file(), observed.file()), "unexpected path or open order at position " + i);
			check(observed.taskNames().equals(List.of(desired.taskName())), "wrong synthetic project data at position " + i);
		}
	}

	private static boolean isCustomFont(Font font) {
		return font.getFamily(Locale.ROOT).equals("Monospaced") && font.isBold() && font.getSize() == 19;
	}

	private static Frame frame(ClassLoader loader) throws ReflectiveOperationException {
		return (Frame) loader.loadClass(FRAME_FACTORY).getMethod("getMainFrame").invoke(null);
	}

	private static JDialog error(String title) {
		return Arrays.stream(Window.getWindows()).filter(w -> w instanceof JDialog d && d.isShowing() && title.equals(d.getTitle()))
			.map(JDialog.class::cast).findFirst().orElse(null);
	}

	private static Component named(Component component, String name) {
		if (name.equals(component.getName())) return component;
		if (component instanceof Container ancestor)
			for (Component child : ancestor.getComponents()) {
				Component found = named(child, name);
				if (found != null) return found;
			}
		return null;
	}

	private static <T> T onEdt(Callable<T> work) throws Exception {
		FutureTask<T> task = new FutureTask<>(work);
		SwingUtilities.invokeAndWait(task);
		return task.get();
	}

	private static boolean uncheckedEdt(Callable<Boolean> work) {
		try { return onEdt(work); }
		catch (Exception failure) { throw new AssertionError(failure); }
	}

	private static void await(BooleanSupplier ready, int seconds, String message) throws InterruptedException {
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
		while (!ready.getAsBoolean()) {
			check(System.nanoTime() <= end, message);
			Thread.sleep(25);
		}
	}

	private static void check(boolean ok, String message) {
		if (!ok) throw new AssertionError(message);
	}
}
