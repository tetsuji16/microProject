/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class DesktopProjectOpenQueueContractTest {
	@Test
	void failedPublicationDoesNotDropOrDuplicateTheParkedChooserRequest() throws Exception {
		var publication = new CompletableFuture<Void>();
		var launches = new ArrayList<String>();
		var capture = new ArrayList<String>();
		var finish = new AtomicReference<Runnable>();
		var queue = new DesktopProjectOpenQueue((path, repairAllowed) -> {
			capture.add(path + ":" + repairAllowed);
			return new DesktopProjectOpenQueue.OpenPlan(
				() -> path.equals("selected.mpo") && !publication.isDone() ? publication : null,
				completion -> {
					assertTrue(SwingUtilities.isEventDispatchThread());
					launches.add(path + ":" + repairAllowed);
					finish.set(completion);
					return true;
				});
		});

		try {
			SwingUtilities.invokeAndWait(() -> {
				queue.ready();
				queue.submit(List.of("selected.mpo"), true);
				queue.submit(List.of("./selected.mpo", "independent.mpo"), false);
				assertEquals(List.of("independent.mpo:false"), launches);
			});
			// Save publication may fail on a worker while an unrelated import is in flight.
			publication.completeExceptionally(new IOException("save was not published"));
			SwingUtilities.invokeAndWait(() -> {
				queue.submit(List.of("./selected.mpo"), false);
				assertEquals(List.of("independent.mpo:false"), launches,
					"resuming the parked request must not steal the active import slot");
				finish.getAndSet(null).run();
				assertEquals(List.of("independent.mpo:false", "selected.mpo:true"), launches);
				finish.getAndSet(null).run();
				assertEquals(List.of("selected.mpo:true", "independent.mpo:false"), capture,
					"resumption must keep the chooser's original plan and suppress duplicates");
				assertEquals(2, launches.size());
			});
		} finally {
			SwingUtilities.invokeAndWait(queue::close);
		}
	}
}
