/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.swing.SwingUtilities;

import com.microproject.preference.GlobalPreferences;
import com.microproject.util.Alert;
import com.microproject.util.BrowserControl;
import com.microproject.util.VersionUtils;
import com.microproject.util.temporary.TemporaryCleanupQueue;

/**
 * Lightweight update checker (#338, plan D). Queries the GitHub Releases
 * latest endpoint on a background thread at startup and offers to open the
 * releases page when a newer version is published. Never blocks the EDT,
 * silently skips when offline/headless, and can be disabled from
 * Preferences ({@link GlobalPreferences#isCheckForUpdates()}).
 * <p>
 * The application never downloads or installs an update itself. In the
 * Microsoft Store distribution the Store updates the app, so no network
 * request is made and the manual check opens the Store page instead.
 */
public final class UpdateChecker {

	private static final Logger logger = Logger.getLogger(UpdateChecker.class.getName());
	static final String RELEASES_URL = "https://github.com/tetsuji16/microProject/releases/latest";
	static final String STORE_PRODUCT_URI = "ms-windows-store://pdp/?ProductId=9N89VPNDHP93";
	private static final String DISTRIBUTION_PROPERTY = "microproject.distribution";
	private static final String API_URL = "https://api.github.com/repos/tetsuji16/microProject/releases/latest";
	private static final int TIMEOUT_MILLIS = 5000;
	private static final int MAX_RELEASE_JSON_BYTES = 1024 * 1024;
	private static final String STAGING_DIRECTORY_PROPERTY = "microproject.update.staging-directory";
	/** Name prefix of every file earlier versions wrote to the update folder. */
	private static final String STAGED_FILE_PREFIX = "microProject-update-";

	/**
	 * Lazily created HTTP client. The client lives in a nested holder so that
	 * loading {@link UpdateChecker} never links {@code java.net.http}: a packaged
	 * runtime image built without that module must not fail class initialization
	 * during startup. The update check is optional, startup is not.
	 */
	private static final class Transport {
		static final HttpClient HTTP = HttpClient.newBuilder()
				.connectTimeout(Duration.ofMillis(TIMEOUT_MILLIS))
				.followRedirects(HttpClient.Redirect.NEVER)
				.build();
	}

	private static final CheckRoutes RELEASE_CHECKS = new CheckRoutes(
		() -> !GraphicsEnvironment.isHeadless(), UpdateChecker::isUpdateCheckEnabled,
		VersionUtils::getVersion, UpdateChecker::fetchLatestVersion, SwingUtilities::invokeLater,
		UpdateChecker::presentNotice, () -> BrowserControl.displayURL(STORE_PRODUCT_URI));

	private UpdateChecker() {
	}

	/** Whether this installation was delivered by the Microsoft Store, which updates the app itself. */
	public static boolean isStoreDistribution() {
		return "store".equalsIgnoreCase(System.getProperty(DISTRIBUTION_PROPERTY));
	}

	/** Fire an asynchronous check; returns immediately. */
	public static void checkInBackground(GlobalPreferences preferences) {
		checkInBackground(preferences, isStoreDistribution(), stagingDirectory());
	}

	/** Whether this runtime image provides {@code java.net.http}; a jlink image may omit it. */
	static boolean isHttpTransportAvailable() {
		try {
			Class.forName("java.net.http.HttpClient");
			return true;
		} catch (ClassNotFoundException | LinkageError unavailable) {
			return false;
		}
	}

	/**
	 * Testable variant. Returns the started check thread, or null when no network
	 * request is made (Store distribution, preference off, runtime image without
	 * java.net.http, development build, headless, or joining an existing check).
	 */
	static Thread checkInBackground(GlobalPreferences preferences, boolean store, Path leftoverDirectory) {
		return checkInBackground(preferences, store, leftoverDirectory, UpdateChecker::isHttpTransportAvailable);
	}

	static Thread checkInBackground(GlobalPreferences preferences, boolean store, Path leftoverDirectory,
			BooleanSupplier httpTransportAvailable) {
		return checkInBackground(preferences, store, leftoverDirectory, httpTransportAvailable,
			UpdateChecker::startBackgroundCleanup);
	}

	/**
	 * Startup calls this on the event dispatch thread, so the leftover cleanup
	 * (folder listing and deletes) is handed to {@code cleanupExecutor} instead of
	 * running on the calling thread (issue #1893).
	 */
	static Thread checkInBackground(GlobalPreferences preferences, boolean store, Path leftoverDirectory,
			BooleanSupplier httpTransportAvailable, Executor cleanupExecutor) {
		if (leftoverDirectory != null)
			cleanupExecutor.execute(() -> cleanupStaleArtifacts(leftoverDirectory));
		return RELEASE_CHECKS.checkInBackground(store,
			() -> preferences != null && preferences.isCheckForUpdates(), httpTransportAvailable);
	}

	/**
	 * User-requested check. Ignores the startup preference and always reports an outcome.
	 * In the Store distribution it only opens the Store page.
	 */
	public static void checkNow() {
		RELEASE_CHECKS.checkNow(isStoreDistribution(), UpdateChecker::isHttpTransportAvailable);
	}

	enum NoticeKind { UPDATE_AVAILABLE, UP_TO_DATE, CHECK_FAILED, DEVELOPMENT_BUILD }

	record UpdateNotice(NoticeKind kind, String current, String latest) {
		UpdateNotice(NoticeKind kind) {
			this(kind, null, null);
		}
	}

	@FunctionalInterface
	interface ReleaseQuery {
		String fetch() throws IOException;
	}

	/** One release endpoint, with a shared flight covering fetch and its pending or open result. */
	static final class CheckRoutes {
		private final BooleanSupplier desktopAvailable;
		private final BooleanSupplier enabled;
		private final Supplier<String> currentVersion;
		private final ReleaseQuery query;
		private final Executor displayOn;
		private final Consumer<UpdateNotice> present;
		private final Runnable openStorePage;
		private Flight active;

		private static final class Flight {
			boolean manualRequested;

			Flight(boolean manualRequested) {
				this.manualRequested = manualRequested;
			}
		}

		CheckRoutes(BooleanSupplier desktopAvailable, BooleanSupplier enabled, Supplier<String> currentVersion,
				ReleaseQuery query, Executor displayOn, Consumer<UpdateNotice> present, Runnable openStorePage) {
			this.desktopAvailable = desktopAvailable;
			this.enabled = enabled;
			this.currentVersion = currentVersion;
			this.query = query;
			this.displayOn = displayOn;
			this.present = present;
			this.openStorePage = openStorePage;
		}

		Thread checkInBackground(boolean store, BooleanSupplier preference, BooleanSupplier httpAvailable) {
			if (store || !preference.getAsBoolean()) return null;
			if (!httpAvailable.getAsBoolean()) {
				logger.fine("Skipping update check: this runtime image has no java.net.http module");
				return null;
			}
			if (!enabled.getAsBoolean()) {
				logger.fine("Skipping update check for a local development build");
				return null;
			}
			return desktopAvailable.getAsBoolean() ? start(false) : null;
		}

		Thread checkNow(boolean store, BooleanSupplier httpAvailable) {
			if (store) {
				openStorePage.run();
				return null;
			}
			if (!desktopAvailable.getAsBoolean()) return null;
			if (!enabled.getAsBoolean()) {
				displayOn.execute(() -> present.accept(new UpdateNotice(NoticeKind.DEVELOPMENT_BUILD)));
				return null;
			}
			if (!httpAvailable.getAsBoolean()) {
				displayOn.execute(() -> present.accept(new UpdateNotice(NoticeKind.CHECK_FAILED)));
				return null;
			}
			return start(true);
		}

		private Thread start(boolean manual) {
			final Flight flight;
			synchronized (this) {
				if (active != null) {
					active.manualRequested |= manual;
					return null;
				}
				flight = new Flight(manual);
				active = flight;
			}

			try {
				return Thread.ofPlatform().name(manual ? "update-check-now" : "update-check").daemon(true)
					.start(() -> fetchAndDispatch(flight));
			} catch (RuntimeException | Error error) {
				release(flight);
				throw error;
			}
		}

		private void fetchAndDispatch(Flight flight) {
			boolean dispatched = false;
			try {
				UpdateNotice result = fetch();
				displayOn.execute(() -> present(flight, result));
				dispatched = true;
			} finally {
				if (!dispatched) release(flight);
			}
		}

		private UpdateNotice fetch() {
			try {
				String current = currentVersion.get();
				String found = query.fetch();
				if (found != null) {
					found = found.trim();
					NoticeKind kind = current == null || isNewer(found, current.trim())
						? NoticeKind.UPDATE_AVAILABLE : NoticeKind.UP_TO_DATE;
					return new UpdateNotice(kind, current, found);
				}
			} catch (Exception | LinkageError e) {
				logger.log(Level.FINE, "Update check failed", e);
			}
			return new UpdateNotice(NoticeKind.CHECK_FAILED);
		}

		private void present(Flight flight, UpdateNotice result) {
			synchronized (this) {
				if (!flight.manualRequested && result.kind() != NoticeKind.UPDATE_AVAILABLE) {
					// A manual request must either join this decision or start the next flight.
					release(flight);
					return;
				}
			}
			try {
				// A modal dialog may pump more EDT events. Do not hold the lock or allow
				// another offer while this result is visible.
				present.accept(result);
			} finally {
				release(flight);
			}
		}

		private synchronized void release(Flight flight) {
			if (active == flight) active = null;
		}
	}

	private static void presentNotice(UpdateNotice notice) {
		switch (notice.kind()) {
			case UPDATE_AVAILABLE -> offerUpgrade(notice.current(), notice.latest());
			case UP_TO_DATE -> Alert.warn(UsabilityStrings.text("update.upToDate")
				.replace("{0}", notice.current()));
			case CHECK_FAILED -> Alert.warn(UsabilityStrings.text("update.checkFailed"));
			case DEVELOPMENT_BUILD -> Alert.warn(UsabilityStrings.text("update.developmentBuild"));
		}
	}

	static String fetchLatestReleaseJson() throws IOException {
		return fetchLatestReleaseJson(URI.create(API_URL), TIMEOUT_MILLIS);
	}

	static String fetchLatestReleaseJson(URI endpoint, int timeoutMillis) throws IOException {
		HttpRequest request = HttpRequest.newBuilder(endpoint)
				.header("Accept", "application/vnd.github+json")
				.header("User-Agent", "microProject-update-checker")
				.timeout(Duration.ofMillis(timeoutMillis))
				.GET()
				.build();
		HttpResponse<byte[]> response = send(request, HttpResponse.BodyHandlers.limiting(
				HttpResponse.BodyHandlers.ofByteArray(), MAX_RELEASE_JSON_BYTES), Duration.ofMillis(timeoutMillis));
		if (response.statusCode() != 200) {
			throw new IOException("GitHub Releases API returned HTTP " + response.statusCode());
		}
		return new String(response.body(), StandardCharsets.UTF_8);
	}

	/**
	 * Sends an HTTP request with a deadline, converting common exceptions to IOExceptions.
	 */
	private static <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler, Duration deadline) throws IOException {
		java.util.concurrent.CompletableFuture<HttpResponse<T>> future = Transport.HTTP.sendAsync(request, handler);
		try {
			return future.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
		} catch (TimeoutException e) {
			future.cancel(true);
			throw new java.net.http.HttpTimeoutException("Request timed out after " + deadline);
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof IOException) throw (IOException) cause;
			throw new IOException("Request failed", cause);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new InterruptedIOException("Request interrupted");
		}
	}

	/** Folder where earlier versions staged installer downloads. */
	private static Path stagingDirectory() {
		String override = System.getProperty(STAGING_DIRECTORY_PROPERTY);
		if (override != null && !override.isBlank()) return Path.of(override).toAbsolutePath().normalize();
		String localAppData = System.getenv("LOCALAPPDATA");
		if (localAppData != null && !localAppData.isBlank()) return Path.of(localAppData, "microProject", "updates");
		String userHome = System.getProperty("user.home", ".");
		return Path.of(userHome, "AppData", "Local", "microProject", "updates");
	}

	/** Runs the leftover cleanup on its own daemon thread; returns that thread. */
	static Thread startBackgroundCleanup(Runnable cleanup) {
		return Thread.ofPlatform().name("update-cleanup").daemon(true).start(() -> {
			try {
				cleanup.run();
			} catch (RuntimeException e) {
				logger.log(Level.FINE, "Leftover update cleanup skipped", e);
			}
		});
	}

	/**
	 * Deletes the installer files earlier versions left in the update folder,
	 * regardless of age. Only files named with the staging prefix are touched.
	 * This version never writes there.
	 */
	static void cleanupStaleArtifacts(Path directory) {
		if (directory == null || !Files.isDirectory(directory)) return;
		try (var files = Files.list(directory)) {
			files.filter(path -> path.getFileName().toString().startsWith(STAGED_FILE_PREFIX))
					.filter(Files::isRegularFile)
					.forEach(path -> {
						if (!TemporaryCleanupQueue.deleteOrEnqueue(path))
							logger.log(Level.FINE, "Failed to remove leftover update file " + path);
					});
		} catch (IOException e) {
			logger.log(Level.FINE, "Failed to inspect update folder " + directory, e);
		}
	}

	/** Returns the tag_name of the latest GitHub release, or null. */
	static String fetchLatestVersion() throws IOException {
		return extractTagName(fetchLatestReleaseJson());
	}

	static String extractTagName(String json) {
		Matcher matcher = Pattern.compile("\\\"tag_name\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"").matcher(json);
		return matcher.find() ? matcher.group(1) : null;
	}

	static boolean isUpdateCheckEnabled() {
		return !VersionUtils.isDevelopmentBuild();
	}

	/**
	 * Compares dotted numeric versions (v-prefix and build suffix tolerated),
	 * e.g. v0.0.23 > 0.0.9, 0.0.23.140 > 0.0.23.
	 */
	static boolean isNewer(String candidate, String current) {
		return VersionUtils.compareVersions(candidate, current) > 0;
	}

	private static void offerUpgrade(String current, String latest) {
		String message = UsabilityStrings.text("update.available")
				.replace("{0}", current == null ? "" : current)
				.replace("{1}", latest);
		if (!Alert.okCancel(message)) return;
		BrowserControl.displayURL(RELEASES_URL);
	}
}
