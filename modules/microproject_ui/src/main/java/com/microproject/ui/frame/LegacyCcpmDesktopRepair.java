// Copyright (c) 2026 microProject
// SPDX-License-Identifier: MIT
package com.microproject.ui.frame;

import java.awt.GraphicsEnvironment;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.text.MessageFormat;
import java.util.ResourceBundle;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.swing.JOptionPane;
import javax.swing.SwingWorker;

import com.microproject.application.LegacySampleWorkflow;
import com.microproject.application.LegacySampleWorkflow.Inspection;
import com.microproject.application.LegacySampleWorkflow.Repairable;
import com.microproject.port.LegacySampleProvider.Snapshot;
import com.microproject.job.Job;
import com.microproject.job.JobRunnable;
import com.microproject.session.FileHelper;
import com.microproject.session.SessionFactory;
import com.microproject.ui.util.PopupDialogSupport;
import com.microproject.util.Alert;
import com.microproject.util.OpenProjectFileIdentity;

/** Optional inspection or staged repair for the explicit File/Open chooser only. */
final class LegacyCcpmDesktopRepair {
	private static final Logger LOG = Logger.getLogger(LegacyCcpmDesktopRepair.class.getName());
	private LegacyCcpmDesktopRepair() { }

	record Target(String path, OpenProjectFileIdentity identity) { }

	/** Returns true only if the explicit chooser entry was admitted for inspection. */
	static boolean offer(GraphicManager manager, Target original, Consumer<Target> completion) {
		if (original.identity() == null || !FileHelper.isMpoFile(original.path())
				|| GraphicsEnvironment.isHeadless() || !Alert.allowPopups())
			return false;
		new SwingWorker<Inspection, Void>() {
			@Override protected Inspection doInBackground() throws Exception {
				return LegacySampleWorkflow.inspect(original.identity().path());
			}
			@Override protected void done() {
				if (!canPresent(manager)) return;
				Inspection inspection;
				try {
					inspection = get();
				} catch (ExecutionException | InterruptedException failure) {
					if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
					LOG.log(Level.FINE, "Legacy sample inspection failed; using normal standalone open", failure);
					inspection = new LegacySampleWorkflow.Ordinary();
				}
				Repairable repairable = resolveInspection(inspection, original, Alert.allowPopups(),
						() -> Alert.error(text("pathChanged"), manager.getFrame()), completion);
				if (repairable == null) return;
				int option = PopupDialogSupport.showConfirmDialog(manager.getFrame(), text("prompt"),
					text("title"), JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
				if (!canPresent(manager)) return;
				completeChoice(option, original, () -> chooseNewCopy(manager, original, repairable, completion), completion);
			}
		}.execute();
		return true;
	}

	/** Either complete the queue here or return the repair that still needs consent. */
	static Repairable resolveInspection(Inspection inspection, Target original, boolean allowPopups,
			Runnable pathChanged, Consumer<Target> completion) {
		if (!(inspection instanceof LegacySampleWorkflow.Ordinary) && allowPopups) {
			if (!original.identity().equals(OpenProjectFileIdentity.capture(original.path()))) {
				pathChanged.run();
				completion.accept(null);
				return null;
			}
			if (inspection instanceof Repairable repairable) return repairable;
		}
		completion.accept(original);
		return null;
	}

	static void completeChoice(int option, Target original, Runnable chooseCopy, Consumer<Target> completion) {
		if (option == JOptionPane.YES_OPTION) {
			chooseCopy.run();
		} else {
			completion.accept(option == JOptionPane.NO_OPTION ? original : null);
		}
	}

	/** A close or cancellation completes the File/Open queue, never loading the inspected file. */
	static boolean finishReadOnlyPreview(Snapshot archive,
			Consumer<Snapshot> show, Consumer<Target> completion) {
		if (archive == null) return false;
		try {
			show.accept(archive);
		} finally {
			completion.accept(null);
		}
		return true;
	}

	private static void chooseNewCopy(GraphicManager manager, Target original,
			Repairable repairable, Consumer<Target> completion) {
		var session = SessionFactory.getInstance().getLocalSession();
		Path source = Path.of(original.path());
		String name = source.getFileName().toString();
		String suggested = source.resolveSibling(name.substring(0, name.length() - 4) + text("suffix") + ".mpo").toString();
		String picked = session.chooseFileName(true, suggested);
		if (!canPresent(manager)) return;
		if (picked == null || picked.isBlank()) {
			completion.accept(null);
			return;
		}
		if (!FileHelper.isMpoFile(picked)) {
			Alert.error(text("destinationRequired"), manager.getFrame());
			completion.accept(null);
			return;
		}
		// Use the normal local session queue for detached native import/write work. It is not
		// safe to run a second importer in a preview worker while another document is opening.
		Job job = new Job(session.getJobQueue(), "prepareCcpmCopy", text("title"), false);
		job.addRunnable(new JobRunnable("Save repaired sample as a new copy") {
			@Override public Object run() throws Exception {
				return repairable.saveNewCopy(source, Path.of(picked));
			}
		});
		job.addSwingRunnable(new JobRunnable("Report the new copy without automatically opening it") {
			@Override public Object run() {
				Path saved = (Path) getPreviousResult();
				if (!canPresent(manager)) return null;
				// This path has no open/collaboration authority, even after successful Save.
				PopupDialogSupport.showMessageDialog(manager.getFrame(),
					MessageFormat.format(text("saved"), saved.toString()), text("title"), JOptionPane.INFORMATION_MESSAGE);
				completion.accept(null);
				return saved;
			}
		});
		job.addExceptionRunnable(new JobRunnable("Report failure to save a distinct repaired copy") {
			@Override public Object run() {
				Exception failure = job.getFailureException();
				LOG.log(Level.WARNING, "The corrected CCPM copy was not published", failure);
				javax.swing.SwingUtilities.invokeLater(() -> {
					if (!canPresent(manager)) return;
					Alert.error(text(failure instanceof FileAlreadyExistsException ? "destinationRequired" : "saveFailed"),
						manager.getFrame());
					completion.accept(null);
				});
				return null;
			}
		});
		session.schedule(job);
	}

	private static boolean canPresent(GraphicManager manager) {
		return manager.getFrameManager() != null && manager.getFrame() != null && manager.getFrame().isDisplayable();
	}

	private static String text(String key) {
		return ResourceBundle.getBundle("com.microproject.ui.frame.loadwarnings").getString("legacyCcpm." + key);
	}
}
