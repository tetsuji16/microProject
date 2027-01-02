/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.testsupport;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.text.JTextComponent;

import com.microproject.job.Job;
import com.microproject.job.JobQueue;

/**
 * What the application was doing when a bounded GUI wait ended, for the failure message. Everything is read on the
 * calling thread, because the Swing thread may be the one that does not answer; the values are only diagnostic.
 */
public final class GuiTimeoutDiagnostics {
	private static final int STACK_LINES = 40;
	private static final int OTHER_STACK_LINES = 15;

	private GuiTimeoutDiagnostics() {
	}

	/** Jobs, windows with the text of each dialog, focus, recent warnings, the Swing thread and every other thread. */
	public static String describe(JobQueue jobs) {
		Map<Thread, StackTraceElement[]> threads = Thread.getAllStackTraces();
		return "\njobs: executing=" + (jobs == null ? "no queue" : jobs.hasExecutingJobs()) + " live="
			+ threads.keySet().stream().filter(Job.class::isInstance).map(Job.class::cast)
				.map(job -> job.getName() + "[" + job.getState() + " canceled=" + job.isCanceled()
					+ " failure=" + job.getFailureException() + "]").toList()
			+ "\nwindows: " + windows()
			+ "\nfocus owner: " + className(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner())
			+ "\nrecent warnings: " + recentWarnings()
			+ "\nSwing thread: " + threads.entrySet().stream().filter(entry -> isSwingThread(entry.getKey()))
				.map(entry -> stack(entry.getKey(), entry.getValue(), STACK_LINES)).collect(Collectors.joining())
			+ "\nother threads: " + threads.entrySet().stream().filter(entry -> !isSwingThread(entry.getKey()))
				.map(entry -> stack(entry.getKey(), entry.getValue(), isApplicationThread(entry) ? OTHER_STACK_LINES : 1))
				.collect(Collectors.joining());
	}

	/** Each showing window, its bounds and its state; a dialog also with the text it shows. */
	public static String windows() {
		return Arrays.stream(Window.getWindows()).filter(Window::isShowing).map(window -> {
			String title = window instanceof Frame frame ? frame.getTitle() : window instanceof Dialog dialog ? dialog.getTitle() : "";
			var text = new StringBuilder();
			if (window instanceof Dialog dialog) {
				text.append(dialog.isModal() ? " modal" : "").append(" text=\"");
				collectText(window, text);
				text.append('"');
			}
			return className(window) + "[" + title + " " + window.getBounds().x + "," + window.getBounds().y + " "
				+ window.getWidth() + "x" + window.getHeight() + (window.isActive() ? " active" : "")
				+ (window.isFocused() ? " focused" : "") + (window.isAlwaysOnTop() ? " onTop" : "") + text + "]";
		}).collect(Collectors.joining(", "));
	}

	private static void collectText(Component component, StringBuilder text) {
		String shown = component instanceof JLabel label ? label.getText()
			: component instanceof JTextComponent field ? field.getText()
			: component instanceof AbstractButton button ? button.getText() : null;
		if (shown != null && !shown.isBlank()) text.append(shown).append(" | ");
		if (component instanceof Container container)
			for (Component child : container.getComponents()) collectText(child, text);
	}

	/** A failed save logs its exception before its dialog opens, so the cause is in the message too. */
	private static List<String> recentWarnings() {
		List<Map<String, Object>> logged = GuiRunRecorder.current().events("log");
		return logged.subList(Math.max(0, logged.size() - 5), logged.size()).stream()
			.map(event -> event.get("t") + " ms " + event.get("message")
				+ (event.containsKey("exception") ? " " + event.get("exception") + ": " + event.get("exceptionMessage") : ""))
			.toList();
	}

	private static boolean isSwingThread(Thread thread) {
		return thread.getName().startsWith("AWT-EventQueue");
	}

	private static boolean isApplicationThread(Map.Entry<Thread, StackTraceElement[]> entry) {
		return entry.getKey() instanceof Job
			|| Arrays.stream(entry.getValue()).anyMatch(frame -> frame.getClassName().startsWith("com.microproject."));
	}

	private static String stack(Thread thread, StackTraceElement[] frames, int limit) {
		return "\n  " + thread.getName() + " " + thread.getState() + Arrays.stream(frames).limit(limit)
			.map(frame -> "\n    at " + frame).collect(Collectors.joining());
	}

	private static String className(Object value) {
		return value == null ? "none" : value.getClass().getName();
	}
}
