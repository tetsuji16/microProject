/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.ui.util;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationTargetException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

import com.microproject.collaboration.OperationLog;
import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.undo.DataFactoryUndoController;
import com.microproject.util.UiDispatch;
import com.microproject.util.UiDispatcher;

@Isolated
class MpoOperationDispatchEdtTest {
	private static class Importer extends MpoFileImporter {
		void replay(Project project, OperationLog.Operation operation) throws Exception {
			applyMergedOperationsOnEdt(project, List.of(operation), Set.of());
		}
	}

	@Test
	void realDependencyReplayUsesDesktopDispatcher() throws Exception {
		var field = UiDispatch.class.getDeclaredField("dispatcher");
		field.setAccessible(true);
		var previous = (UiDispatcher) field.get(null);
		var dispatchedOnEdt = new AtomicBoolean();
		var swing = new SwingUiDispatcher();
		UiDispatch.setDispatcher(new UiDispatcher() {
			@Override public void invokeLater(Runnable task) { swing.invokeLater(task); }
			@Override public boolean isDispatchThread() { return swing.isDispatchThread(); }
			@Override public void invokeAndWait(Runnable task) throws InterruptedException, InvocationTargetException {
				swing.invokeAndWait(() -> {
					dispatchedOnEdt.set(SwingUtilities.isEventDispatchThread());
					task.run();
				});
			}
		});
		try {
			var undo = new DataFactoryUndoController();
			var project = Project.createProject(ResourcePool.createRourcePool("replay", undo), undo);
			project.initialize(false, false);
			var first = (NormalTask) project.createLocalTaskNode(null).getImpl();
			var second = (NormalTask) project.createLocalTaskNode(null).getImpl();
			var operation = new OperationLog.Operation(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
				1L, Set.of(), "dependency.add", UUID.randomUUID().toString(),
				Map.of("predecessorLegacyUniqueId", first.getUniqueId(),
					"successorLegacyUniqueId", second.getUniqueId(),
					"dependencyType", DependencyType.Kind.FS.code(), "lag", 0L));
			new Importer().replay(project, operation);
			assertTrue(dispatchedOnEdt.get());
			assertNotNull(first.getSuccessorList().findRight(second));
		} finally {
			UiDispatch.setDispatcher(previous);
		}
	}
}
