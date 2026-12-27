/*******************************************************************************
 * MIT License
 *
 * Copyright (c) 2026 microProject
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 *******************************************************************************/
package com.microproject.ui.frame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Robot;
import java.awt.event.KeyEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.microproject.application.AutoRecoveryStore;
import com.microproject.ui.dialog.UsabilityStrings;
import com.microproject.ui.testsupport.GuiAcceptanceSupport;
import com.microproject.ui.testsupport.GuiRobot;
import com.microproject.ui.util.SwingUiDispatcher;
import com.microproject.util.UiDispatch;

/**
 * Two same-named documents from different folders: the offer names the origin, and only a
 * confirmed Discard removes only the confirmed candidate. Uses temporary storage only.
 */
class AutoRecoveryCandidateSelectionGuiAcceptanceTest {
	@TempDir Path temp;

	private static void collect(Container parent, List<JLabel> labels, List<JButton> buttons) {
		for (java.awt.Component item : parent.getComponents()) {
			if (item instanceof JLabel label && label.getText() != null) labels.add(label);
			if (item instanceof JButton button) buttons.add(button);
			if (item instanceof Container child) collect(child, labels, buttons);
		}
	}

	private static String text(JDialog dialog) {
		List<JLabel> labels = new ArrayList<>();
		collect(dialog, labels, new ArrayList<>());
		StringBuilder all = new StringBuilder();
		for (JLabel label : labels) all.append(label.getText()).append('\n');
		return all.toString();
	}

	private static JButton button(JDialog dialog, String label) {
		List<JButton> buttons = new ArrayList<>();
		collect(dialog, new ArrayList<>(), buttons);
		return buttons.stream().filter(b -> label.equals(b.getText())).findFirst().orElseThrow();
	}

	private static String sha256(Path file) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
	}

	/**
	 * Java can report the dialog as focused while Windows has another application, or none, in the foreground
	 * (#2950, #3534), and Escape then never reaches the dialog. Click its title bar, as a user would, and send
	 * the key only after Windows reports the dialog in front.
	 */
	private static void escapeWhenInFront(JDialog dialog, Robot robot, AtomicReference<Throwable> failure) {
		new Thread(() -> {
			try {
				GuiAcceptanceSupport.activateAndAwaitRenderedWindow(dialog, dialog.getContentPane(), robot, true,
					"discard confirmation");
				robot.keyPress(KeyEvent.VK_ESCAPE);
				robot.keyRelease(KeyEvent.VK_ESCAPE);
			} catch (Throwable problem) {
				failure.set(problem);
				SwingUtilities.invokeLater(dialog::dispose);
			}
		}, "escape-discard-confirmation").start();
	}

	/** Runs one startup offer; the script sees each dialog and answers it on the EDT. */
	private static void runOffer(AutoRecoveryStore store, Path workspace, Consumer<JDialog> script) throws Exception {
		CountDownLatch finished = new CountDownLatch(1);
		UiDispatch.setDispatcher(new SwingUiDispatcher());
		java.awt.event.AWTEventListener listener = event -> {
			if (event.getID() == java.awt.event.WindowEvent.WINDOW_OPENED
					&& event.getSource() instanceof JDialog dialog && dialog.isShowing()) script.accept(dialog);
		};
		SwingUtilities.invokeAndWait(() -> {
			java.awt.Toolkit.getDefaultToolkit().addAWTEventListener(listener, java.awt.AWTEvent.WINDOW_EVENT_MASK);
			var manager = new GraphicManager(new javax.swing.JPanel(), workspace, store,
				new AutoRecoveryGuiAcceptanceTest.MemoryPreferences());
			manager.offerRecoveryAtStartup(recovered -> { if (SwingUtilities.isEventDispatchThread()) finished.countDown(); });
		});
		try {
			assertTrue(finished.await(40, TimeUnit.SECONDS), "startup offer did not complete");
		} finally {
			SwingUtilities.invokeAndWait(() -> java.awt.Toolkit.getDefaultToolkit().removeAWTEventListener(listener));
		}
	}

	@Test
	void sameNamedCandidatesAreDistinguishedAndOnlyTheConfirmedOneIsDiscarded() throws Exception {
		Assumptions.assumeFalse(GraphicsEnvironment.isHeadless());
		Path folderA = Files.createDirectories(temp.resolve("alpha"));
		Path folderB = Files.createDirectories(temp.resolve("beta"));
		Path originalA = Files.writeString(folderA.resolve("Plan.mpo"), "original A");
		Path originalB = Files.writeString(folderB.resolve("Plan.mpo"), "original B");
		String hashA = sha256(originalA), hashB = sha256(originalB);
		AutoRecoveryStore store = new AutoRecoveryStore(temp.resolve("snapshots"));
		Path snapshotA = store.newSnapshotPath(1L, true);
		Path snapshotB = store.newSnapshotPath(2L, true);
		Files.writeString(snapshotA, "snapshot A");
		Files.writeString(snapshotB, "snapshot B");
		store.recordCompletedSnapshot(1L, "Plan", originalA.toString(), Instant.now(), snapshotA);
		store.recordCompletedSnapshot(2L, "Plan", originalB.toString(), Instant.now(), snapshotB);

		String snapshotHashA = sha256(snapshotA), snapshotHashB = sha256(snapshotB);
		Robot robot = new GuiRobot();
		String title = UsabilityStrings.text("recovery.title");
		String discardTitle = UsabilityStrings.text("recovery.discard.title");
		String discard = UsabilityStrings.text("recovery.discard");

		// Run 1: cancel the confirmation by button, physical Esc, and window close in turn.
		List<String> seen = new ArrayList<>();
		int[] step = {0};
		AtomicReference<Throwable> escapeFailure = new AtomicReference<>();
		runOffer(store, temp.resolve("ws1"), dialog -> {
			String shown = text(dialog);
			if (title.equals(dialog.getTitle())) {
				seen.add(shown);
				assertTrue(shown.contains("Plan.mpo") && (shown.contains(folderA.toString()) || shown.contains(folderB.toString())), shown);
				assertFalse(shown.contains(temp.resolve("snapshots").toString()), "snapshot folder shown as origin");
				step[0]++;
				if (step[0] <= 3) button(dialog, discard).doClick();
				else dialog.dispatchEvent(new java.awt.event.WindowEvent(dialog, java.awt.event.WindowEvent.WINDOW_CLOSING));
			} else if (discardTitle.equals(dialog.getTitle())) {
				assertTrue(shown.contains("Plan.mpo"), shown);
				assertEquals(UsabilityStrings.text("recovery.discard.cancel"), dialog.getRootPane().getDefaultButton().getText());
				if (step[0] == 1) button(dialog, UsabilityStrings.text("recovery.discard.cancel")).doClick();
				else if (step[0] == 2) escapeWhenInFront(dialog, robot, escapeFailure);
				else dialog.dispatchEvent(new java.awt.event.WindowEvent(dialog, java.awt.event.WindowEvent.WINDOW_CLOSING));
			}
		});
		assertNull(escapeFailure.get(), () -> "Escape could not be delivered: " + escapeFailure.get());
		assertEquals(4, seen.size());
		assertEquals(1L, seen.stream().distinct().count(), "cancel must return to the same recovery offer");
		assertEquals(2, store.listRecoverable().size(), "cancel, close and Esc must not discard anything");

		assertEquals(snapshotHashA, sha256(snapshotA));
		assertEquals(snapshotHashB, sha256(snapshotB));
		assertEquals(hashA, sha256(originalA));
		assertEquals(hashB, sha256(originalB));

		// Run 2: confirm Discard on the first shown candidate only; close the following offer.
		String[] discardedFolder = new String[1];
		boolean[] confirmed = new boolean[1];
		runOffer(store, temp.resolve("ws2"), dialog -> {
			String shown = text(dialog);
			if (title.equals(dialog.getTitle())) {
				if (!confirmed[0]) {
					discardedFolder[0] = shown.contains(folderA.toString()) ? folderA.toString() : folderB.toString();
					button(dialog, discard).doClick();
				} else dialog.dispatchEvent(new java.awt.event.WindowEvent(dialog, java.awt.event.WindowEvent.WINDOW_CLOSING));
			} else if (discardTitle.equals(dialog.getTitle())) {
				assertTrue(shown.contains(discardedFolder[0]), shown);
				confirmed[0] = true;
				button(dialog, discard).doClick();
			}
		});
		assertTrue(confirmed[0]);
		List<AutoRecoveryStore.Entry> left = store.listRecoverable();
		assertEquals(1, left.size());
		String keptFolder = discardedFolder[0].equals(folderA.toString()) ? folderB.toString() : folderA.toString();
		assertEquals(keptFolder, left.getFirst().originalDocumentFolder());
		boolean keptA = keptFolder.equals(folderA.toString());
		assertEquals(keptA ? snapshotA : snapshotB, left.getFirst().snapshot());
		assertEquals(keptA ? snapshotHashA : snapshotHashB, sha256(left.getFirst().snapshot()));
		assertEquals(hashA, sha256(originalA));
		assertEquals(hashB, sha256(originalB));
	}
}
