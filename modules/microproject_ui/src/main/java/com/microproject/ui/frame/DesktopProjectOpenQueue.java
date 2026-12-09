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

/** EDT-owned queue shared by launcher arguments, operating-system events and Open. */
final class DesktopProjectOpenQueue {
	@FunctionalInterface
	interface OpenRequest {
		/** True only when completion will run later, on the EDT. */
		boolean start(String path, boolean offerLegacyRepair, Runnable completion);
	}

	private record Request(String path, String queueKey, boolean offerLegacyRepair) { }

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
			if (pendingOrOpening.add(key))
				pending.addLast(new Request(path, key, offerLegacyRepair));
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
			opening = request;
			boolean awaitsCompletion = false;
			try {
				awaitsCompletion = open.start(request.path(), request.offerLegacyRepair(), () -> complete(request));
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
