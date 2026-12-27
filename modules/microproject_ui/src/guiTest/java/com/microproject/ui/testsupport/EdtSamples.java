package com.microproject.ui.testsupport;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Samples what the event thread runs while a window is opened, so that a timeout names the work that
 * kept the window from showing instead of only saying that it did not show (#3600).
 */
public final class EdtSamples implements AutoCloseable {
	private static final int INTERVAL_MILLIS = 50;
	private static final int FRAMES = 40;
	private final List<StackTraceElement[]> samples = new ArrayList<>();
	private final Thread sampler;

	private EdtSamples(Thread edt) {
		sampler = new Thread(() -> {
			while (!Thread.currentThread().isInterrupted()) {
				StackTraceElement[] stack = edt.getStackTrace();
				synchronized (samples) { samples.add(stack); }
				try { Thread.sleep(INTERVAL_MILLIS); }
				catch (InterruptedException stopped) { return; }
			}
		}, "gui-test-edt-samples");
		sampler.setDaemon(true);
		sampler.start();
	}

	public static EdtSamples start() throws Exception {
		Thread[] edt = new Thread[1];
		java.awt.EventQueue.invokeAndWait(() -> edt[0] = Thread.currentThread());
		return new EdtSamples(edt[0]);
	}

	/** Runs of the same work in order, each with its share of the samples and its innermost frames. */
	public String summary() {
		Map<String, Integer> counts = new LinkedHashMap<>();
		int total;
		synchronized (samples) {
			total = samples.size();
			for (StackTraceElement[] stack : samples) {
				if (stack.length == 0 || isIdle(stack)) continue;
				counts.merge(Arrays.stream(stack).limit(FRAMES).map(EdtSamples::shortFrame)
					.collect(Collectors.joining(" <- ")), 1, Integer::sum);
			}
		}
		return "Event thread over " + total + " samples of " + INTERVAL_MILLIS + " ms:\n  " + counts.entrySet().stream()
			.sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(12)
			.map(entry -> entry.getValue() + "x " + entry.getKey()).collect(Collectors.joining("\n  "));
	}

	private static boolean isIdle(StackTraceElement[] stack) {
		return Arrays.stream(stack).limit(8).anyMatch(frame -> frame.getMethodName().equals("getNextEvent"));
	}

	private static String shortFrame(StackTraceElement frame) {
		return frame.getClassName().substring(frame.getClassName().lastIndexOf('.') + 1) + "." + frame.getMethodName()
			+ ":" + frame.getLineNumber();
	}

	@Override
	public void close() {
		sampler.interrupt();
	}
}
