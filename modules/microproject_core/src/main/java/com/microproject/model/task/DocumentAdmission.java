/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 *******************************************************************************/
package com.microproject.model.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import com.microproject.model.calendar.CalendarService;
import com.microproject.transaction.ProjectMutationState;

/**
 * The one boundary between reading a document and opening it.
 *
 * <p>Building a model registers its resource pool and calendars in process-wide registries that the open
 * documents share. Inside an admission those registrations are held back from every other thread and
 * document. {@link #accept} hands them to the finished project, and only {@link Portfolio} publishes them,
 * when it attaches the project. An admission that closes without being accepted leaves no trace, so a
 * refusal, an exception and a copy for internal use are all the same case.
 *
 * <p>An admission belongs to the thread that began it; {@link #onBehalfOfThisThread} lends it to the event
 * thread. An inner one that is accepted joins the outer one.
 */
public final class DocumentAdmission implements AutoCloseable {
	/** What one registry holds back for a document that is not open. Called in a coordinated section. */
	public interface Registrations {
		/** Makes the registrations visible. @return the exact inverse, for the same coordinated section */
		Runnable publish();

		/** Removes the links that shared objects keep to a document which is given up. */
		default void discard() { }
	}

	/** Undoes one {@link #publish} when a later step of the same opening fails. */
	@FunctionalInterface
	interface Publication {
		/** Takes the registrations back and keeps them on the project, so that opening it can be tried again. */
		void rollback();
	}

	/** The registrations of a project that was read completely and is not open. */
	private static final class Receipt {
		private final List<Registrations> held = new ArrayList<>();
	}

	private static final ThreadLocal<DocumentAdmission> CURRENT = new ThreadLocal<>();

	private final DocumentAdmission outer;
	/** In the order in which they were made; the last one of its registry takes the next registration. */
	private final List<Registrations> held = new ArrayList<>();

	private DocumentAdmission(DocumentAdmission outer) {
		this.outer = outer;
	}

	public static DocumentAdmission begin() {
		// The built-in calendars belong to no document, whichever one needs them first.
		CalendarService.getInstance().getDefaultInstance();
		DocumentAdmission admission = new DocumentAdmission(CURRENT.get());
		CURRENT.set(admission);
		return admission;
	}

	/** @return {@code work} that another thread does for the admission of this one, which waits for it meanwhile */
	public static Runnable onBehalfOfThisThread(Runnable work) {
		DocumentAdmission reading = CURRENT.get();
		if (reading == null) return work;
		return () -> {
			DocumentAdmission previous = CURRENT.get();
			CURRENT.set(reading);
			try {
				work.run();
			} finally {
				if (previous == null) CURRENT.remove();
				else CURRENT.set(previous);
			}
		};
	}

	/** Hands everything registered since {@link #begin} to {@code project}, which can now be opened. */
	public Project accept(Project project) {
		Objects.requireNonNull(project, "project");
		if (CURRENT.get() != this) throw new IllegalStateException("The document admission is not current");
		List<Registrations> target = outer != null ? outer.held
			: project.getOrCreateTransientDocumentState(Receipt.class, Receipt::new).held;
		target.addAll(held);
		held.clear();
		return project;
	}

	@Override
	public void close() {
		if (CURRENT.get() == this) {
			if (outer == null) CURRENT.remove();
			else CURRENT.set(outer);
		}
		discard(held);
	}

	/** @return where a registry keeps a registration made on this thread, or null to register at once */
	public static <T extends Registrations> T registrations(Class<T> type, Supplier<T> factory) {
		DocumentAdmission admission = CURRENT.get();
		if (admission == null) return null;
		for (int i = admission.held.size() - 1; i >= 0; i--)
			if (type.isInstance(admission.held.get(i))) return type.cast(admission.held.get(i));
		T created = factory.get();
		admission.held.add(created);
		return created;
	}

	/** @return what this thread registered and nobody else can see yet, oldest first */
	public static <T extends Registrations> List<T> visible(Class<T> type) {
		if (CURRENT.get() == null) return List.of();
		List<T> result = new ArrayList<>();
		for (DocumentAdmission admission = CURRENT.get(); admission != null; admission = admission.outer) {
			List<T> own = new ArrayList<>();
			for (Registrations registrations : admission.held)
				if (type.isInstance(registrations)) own.add(type.cast(registrations));
			result.addAll(0, own);
		}
		return result;
	}

	/**
	 * Publishes what {@link #accept} gave to {@code project}. Does nothing for a project that was created in
	 * place or is already published. Call it, and a rollback, in the coordinated section that attaches the project.
	 */
	static Publication publish(Project project) {
		Receipt receipt = project.findTransientDocumentState(Receipt.class);
		if (receipt == null) return () -> { };
		DocumentAdmission reading = CURRENT.get();
		CURRENT.remove();
		List<Runnable> inverses = new ArrayList<>();
		Publication publication = () -> {
			for (int i = inverses.size() - 1; i >= 0; i--) inverses.get(i).run();
			inverses.clear();
			if (project.findTransientDocumentState(Receipt.class) == null)
				project.getOrCreateTransientDocumentState(Receipt.class, () -> receipt);
		};
		try {
			ProjectMutationState.coordinated(() -> {
				for (Registrations registrations : receipt.held) inverses.add(registrations.publish());
			});
			project.removeTransientDocumentState(Receipt.class);
			return publication;
		} catch (RuntimeException | Error failure) {
			publication.rollback();
			throw failure;
		} finally {
			if (reading != null) CURRENT.set(reading);
		}
	}

	/** Gives up a project that was read but will not be opened. An open project is left alone. */
	public static void discard(Project project) {
		Receipt receipt = project.findTransientDocumentState(Receipt.class);
		if (receipt == null) return;
		project.removeTransientDocumentState(Receipt.class);
		discard(receipt.held);
	}

	private static void discard(List<Registrations> held) {
		if (held.isEmpty()) return;
		ProjectMutationState.coordinated(() -> held.forEach(Registrations::discard));
		held.clear();
	}
}
