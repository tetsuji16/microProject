/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.diagnostics;

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.ActionEvent;
import java.awt.EventQueue;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.List;

import javax.swing.AbstractAction;
import javax.swing.Action;

import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class UiButtonDiagnosticsTest {
	@AfterEach
	void clearDebugProperty() {
		System.clearProperty("microproject.ui.debug");
	}

	@Test
	void viewProjectionDetectsRenderedRowOrderAndSortStateChanges() {
		UiButtonDiagnostics.ViewProjection before = new UiButtonDiagnostics.ViewProjection(
			java.util.List.of("Resource#1:level=0:summary=false", "Resource#2:level=0:summary=false"),
			"ascending-name");
		UiButtonDiagnostics.ViewProjection unchanged = new UiButtonDiagnostics.ViewProjection(
			java.util.List.of("Resource#1:level=0:summary=false", "Resource#2:level=0:summary=false"),
			"ascending-name");
		UiButtonDiagnostics.ViewProjection reordered = new UiButtonDiagnostics.ViewProjection(
			java.util.List.of("Resource#2:level=0:summary=false", "Resource#1:level=0:summary=false"),
			"descending-name");

		assertEquals(before, unchanged, "identical visible projections should compare unchanged");
		assertEquals(before.hashCode(), unchanged.hashCode());
		assertFalse(before.equals(reordered), "row order and sort state are observable view changes");
	}

	@Test
	void leavesActionsUntouchedOutsideDebugMode() {
		Action delegate = new AbstractAction() {
			@Override public void actionPerformed(ActionEvent event) { }
		};

		assertSame(delegate, UiButtonDiagnostics.wrapAction("TestButton", delegate));
	}

	@Test
	void delegatesSuccessfulAndFailingButtonActionsInDebugMode() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = new Handler() {
			@Override public void publish(LogRecord record) { messages.append(record.getMessage()).append('\n'); }
			@Override public void flush() { }
			@Override public void close() { }
		};
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			AtomicBoolean invoked = new AtomicBoolean();
			Action successful = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) { invoked.set(true); }
			};

			Action traced = UiButtonDiagnostics.wrapAction("TestButton", successful);
			assertNotSame(successful, traced);
			traced.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "TestButton"));
			EventQueue.invokeAndWait(() -> { });
			assertTrue(invoked.get());

			Action failing = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) { throw new IllegalStateException("expected"); }
			};
			assertThrows(IllegalStateException.class, () -> UiButtonDiagnostics.wrapAction("FailingButton", failing)
				.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "FailingButton")));
			assertTrue(messages.toString().contains("UI_BUTTON action-start id=TestButton"));
			assertTrue(messages.toString().contains("command=TestButton"));
			assertTrue(messages.toString().contains("stateChanged=false"));
			assertTrue(messages.toString().contains("UI_COMMAND id=TestButton"));
			assertTrue(messages.toString().contains("modelBefore="));
			assertTrue(messages.toString().contains("viewAfter="));
			assertTrue(messages.toString().contains("modelChanged=false"));
			assertTrue(messages.toString().contains("viewChanged=false"));
			assertTrue(messages.toString().contains("undoChanged=false"));
			assertTrue(messages.toString().contains("UI_COMMAND_FAILURE id=TestButton reason=no-observable-state-change"));
			assertTrue(messages.toString().contains("UI_BUTTON_FAILURE id=FailingButton"));
		} finally {
			logger.removeHandler(handler);
		}
	}

	@Test
	void doesNotDelegateWhenThePhysicalSourceIsDisabled() {
		System.setProperty("microproject.ui.debug", "true");
		AtomicBoolean invoked = new AtomicBoolean();
		Action delegate = new AbstractAction() {
			@Override public void actionPerformed(ActionEvent event) { invoked.set(true); }
		};
		javax.swing.JButton button = new javax.swing.JButton();
		button.setEnabled(false);
		UiButtonDiagnostics.wrapAction("DisabledButton", delegate)
			.actionPerformed(new ActionEvent(button, ActionEvent.ACTION_PERFORMED, "DisabledButton"));
		assertFalse(invoked.get());
	}

	@Test
	void mirrorsDelegateEnablementChanges() {
		System.setProperty("microproject.ui.debug", "true");
		AbstractAction delegate = new AbstractAction() {
			@Override public void actionPerformed(ActionEvent event) { }
		};
		Action traced = UiButtonDiagnostics.wrapAction("ChangingButton", delegate);
		assertTrue(traced.isEnabled());
		delegate.setEnabled(false);
		assertFalse(traced.isEnabled());
		delegate.setEnabled(true);
		assertTrue(traced.isEnabled());
	}

	@Test
	void observesStateChangedByTheDelegateOnTheNextEdtTurn() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = new Handler() {
			@Override public void publish(LogRecord record) { messages.append(record.getMessage()).append('\n'); }
			@Override public void flush() { }
			@Override public void close() { }
		};
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			javax.swing.JButton button = new javax.swing.JButton();
			Action delegate = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) {
					EventQueue.invokeLater(() -> button.setSelected(true));
				}
			};
			Action traced = UiButtonDiagnostics.wrapAction("DeferredButton", delegate);
			traced.actionPerformed(new ActionEvent(button, ActionEvent.ACTION_PERFORMED, "DeferredButton"));
			EventQueue.invokeAndWait(() -> { });
			assertTrue(messages.toString().contains("UI_BUTTON action-complete id=DeferredButton"));
			assertTrue(messages.toString().contains("stateChanged=true"), messages.toString());
			assertTrue(messages.toString().contains("UI_COMMAND_RESULT id=DeferredButton"), messages.toString());
			assertFalse(messages.toString().contains("UI_COMMAND_FAILURE id=DeferredButton"), messages.toString());
		} finally {
			logger.removeHandler(handler);
		}
	}

	@Test
	void explicitNoChangeOutcomeIsNotReportedAsAHiddenNoOp() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = capture(messages);
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			Action noChange = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) {
					putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY,
						RibbonCommandResult.noChange("NoChangeButton"));
				}
			};
			UiButtonDiagnostics.wrapAction("NoChangeButton", noChange)
				.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "NoChangeButton"));
			EventQueue.invokeAndWait(() -> { });
			assertTrue(messages.toString().contains("UI_COMMAND_RESULT id=NoChangeButton reason=command-no-change"));
			assertFalse(messages.toString().contains("UI_COMMAND_FAILURE id=NoChangeButton"), messages.toString());
		} finally {
			logger.removeHandler(handler);
		}
	}

	@Test
	void modalCloseDoesNotMaskFailureOrUnobservedMutation() {
		assertEquals("dialog-closed", UiButtonDiagnostics.noChangeDiagnosticReason(null, true, List.of("closed")));
		assertEquals("dialog-closed", UiButtonDiagnostics.noChangeDiagnosticReason(
			RibbonCommandResult.dispatched("Test"), true, List.of("cancelled", "closed")));
		assertEquals("dialog-cancelled", UiButtonDiagnostics.noChangeDiagnosticReason(null, true, List.of("cancelled")));
		assertEquals(null, UiButtonDiagnostics.noChangeDiagnosticReason(null, false, List.of("closed")));
		assertEquals(null, UiButtonDiagnostics.noChangeDiagnosticReason(null, true, List.of("accepted")));
		for (var result : List.of(RibbonCommandResult.changed("Test"),
				RibbonCommandResult.rejected("Test", "invalid"),
				RibbonCommandResult.failed("Test", new IllegalStateException()))) {
			for (String outcome : List.of("closed", "cancelled"))
				assertEquals(null, UiButtonDiagnostics.noChangeDiagnosticReason(result, true, List.of(outcome)));
		}
	}

	@Test
	void intentionalModalCancelTakesPrecedenceOverGenericNoChangeClassification() {
		RibbonCommandResult cancelled = new RibbonCommandResult("UpdateTasks",
			RibbonCommandResult.Status.NO_CHANGE, "dialog-cancelled");
		assertEquals("dialog-cancelled", UiButtonDiagnostics.noChangeDiagnosticReason(cancelled,
		false, List.of()));
		assertEquals("command-no-change", UiButtonDiagnostics.noChangeDiagnosticReason(
			RibbonCommandResult.noChange("UpdateTasks"), true, List.of()));
	}

	@Test
	void explicitFailureOutcomeRemainsADiagnosticFailureWithoutVisibleStateChange() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = capture(messages);
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			Action failed = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) {
					putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY,
						RibbonCommandResult.failed("FailedOutcomeButton", new IllegalStateException("injected")));
				}
			};
			UiButtonDiagnostics.wrapAction("FailedOutcomeButton", failed)
				.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "FailedOutcomeButton"));
			EventQueue.invokeAndWait(() -> { });
			assertTrue(messages.toString().contains(
				"UI_COMMAND_FAILURE id=FailedOutcomeButton reason=command-failed"), messages.toString());
			assertFalse(messages.toString().contains(
				"reason=no-observable-state-change activeView="), messages.toString());
		} finally {
			logger.removeHandler(handler);
		}
	}

	@Test
	void staleNoChangeOutcomeDoesNotHideAnUnreportedNoOp() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = capture(messages);
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			AbstractAction noOp = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) { }
			};
			RibbonCommandResult stale = RibbonCommandResult.noChange("StaleOutcomeButton");
			noOp.putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY, stale);
			UiButtonDiagnostics.wrapAction("StaleOutcomeButton", noOp)
				.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "StaleOutcomeButton"));
			EventQueue.invokeAndWait(() -> { });
			assertTrue(messages.toString().contains(
				"UI_COMMAND_FAILURE id=StaleOutcomeButton reason=no-observable-state-change"), messages.toString());
			assertFalse(messages.toString().contains(
				"UI_COMMAND_RESULT id=StaleOutcomeButton reason=command-no-change"), messages.toString());
		} finally {
			logger.removeHandler(handler);
		}
	}

	/** #3581: the ribbon button and the command it runs have different IDs, so the result carries the ID of the command. */
	@Test
	void theResultOfACommandCountsForTheButtonThatRanIt() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = capture(messages);
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			String command = CommandId.UPDATE_PROJECT.actionId();
			List<RibbonCommandResult> results = List.of(
				new RibbonCommandResult(command, RibbonCommandResult.Status.NO_CHANGE, "dialog-cancelled"),
				RibbonCommandResult.rejected(command, "document-read-only"));
			for (RibbonCommandResult result : results) {
				Action action = new AbstractAction() {
					@Override public void actionPerformed(ActionEvent event) {
						putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY, RibbonCommandResult.dispatched(command));
						putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY, result);
					}
				};
				UiButtonDiagnostics.wrapAction("RibbonUpdateProject", action)
					.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "RibbonUpdateProject"));
				EventQueue.invokeAndWait(() -> { });
			}
			assertTrue(messages.toString().contains(
				"UI_COMMAND_RESULT id=RibbonUpdateProject reason=dialog-cancelled"), messages.toString());
			assertTrue(messages.toString().contains(
				"UI_COMMAND_FAILURE id=RibbonUpdateProject reason=command-rejected commandReason=document-read-only"), messages.toString());
			assertFalse(messages.toString().contains("reason=no-observable-state-change"), messages.toString());
		} finally {
			logger.removeHandler(handler);
		}
	}

	/** #3581: setting the task mode changes the button only, when the document was already changed before. */
	@Test
	void aChangeThatOnlyTheToggleShowsIsAnObservedChange() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = capture(messages);
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			javax.swing.JToggleButton button = new javax.swing.JToggleButton();
			Action manual = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) {
					button.setSelected(true);
					putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY,
						RibbonCommandResult.changed(CommandId.TASK_MODE_MANUAL.actionId()));
				}
			};
			UiButtonDiagnostics.wrapAction("RibbonTaskModeManual", manual)
				.actionPerformed(new ActionEvent(button, ActionEvent.ACTION_PERFORMED, "RibbonTaskModeManual"));
			EventQueue.invokeAndWait(() -> { });
			assertTrue(messages.toString().contains(
				"UI_COMMAND_RESULT id=RibbonTaskModeManual reason=observable-state-change"), messages.toString());
			assertFalse(messages.toString().contains("UI_COMMAND_FAILURE"), messages.toString());
		} finally {
			logger.removeHandler(handler);
		}
	}

	@Test
	void capturesEachCanonicalOutcomeBeforeTheNextInvocationRuns() throws Exception {
		System.setProperty("microproject.ui.debug", "true");
		Logger logger = Logger.getLogger(UiButtonDiagnostics.class.getName());
		StringBuilder messages = new StringBuilder();
		Handler handler = capture(messages);
		logger.addHandler(handler);
		logger.setLevel(Level.FINE);
		try {
			AtomicBoolean firstInvocation = new AtomicBoolean(true);
			Action sequential = new AbstractAction() {
				@Override public void actionPerformed(ActionEvent event) {
					RibbonCommandResult outcome = firstInvocation.getAndSet(false)
						? RibbonCommandResult.noChange("SequentialOutcomeButton")
						: RibbonCommandResult.failed("SequentialOutcomeButton", new IllegalStateException("second"));
					putValue(RibbonCommandResult.RESULT_ACTION_PROPERTY, outcome);
				}
			};
			Action traced = UiButtonDiagnostics.wrapAction("SequentialOutcomeButton", sequential);
			EventQueue.invokeAndWait(() -> {
				traced.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "SequentialOutcomeButton"));
				traced.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "SequentialOutcomeButton"));
			});
			EventQueue.invokeAndWait(() -> { });
			assertTrue(messages.toString().contains(
				"UI_COMMAND_RESULT id=SequentialOutcomeButton reason=command-no-change"), messages.toString());
			assertTrue(messages.toString().contains(
				"UI_COMMAND_FAILURE id=SequentialOutcomeButton reason=command-failed"), messages.toString());
		} finally {
			logger.removeHandler(handler);
		}
	}

	private static Handler capture(StringBuilder messages) {
		return new Handler() {
			@Override public void publish(LogRecord record) { messages.append(record.getMessage()).append('\n'); }
			@Override public void flush() { }
			@Override public void close() { }
		};
	}
}
