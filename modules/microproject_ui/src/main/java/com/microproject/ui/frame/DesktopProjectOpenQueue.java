/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;
import java.util.function.Supplier;

import javax.swing.SwingUtilities;

/** EDT-owned queue shared by launcher arguments, operating-system events and Open. */
final class DesktopProjectOpenQueue {
	@FunctionalInterface
	interface OpenRequest {
		OpenPlan prepare(String path, boolean offerLegacyRepair);
	}

	/** Capture the selected file once. Only a close publication for that file parks the request. */
	record OpenPlan(Supplier<CompletionStage<Void>> pendingPublication, Predicate<Runnable> start) { }

	private record Request(String path, String queueKey, boolean offerLegacyRepair, OpenPlan plan) { }

	private final OpenRequest open;
	private final Deque<Request> pending = new ArrayDeque<>();
	private final Set<String> pendingOrOpening = new HashSet<>();
	private Request opening;
	private boolean ready;
	private boolean closed;
	private boolean received;

	DesktopProjectOpenQueue(OpenRequest open) {
		this.open = open;
	}

	void submit(Collection<String> paths, boolean offerLegacyRepair) {
		if (closed) return;
		for (String path : paths) {
			if (path == null || path.isBlank()) continue;
			received = true;
			String key = queueKey(path);
			if (!pendingOrOpening.add(key)) continue;
			try {
				// Fix the selected file when the request is accepted (#2477). A link retargeted
				// while this request waits is then refused by the load's identity check.
				pending.addLast(new Request(path, key, offerLegacyRepair, open.prepare(path, offerLegacyRepair)));
			} catch (RuntimeException | Error failure) {
				pendingOrOpening.remove(key);
				throw failure;
			}
		}
		drain();
	}

	boolean hasReceivedPaths() {
		return received;
	}

	void ready() {
		ready = true;
		drain();
	}

	void close() {
		closed = true;
		pending.clear();
		pendingOrOpening.clear();
		opening = null;
	}

	private void drain() {
		if (!ready || closed || opening != null) return;
		while (!pending.isEmpty()) {
			Request request = pending.removeFirst();
			try {
				CompletionStage<Void> publication = request.plan().pendingPublication().get();
				if (publication != null) {
					// Keep its duplicate key reserved, but do not occupy the single import slot.
					publication.whenComplete((ignored, failure) -> SwingUtilities.invokeLater(() -> {
						if (closed) return;
						pending.addLast(request);
						drain(); // A newer publication for the same path may already exist.
					}));
					continue;
				}
			} catch (RuntimeException | Error failure) {
				pendingOrOpening.remove(request.queueKey());
				throw failure;
			}
			opening = request;
			boolean awaitsCompletion = false;
			try {
				awaitsCompletion = request.plan().start().test(() -> complete(request));
			} finally {
				if (!awaitsCompletion) clearOpening(request);
			}
			if (awaitsCompletion) return;
		}
	}

	private void complete(Request request) {
		if (opening != request) return;
		clearOpening(request);
		drain();
	}

	private void clearOpening(Request request) {
		pendingOrOpening.remove(request.queueKey());
		opening = null;
	}

	/** Coalesces lexical duplicates without probing the filesystem on the EDT. The real
	 *  document-open route still checks physical identity before starting a load. */
	private static String queueKey(String path) {
		try {
			Path absolute = Path.of(path).toAbsolutePath();
			for (Path component : absolute) {
				// A symlink/junction followed by '..' can refer to a different document
				// than the lexical parent. Preserve the request for the real open path.
				if ("..".equals(component.toString())) return absolute.toString();
			}
			return absolute.normalize().toString();
		} catch (InvalidPathException invalidPath) {
			return path;
		}
	}
}
