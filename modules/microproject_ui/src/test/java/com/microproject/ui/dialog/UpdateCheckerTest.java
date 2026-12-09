/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.dialog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.microproject.preference.GlobalPreferences;
import com.microproject.ui.dialog.UpdateChecker.CheckRoutes;
import com.microproject.ui.dialog.UpdateChecker.NoticeKind;
import com.microproject.ui.dialog.UpdateChecker.UpdateNotice;
import com.microproject.util.VersionUtils;

class UpdateCheckerTest {
	@TempDir
	Path temporaryDirectory;
	private HttpServer server;

	@AfterEach
	void stopServer() {
		if (server != null) server.stop(0);
	}

	@Test
	void extractsTagNameFromGitHubJson() {
		String json = "{\"url\":\"x\",\"tag_name\": \"v0.0.24\",\"name\":\"release\"}";
		assertEquals("v0.0.24", UpdateChecker.extractTagName(json));
	}

	@Test
	void returnsNullWhenTagNameMissing() {
		assertNull(UpdateChecker.extractTagName("{\"name\":\"release\"}"));
	}

	@Test
	void detectsNewerVersions() {
		assertTrue(UpdateChecker.isNewer("v0.0.24", "0.0.23"));
		assertTrue(UpdateChecker.isNewer("0.1.0", "v0.0.99"));
		assertTrue(UpdateChecker.isNewer("0.0.23.140", "0.0.23"));
		assertTrue(UpdateChecker.isNewer("1.0", "0.9.9"));
	}

	@Test
	void sameOrOlderVersionsAreNotNewer() {
		assertFalse(UpdateChecker.isNewer("v0.0.23", "0.0.23"));
		assertFalse(UpdateChecker.isNewer("0.0.22", "0.0.23"));
		assertFalse(UpdateChecker.isNewer("0.0.23", "0.0.23.140"));
	}

	@Test
	void unparsableVersionsNeverTriggerUpgrade() {
		assertFalse(UpdateChecker.isNewer("snapshot", "0.0.23"));
		assertFalse(UpdateChecker.isNewer("0.0.24", "dev-build"));
	}

	@Test
	void enablesReleaseChecksOnlyForReleaseBuilds() {
		assertEquals(!VersionUtils.isDevelopmentBuild(), UpdateChecker.isUpdateCheckEnabled());
	}

	@Test
	void sharedTransportReadsReleaseJsonAndUsesCommonHeaders() throws Exception {
		server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/release", exchange -> {
			assertEquals("application/vnd.github+json", exchange.getRequestHeaders().getFirst("Accept"));
			assertEquals("microProject-update-checker", exchange.getRequestHeaders().getFirst("User-Agent"));
			byte[] response = "{\"tag_name\":\"v0.0.24\"}".getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, response.length);
			try (var output = exchange.getResponseBody()) {
				output.write(response);
			}
		});
		server.start();

		String json = UpdateChecker.fetchLatestReleaseJson(endpoint("/release"), 1000);

		assertEquals("v0.0.24", UpdateChecker.extractTagName(json));
	}

	@Test
	void sharedTransportRejectsHttpErrors() throws Exception {
		startResponse(404, "not found", 0);

		assertThrows(IOException.class, () -> UpdateChecker.fetchLatestReleaseJson(endpoint("/release"), 1000));
	}

	@Test
	void sharedTransportRejectsOversizedResponses() throws Exception {
		startResponse(200, "x".repeat(1024 * 1024 + 1), 0);

		assertThrows(IOException.class, () -> UpdateChecker.fetchLatestReleaseJson(endpoint("/release"), 1000));
	}

	@Test
	void malformedJsonIsReturnedToSharedParserWithoutTriggeringAnUpdate() throws Exception {
		startResponse(200, "{\"name\":\"release\"}", 0);

		assertNull(UpdateChecker.extractTagName(UpdateChecker.fetchLatestReleaseJson(endpoint("/release"), 1000)));
	}

	@Test
	void sharedTransportHonorsReadTimeout() throws Exception {
		startResponse(200, "{\"tag_name\":\"v0.0.24\"}", 250);

		assertThrows(IOException.class, () -> UpdateChecker.fetchLatestReleaseJson(endpoint("/release"), 50));
	}


	@Test
	void storeDistributionIsRecognizedFromTheSystemProperty() {
		String previous = System.getProperty("microproject.distribution");
		try {
			System.setProperty("microproject.distribution", "store");
			assertTrue(UpdateChecker.isStoreDistribution());
			System.setProperty("microproject.distribution", "STORE");
			assertTrue(UpdateChecker.isStoreDistribution());
			System.setProperty("microproject.distribution", "msi");
			assertFalse(UpdateChecker.isStoreDistribution());
			System.clearProperty("microproject.distribution");
			assertFalse(UpdateChecker.isStoreDistribution());
		} finally {
			if (previous == null) System.clearProperty("microproject.distribution");
			else System.setProperty("microproject.distribution", previous);
		}
	}

	@Test
	void storeDistributionStartsNoNetworkCheckButStillCleansLeftovers() throws Exception {
		Path updates = Files.createDirectories(temporaryDirectory.resolve("updates"));
		Path leftover = Files.createFile(updates.resolve("microProject-update-old.msi"));

		Thread check = UpdateChecker.checkInBackground(new GlobalPreferences(), true, updates);

		assertNull(check);
		awaitDeleted(leftover);
	}

	@Test
	void leftoverCleanupIsHandedOffInsteadOfRunningOnTheCallingThread() throws Exception {
		Path updates = Files.createDirectories(temporaryDirectory.resolve("updates"));
		Path leftover = Files.createFile(updates.resolve("microProject-update-old.msi"));
		List<Runnable> handedOff = new ArrayList<>();

		Thread check = UpdateChecker.checkInBackground(new GlobalPreferences(), true, updates, () -> true,
			handedOff::add);

		assertNull(check);
		assertTrue(Files.exists(leftover), "the calling thread (the EDT at startup) must not list or delete files");
		assertEquals(1, handedOff.size(), "the cleanup must be handed to the background executor");
		handedOff.get(0).run();
		assertFalse(Files.exists(leftover));
	}

	@Test
	void productionCleanupRunsOnABackgroundDaemonThread() throws Exception {
		Thread caller = Thread.currentThread();
		Thread[] runner = new Thread[1];

		Thread cleanup = UpdateChecker.startBackgroundCleanup(() -> runner[0] = Thread.currentThread());
		cleanup.join(5000);

		assertFalse(cleanup.isAlive());
		assertTrue(cleanup.isDaemon(), "the cleanup thread must not keep the application alive");
		assertTrue(runner[0] == cleanup && runner[0] != caller, "the cleanup must run on the started thread");
	}

	@Test
	void noNetworkCheckStartsWhenTheRuntimeImageHasNoHttpTransport() throws Exception {
		Path updates = Files.createDirectories(temporaryDirectory.resolve("updates"));
		Path leftover = Files.createFile(updates.resolve("microProject-update-old.msi"));

		Thread check = UpdateChecker.checkInBackground(new GlobalPreferences(), false, updates, () -> false);

		assertNull(check, "a runtime image without java.net.http must not start an update check");
		awaitDeleted(leftover); // leftover cleanup must still run without the HTTP transport
	}

	@Test
	void httpTransportIsAvailableInAFullJdk() {
		assertTrue(UpdateChecker.isHttpTransportAvailable(),
			"the JDK that runs the tests always provides java.net.http");
	}

	@Test
	void cleanupDeletesEveryLeftoverInstallerFileRegardlessOfAge() throws Exception {
		Path updates = Files.createDirectories(temporaryDirectory.resolve("updates"));
		Path fresh = Files.createFile(updates.resolve("microProject-update-fresh.msi.part"));
		Path old = Files.createFile(updates.resolve("microProject-update-old.msi"));
		Path manifest = Files.createFile(updates.resolve("microProject-update-old.msi.manifest"));
		Path unrelated = Files.createFile(updates.resolve("notes.txt"));
		Files.setLastModifiedTime(old, FileTime.from(Instant.now().minus(Duration.ofDays(30))));

		UpdateChecker.cleanupStaleArtifacts(updates);

		assertFalse(Files.exists(fresh));
		assertFalse(Files.exists(old));
		assertFalse(Files.exists(manifest));
		assertTrue(Files.exists(unrelated));
		assertTrue(Files.isDirectory(updates));
	}

	@Test
	void cleanupIgnoresAMissingFolder() {
		UpdateChecker.cleanupStaleArtifacts(temporaryDirectory.resolve("missing"));
		UpdateChecker.cleanupStaleArtifacts(null);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void sharesOneHeldHttpRequestAndOneOfferInBothEntryOrders(boolean backgroundFirst) throws Exception {
		var calls = new AtomicInteger();
		var fetched = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/release", exchange -> {
			calls.incrementAndGet();
			fetched.countDown();
			try {
				if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("test never released response");
				byte[] body = "{\"tag_name\":\"v0.1.1\"}".getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(200, body.length);
				try (var out = exchange.getResponseBody()) {
					out.write(body);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			} finally {
				exchange.close();
			}
		});
		server.start();

		URI releaseUri = endpoint("/release");
		var ui = new TestFeedback();
		var routes = ui.routes("0.1.0", () -> UpdateChecker.extractTagName(
			UpdateChecker.fetchLatestReleaseJson(releaseUri, 5000)));
		Thread leader = backgroundFirst ? automatic(routes) : manual(routes);
		try {
			assertTrue(fetched.await(5, TimeUnit.SECONDS));
			assertNull(backgroundFirst ? manual(routes) : automatic(routes));
			assertNull(manual(routes), "a second manual click joins the same check");
			assertEquals(1, calls.get());
			assertTrue(ui.queue.isEmpty());
		} finally {
			release.countDown();
			joinCheck(leader);
		}

		ui.deliver();
		assertEquals(1, calls.get());
		assertEquals(List.of(new UpdateNotice(NoticeKind.UPDATE_AVAILABLE, "0.1.0", "v0.1.1")), ui.results);
	}

	@Test
	void simultaneousEntrantsReserveOnlyOneWorker() throws Exception {
		var calls = new AtomicInteger();
		var ready = new CountDownLatch(2);
		var go = new CountDownLatch(1);
		var release = new CountDownLatch(1);
		var ui = new TestFeedback();
		var routes = ui.routes("0.1.0", () -> {
			calls.incrementAndGet();
			try {
				if (!release.await(5, TimeUnit.SECONDS)) throw new IOException("release timed out");
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new IOException("test worker interrupted", e);
			}
			return "0.1.1";
		});

		Thread automaticWorker = null;
		Thread manualWorker = null;
		try (ExecutorService entryThreads = Executors.newFixedThreadPool(2)) {
			Future<Thread> auto = entryThreads.submit(() -> {
				ready.countDown();
				if (!go.await(5, TimeUnit.SECONDS)) throw new AssertionError("entry gate timed out");
				return automatic(routes);
			});
			Future<Thread> explicit = entryThreads.submit(() -> {
				ready.countDown();
				if (!go.await(5, TimeUnit.SECONDS)) throw new AssertionError("entry gate timed out");
				return manual(routes);
			});
			try {
				assertTrue(ready.await(5, TimeUnit.SECONDS));
				go.countDown();
				automaticWorker = auto.get(5, TimeUnit.SECONDS);
				manualWorker = explicit.get(5, TimeUnit.SECONDS);
				assertTrue((automaticWorker == null) != (manualWorker == null));
			} finally {
				go.countDown();
				release.countDown();
				if (automaticWorker != null) joinCheck(automaticWorker);
				if (manualWorker != null) joinCheck(manualWorker);
			}
		}
		ui.deliver();
		assertEquals(1, calls.get());
		assertEquals(List.of(new UpdateNotice(NoticeKind.UPDATE_AVAILABLE, "0.1.0", "0.1.1")), ui.results);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void manualClickAfterTransportBeforeSilentStartupDeliveryGetsResult(boolean failed) throws Exception {
		var calls = new AtomicInteger();
		var ui = new TestFeedback();
		var routes = ui.routes("0.1.0", () -> {
			calls.incrementAndGet();
			if (failed) throw new IOException("controlled offline");
			return "v0.1.0";
		});

		joinCheck(automatic(routes));
		ui.deliver();
		assertTrue(ui.results.isEmpty(), "automatic latest/offline remains silent");

		joinCheck(automatic(routes));
		assertNull(manual(routes), "the queued result can still serve a manual caller");
		ui.deliver();
		NoticeKind expected = failed ? NoticeKind.CHECK_FAILED : NoticeKind.UP_TO_DATE;
		assertEquals(List.of(expected), ui.results.stream().map(UpdateNotice::kind).toList());

		joinCheck(manual(routes));
		ui.deliver();
		assertEquals(List.of(expected, expected), ui.results.stream().map(UpdateNotice::kind).toList());
		assertEquals(3, calls.get(), "the subsequent manual request is a new attempt, not a cached failure");
	}

	@Test
	void laterManualCheckOffersSameReleaseAgainButDoesNotDuplicateVisiblePrompt() throws Exception {
		var calls = new AtomicInteger();
		var ui = new TestFeedback();
		var routes = ui.routes("0.1.0", () -> {
			calls.incrementAndGet();
			return "0.1.1";
		});
		ui.whilePresenting = () -> {
			assertNull(manual(routes), "an event while the modal is already open must reuse it");
			assertTrue(ui.queue.isEmpty());
		};

		joinCheck(automatic(routes));
		ui.deliver();
		assertEquals(1, calls.get());

		joinCheck(manual(routes));
		ui.deliver();
		assertEquals(2, calls.get());
		assertEquals(List.of(NoticeKind.UPDATE_AVAILABLE, NoticeKind.UPDATE_AVAILABLE),
			ui.results.stream().map(UpdateNotice::kind).toList());
	}

	@Test
	void installedVersionUnknownStillOffersDetectedRelease() throws Exception {
		var ui = new TestFeedback();
		var routes = ui.routes(null, () -> "v0.1.1");

		joinCheck(manual(routes));
		ui.deliver();

		assertEquals(List.of(new UpdateNotice(NoticeKind.UPDATE_AVAILABLE, null, "v0.1.1")), ui.results);
	}

	@Test
	void storeBypassesBothChecksAndPreferenceOffOnlyDisablesStartup() throws Exception {
		var calls = new AtomicInteger();
		var ui = new TestFeedback();
		var routes = ui.routes("0.1.0", () -> {
			calls.incrementAndGet();
			return "0.1.1";
		});
		assertNull(routes.checkInBackground(true, () -> { throw new AssertionError("Store read preference"); },
			() -> { throw new AssertionError("Store probed HTTP"); }));
		assertNull(routes.checkNow(true, () -> { throw new AssertionError("Store probed HTTP"); }));
		assertNull(routes.checkInBackground(false, () -> false,
			() -> { throw new AssertionError("disabled startup probed HTTP"); }));
		assertEquals(1, ui.storePages.get());
		assertEquals(0, calls.get());
		assertTrue(ui.queue.isEmpty());

		joinCheck(manual(routes));
		ui.deliver();
		assertEquals(1, calls.get());
		assertEquals(List.of(NoticeKind.UPDATE_AVAILABLE), ui.results.stream().map(UpdateNotice::kind).toList());
	}

	@Test
	void missingTransportAndDevelopmentBuildOnlyGiveManualFeedback() {
		var ui = new TestFeedback();
		var release = ui.routes("0.1.0", () -> { throw new AssertionError("no network expected"); });
		assertNull(release.checkInBackground(false, () -> true, () -> false));
		assertTrue(ui.queue.isEmpty());
		assertNull(release.checkNow(false, () -> false));
		ui.deliver();

		var development = new CheckRoutes(() -> true, () -> false, () -> "0.1.0",
			() -> { throw new AssertionError("no network expected"); },
			ui.queue::add, ui.results::add, () -> {});
		assertNull(automatic(development));
		assertTrue(ui.queue.isEmpty());
		assertNull(manual(development));
		ui.deliver();
		assertEquals(List.of(NoticeKind.CHECK_FAILED, NoticeKind.DEVELOPMENT_BUILD),
			ui.results.stream().map(UpdateNotice::kind).toList());
	}

	private static final class TestFeedback {
		final Queue<Runnable> queue = new ConcurrentLinkedQueue<>();
		final List<UpdateNotice> results = new ArrayList<>();
		final AtomicInteger storePages = new AtomicInteger();
		Runnable whilePresenting = () -> {};

		CheckRoutes routes(String version, UpdateChecker.ReleaseQuery query) {
			return new CheckRoutes(() -> true, () -> true, () -> version, query, queue::add, notice -> {
				results.add(notice);
				whilePresenting.run();
			}, storePages::incrementAndGet);
		}

		void deliver() {
			Runnable next = queue.poll();
			assertNotNull(next, "expected a completed check queued for EDT delivery");
			next.run();
			assertTrue(queue.isEmpty(), "only one result may be queued for this flight");
		}
	}

	private static Thread automatic(CheckRoutes routes) {
		return routes.checkInBackground(false, () -> true, () -> true);
	}

	private static Thread manual(CheckRoutes routes) {
		return routes.checkNow(false, () -> true);
	}

	private static void joinCheck(Thread worker) throws InterruptedException {
		assertNotNull(worker, "a new check starts one worker");
		worker.join(6000);
		assertFalse(worker.isAlive(), "update check worker should have finished");
	}

	private void startResponse(int status, String body, long delayMillis) throws IOException {
		server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/release", exchange -> {
			try {
				// Fixed sleep kept: simulates a slow server response.
				if (delayMillis > 0) Thread.sleep(delayMillis);
				byte[] response = body.getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(status, response.length);
				try (var output = exchange.getResponseBody()) {
					output.write(response);
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		server.start();
	}

	private void startBinaryResponse(int status, byte[] body) throws IOException {
		server = HttpServer.create(new InetSocketAddress(0), 0);
		server.createContext("/installer", exchange -> {
			exchange.sendResponseHeaders(status, body.length);
			try (var output = exchange.getResponseBody()) {
				output.write(body);
			}
		});
		server.start();
	}

	private static String sha256(byte[] bytes) throws Exception {
		var digest = java.security.MessageDigest.getInstance("SHA-256");
		byte[] result = digest.digest(bytes);
		var hex = new StringBuilder(result.length * 2);
		for (byte value : result) hex.append(String.format(java.util.Locale.ROOT, "%02x", value));
		return hex.toString();
	}

	private URI endpoint(String path) throws Exception {
			return URI.create("http://localhost:" + server.getAddress().getPort() + path);
		}

	private static void awaitDeleted(Path path) throws InterruptedException {
		long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
		while (Files.exists(path) && System.nanoTime() < deadline)
			Thread.sleep(10);
		assertFalse(Files.exists(path), "the background cleanup must delete " + path.getFileName());
	}
}
