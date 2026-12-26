/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

import com.microproject.exchange.MpoFileImporter;
import com.microproject.model.task.NormalTask;
import com.microproject.model.task.Project;
import com.microproject.model.resource.ResourcePool;
import com.microproject.undo.DataFactoryUndoController;

class DocumentGenerationTest {
	@Test
	void oldCompletionTokenIsRejectedAfterDocumentSwitch() {
		var generation = new DocumentGeneration();
		long oldToken = generation.current();
		assertTrue(generation.isCurrent(oldToken));
		generation.advance();
		assertFalse(generation.isCurrent(oldToken));
	}

	@Test
	void staleCompletionIsNotMutatedOnEdt() throws Exception {
		var generation = new DocumentGeneration();
		long token = generation.current();
		generation.advance();
		var invoked = new AtomicBoolean();
		generation.dispatchCompletion(token, () -> invoked.set(true));
		SwingUtilities.invokeAndWait(() -> { });
		assertFalse(invoked.get());
	}

	@Test
	void standaloneOpenAcceptsOnlyItsOwnSinglePublicationIncrement() throws Exception {
		var generation = new DocumentGeneration();
		Object original = new Object(), loaded = new Object(), other = new Object();
		AtomicReference<Object> owner = new AtomicReference<>(original);
		var invoked = new AtomicBoolean();
		SwingUtilities.invokeAndWait(() -> {
			long token = generation.current();
			generation.dispatchOpenCompletion(token, () -> owner.get() == loaded, () -> invoked.set(true));
			owner.set(loaded);
			generation.advance();
		});
		SwingUtilities.invokeAndWait(() -> { });
		assertTrue(invoked.get(), "the loaded document's single publication is not stale");

		invoked.set(false);
		SwingUtilities.invokeAndWait(() -> {
			long token = generation.current();
			generation.dispatchOpenCompletion(token, () -> owner.get() == loaded, () -> invoked.set(true));
			owner.set(other);
			generation.advance();
		});
		SwingUtilities.invokeAndWait(() -> { });
		assertFalse(invoked.get(), "a single unrelated switch must suppress completion");
	}

	@Test
	void standaloneOpenRejectsOtherSwitchThenPublicationAndAwayAndBack() throws Exception {
		for (boolean ownPublicationFirst : new boolean[]{false, true}) {
			var generation = new DocumentGeneration();
			Object original = new Object(), loaded = new Object(), other = new Object();
			AtomicReference<Object> owner = new AtomicReference<>(original);
			var invoked = new AtomicBoolean();
			SwingUtilities.invokeAndWait(() -> {
				long token = generation.current();
				generation.dispatchOpenCompletion(token, () -> owner.get() == loaded, () -> invoked.set(true));
				if (ownPublicationFirst) {
					owner.set(loaded);
					generation.advance();
				}
				owner.set(other);
				generation.advance();
				owner.set(loaded);
				generation.advance();
			});
			SwingUtilities.invokeAndWait(() -> { });
			assertFalse(invoked.get(), "identity alone must not resurrect stale completion");
		}
	}

	@Test
	void standaloneOpenWithNoOwnershipChangeDeliversTerminalCompletion() throws Exception {
		var generation = new DocumentGeneration();
		var invoked = new AtomicBoolean();
		SwingUtilities.invokeAndWait(() ->
			generation.dispatchOpenCompletion(generation.current(), () -> false, () -> invoked.set(true)));
		SwingUtilities.invokeAndWait(() -> { });
		assertTrue(invoked.get(), "background or failed load with unchanged owner still reaches terminal completion");
	}

	@Test
	void realFileSaveAndLoadCompletionsDiscardAnOlderDocumentGeneration() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		Project source = Project.createProject(ResourcePool.createRourcePool("generation-file", undo), undo);
		source.initialize(false, false);
		NormalTask task = source.createScriptedTask();
		task.setName("persisted generation fixture");
		source.recalculate();

		Path file = Files.createTempFile("microproject-generation-", ".mpo");
		try {
			ByteArrayOutputStream encoded = new ByteArrayOutputStream();
			assertTrue(new MpoFileImporter().saveProject(source, encoded), "real MPO save must succeed");
			Files.write(file, encoded.toByteArray());
			Project loaded;
			try (var input = Files.newInputStream(file)) {
				loaded = new MpoFileImporter().loadProject(input);
			}
			assertTrue(loaded.getTaskList().stream().anyMatch(candidate ->
				"persisted generation fixture".equals(candidate.getName())),
				"real MPO load must produce the persisted document");

			DocumentGeneration generations = new DocumentGeneration();
			AtomicReference<String> visibleDocument = new AtomicReference<>("current-document");
			long oldGeneration = generations.current();
			generations.dispatchCompletion(oldGeneration,
				() -> visibleDocument.set("stale-save-completion"));
			generations.advance();
		long currentGeneration = generations.current();
		generations.dispatchCompletion(currentGeneration,
				() -> {
					assertTrue(SwingUtilities.isEventDispatchThread(), "completion must run on EDT");
					visibleDocument.set(loaded.getName());
				});
			SwingUtilities.invokeAndWait(() -> { });

			assertTrue(visibleDocument.get().equals(loaded.getName()),
				"current real-file load completion must update the visible document");
			assertFalse("stale-save-completion".equals(visibleDocument.get()),
				"an older save completion must not overwrite the newer loaded document");
		} finally {
			Files.deleteIfExists(file);
		}
	}
}
