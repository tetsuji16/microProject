/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.ActionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.EnumMap;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import javax.swing.JPanel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.microproject.ribbon.CommandId;
import com.microproject.ribbon.RibbonCommandResult;

import sun.misc.Unsafe;

/** Contract matrix proving presentation routes converge on one frame route. */
class CommandRouteMatrixTest {
	/** A manager that stays registered hands its unfinished frame to the tests that run later in this JVM. */
	@AfterEach
	void forgetTheManagers() {
		GraphicManagerRegistry registry = GraphicManagerRegistry.getInstance();
		registry.snapshot().forEach(registry::remove);
	}

	@Test
	void commandResultDiagnosticsIncludeSelectionAndActiveView() throws Exception {
		Logger logger = Logger.getLogger(GraphicManager.class.getName());
		Level originalLevel = logger.getLevel();
		StringBuilder messages = new StringBuilder();
		Handler capture = new Handler() {
			@Override public void publish(LogRecord record) { messages.append(record.getMessage()).append('\n'); }
			@Override public void flush() { }
			@Override public void close() { }
		};
		logger.addHandler(capture);
		logger.setLevel(Level.FINE);
		try {
			GraphicManager manager = new GraphicManager(new JPanel());
			Method record = GraphicManager.class.getDeclaredMethod("recordRibbonCommandResult", RibbonCommandResult.class);
			record.setAccessible(true);
			record.invoke(manager, RibbonCommandResult.changed("HideSelectedTasks", List.of(42L))
				.withSelectedTaskIds(List.of(7L)).withActiveView("task"));
			assertTrue(messages.toString().contains("selectedTaskIds=[7] affectedTaskIds=[42] activeView=task"));
		} finally {
			logger.removeHandler(capture);
			logger.setLevel(originalLevel);
		}
	}

	@Test
	void everyCommandIdUsesTheSameCanonicalDocumentRoute() throws Exception {
		List<CommandId> routed = new ArrayList<>();
		Map<CommandId, Integer> invocations = new EnumMap<>(CommandId.class);
		TestFrame testFrame = allocate(TestFrame.class);
		testFrame.routed = routed;
		testFrame.invocations = invocations;
		GraphicManager manager = new GraphicManager(new JPanel()) {
			@Override public boolean isDocumentActive() { return true; }
			@Override public DocumentFrame getCurrentFrame() { return testFrame; }
		};
		Method dispatch = GraphicManager.class.getDeclaredMethod("dispatchTaskCommand", CommandId.class);
		dispatch.setAccessible(true);

		for (CommandId command : CommandId.values()) {
			RibbonCommandResult outcome = (RibbonCommandResult) dispatch.invoke(manager, command);
			assertEquals(command.actionId(), outcome.commandId());
			assertEquals(RibbonCommandResult.Status.CHANGED, outcome.status());
			assertEquals(List.of(7L), outcome.selectedTaskIds());
			assertEquals(List.of(42L), outcome.affectedTaskIds());
			assertEquals("task", outcome.activeViewId());
			assertSame(command, routed.removeFirst());
		}
		assertEquals(List.of(), routed);
		for (CommandId command : CommandId.values())
			assertEquals(1, invocations.get(command), "each CommandId must execute exactly once");
	}

	@Test
	void semanticSelectedTaskIdsSurviveWhenTheyDifferFromPreRouteSelection() throws Exception {
		TestFrame testFrame = frameWithResult(RibbonCommandResult.changed("Indent", List.of(42L))
			.withSelectedTaskIds(List.of(99L)).withActiveView("task"));
		RibbonCommandResult outcome = dispatch(testFrame, CommandId.INDENT);

		assertEquals(RibbonCommandResult.Status.CHANGED, outcome.status());
		assertEquals(List.of(99L), outcome.selectedTaskIds());
		assertEquals(List.of(42L), outcome.affectedTaskIds());
		assertEquals("task", outcome.activeViewId());
	}

	@Test
	void legacyDispatchedResultFallsBackToPreRouteSelection() throws Exception {
		TestFrame testFrame = frameWithResult(new RibbonCommandResult("Indent",
			RibbonCommandResult.Status.DISPATCHED, "", List.of(42L), "task"));
		RibbonCommandResult outcome = dispatch(testFrame, CommandId.INDENT);

		assertEquals(RibbonCommandResult.Status.DISPATCHED, outcome.status());
		assertEquals(List.of(7L), outcome.selectedTaskIds());
		assertEquals(List.of(42L), outcome.affectedTaskIds());
		assertEquals("task", outcome.activeViewId());
	}

	@Test
	void legacyActionIdsResolveToOneStableCommandIdentity() {
		for (CommandId command : CommandId.values())
			assertEquals(command, CommandId.fromActionId(command.actionId()));
	}

	private static <T> T allocate(Class<T> type) throws Exception {
		Field field = Unsafe.class.getDeclaredField("theUnsafe");
		field.setAccessible(true);
		return type.cast(((Unsafe) field.get(null)).allocateInstance(type));
	}

	private static TestFrame frameWithResult(RibbonCommandResult result) throws Exception {
		TestFrame testFrame = allocate(TestFrame.class);
		testFrame.routed = new ArrayList<>();
		testFrame.invocations = new EnumMap<>(CommandId.class);
		testFrame.routeResult = result;
		return testFrame;
	}

	private static RibbonCommandResult dispatch(TestFrame testFrame, CommandId command) throws Exception {
		GraphicManager manager = new GraphicManager(new JPanel()) {
			@Override public boolean isDocumentActive() { return true; }
			@Override public DocumentFrame getCurrentFrame() { return testFrame; }
		};
		Method dispatch = GraphicManager.class.getDeclaredMethod("dispatchTaskCommand", CommandId.class);
		dispatch.setAccessible(true);
		return (RibbonCommandResult) dispatch.invoke(manager, command);
	}

	private static final class TestFrame extends DocumentFrame {
		private List<CommandId> routed;
		private Map<CommandId, Integer> invocations;
		private RibbonCommandResult routeResult;

		private TestFrame() {
			super(null, null, "test");
			throw new UnsupportedOperationException();
		}

		@Override public RibbonCommandResult routeTaskCommand(CommandId command) {
			routed.add(command);
			invocations.merge(command, 1, Integer::sum);
			return routeResult == null
				? RibbonCommandResult.changed(command.actionId(), List.of(42L)).withSelectedTaskIds(List.of(7L))
					.withActiveView("task")
				: routeResult;
		}

		@Override List<Long> getSelectedTaskIds() { return List.of(7L); }
	}
}
