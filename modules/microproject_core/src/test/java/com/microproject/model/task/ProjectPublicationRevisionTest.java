/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.microproject.configuration.Configuration;
import com.microproject.document.DomainChangeSet;
import com.microproject.document.ObjectEvent;
import com.microproject.model.dependency.DependencyService;
import com.microproject.model.dependency.DependencyType;
import com.microproject.model.resource.ResourcePool;
import com.microproject.schedule.ScheduleEvent;
import com.microproject.undo.DataFactoryUndoController;

/** Every committed change, by whichever writer, is published once with its finished schedule (#409). */
class ProjectPublicationRevisionTest {
	private static final long DAY = 8L * 60L * 60L * 1000L;
	private Project project;
	private NormalTask predecessor;
	private NormalTask successor;
	private final List<Fact> facts = new ArrayList<>();

	private record Fact(String kind, long revision, long committed, long predecessorEnd, long successorStart,
			DomainChangeSet changeSet) { }

	@BeforeEach
	void createLinkedTasks() throws Exception {
		DataFactoryUndoController undo = new DataFactoryUndoController();
		project = Project.createProject(ResourcePool.createRourcePool("publication", undo), undo);
		project.initialize(false, false);
		predecessor = task("Predecessor");
		successor = task("Successor");
		DependencyService.getInstance().newDependency(predecessor, successor, DependencyType.FS, 0L, this);
		project.addObjectListener(event -> record("object", event.getPublicationRevision(), event.getChangeSet()));
		project.addScheduleListener(event -> record("schedule", event.getPublicationRevision(), event.getChangeSet()));
	}

	private NormalTask task(String name) {
		NormalTask task = (NormalTask) project.createLocalTaskNode(null).getImpl();
		task.setName(name);
		task.setDuration(DAY);
		return task;
	}

	/** The setter announces its own assignment change; the tests start from the state it leaves. */
	private void lengthenPredecessor() {
		predecessor.setDuration(3L * DAY);
		facts.clear();
	}

	private void record(String kind, long revision, DomainChangeSet changeSet) {
		facts.add(new Fact(kind, revision, project.getMutationState().revision(), predecessor.getEnd(),
			successor.getStart(), changeSet));
	}

	@Test
	void aCommandAnnouncesTheFinishedScheduleWithOneRevision() {
		long before = project.getMutationState().revision();
		project.runModelMutation(markApplied -> {
			predecessor.setDuration(3L * DAY);
			project.fireUpdateEvent(this, predecessor);
			markApplied.run();
			return true;
		});

		assertEquals(before + 1L, project.getMutationState().revision());
		assertOneFinishedState(before + 1L);
		assertTrue(facts.stream().anyMatch(fact -> "schedule".equals(fact.kind())));
	}

	@Test
	void aFieldWrittenOutsideEveryCommandStillCommitsARevision() {
		lengthenPredecessor();
		long before = project.getMutationState().revision();
		project.getObjectEventManager().fireUpdateEvent(this, predecessor,
			Configuration.getFieldFromId("Field.duration"));

		assertTrue(project.getMutationState().revision() > before);
		assertFalse(facts.isEmpty());
		for (Fact fact : facts) {
			assertTrue(fact.revision() > before, fact::toString);
			assertEquals(fact.committed(), fact.revision(), fact::toString);
			assertNotNull(fact.changeSet());
		}
		assertTrue(facts.getFirst().successorStart() >= facts.getFirst().predecessorEnd(),
			"the first notification must already see the moved successor");
	}

	@Test
	void aRecalculationOutsideEveryCommandStillCommitsARevision() {
		lengthenPredecessor();
		long before = project.getMutationState().revision();
		project.recalculate();

		assertEquals(before + 1L, project.getMutationState().revision());
		assertOneFinishedState(before + 1L);
	}

	@Test
	void theEndOfATransactionOutsideEveryCommandStillCommitsARevision() {
		int id = project.fireMultipleTransaction(0, true);
		lengthenPredecessor();
		long before = project.getMutationState().revision();
		project.fireMultipleTransaction(id, false);

		assertEquals(before + 1L, project.getMutationState().revision());
		assertOneFinishedState(before + 1L);
	}

	@Test
	void anEditMadeByAnObserverCommitsTheNextRevision() {
		long before = project.getMutationState().revision();
		boolean[] edited = { false };
		project.addObjectListener(event -> {
			if (edited[0]) return;
			edited[0] = true;
			successor.setDuration(2L * DAY);
			project.fireUpdateEvent(this, successor);
		});
		project.runModelMutation(markApplied -> {
			predecessor.setDuration(2L * DAY);
			project.fireUpdateEvent(this, predecessor);
			markApplied.run();
			return true;
		});

		assertTrue(edited[0]);
		assertTrue(project.getMutationState().revision() > before + 1L);
		assertTrue(facts.stream().allMatch(fact -> fact.revision() > before));
		assertEquals(project.getMutationState().revision(),
			facts.stream().mapToLong(Fact::revision).max().orElseThrow());
	}

	@Test
	void theChangeSetNamesEveryObjectOfTheCommand() {
		project.runModelMutation(markApplied -> {
			project.fireUpdateEvent(this, predecessor);
			project.fireUpdateEvent(this, successor);
			markApplied.run();
			return true;
		});

		DomainChangeSet changeSet = facts.getFirst().changeSet();
		assertEquals(List.of(predecessor, successor),
			changeSet.changes().stream().map(DomainChangeSet.Change::object).toList());
		assertTrue(changeSet.scheduleChanged());
		assertTrue(facts.stream().allMatch(fact -> fact.changeSet() == changeSet));
	}

	@Test
	void aWriterOnAnotherThreadCannotJoinAnOpenCommand() throws Exception {
		CountDownLatch commandOpen = new CountDownLatch(1);
		CountDownLatch writerStarted = new CountDownLatch(1);
		AtomicReference<Throwable> failure = new AtomicReference<>();
		long before = project.getMutationState().revision();
		Thread writer = new Thread(() -> {
			try {
				if (!commandOpen.await(5, TimeUnit.SECONDS)) throw new AssertionError("command did not open");
				writerStarted.countDown();
				project.fireScheduleChanged("other writer", ScheduleEvent.SCHEDULE, "other fact");
			} catch (Throwable current) {
				failure.set(current);
			}
		});
		writer.start();
		int[] pending = new int[1];
		project.runModelMutation(markApplied -> {
			commandOpen.countDown();
			try {
				assertTrue(writerStarted.await(5, TimeUnit.SECONDS));
				for (int i = 0; i < 200 && writer.getState() != Thread.State.WAITING; i++) Thread.sleep(5L);
			} catch (InterruptedException interrupted) {
				throw new AssertionError(interrupted);
			}
			pending[0] = project.pendingEventCount();
			markApplied.run();
			return true;
		});
		writer.join(5000L);

		assertEquals(null, failure.get());
		assertEquals(0, pending[0], "a foreign fact must not enter this command's change set");
		assertEquals(before + 2L, project.getMutationState().revision());
	}

	@Test
	void aBackgroundRecalculationAndACommandDoNotBlockEachOther() throws Exception {
		AtomicReference<Throwable> failure = new AtomicReference<>();
		Thread background = repeat(failure, () -> project.updateScheduling(this, predecessor, ObjectEvent.UPDATE));
		Thread commands = repeat(failure, project::recalculate);
		background.join(20_000L);
		commands.join(20_000L);

		assertFalse(background.isAlive() || commands.isAlive(), "both writers must finish");
		assertEquals(null, failure.get());
	}

	private static Thread repeat(AtomicReference<Throwable> failure, Runnable write) {
		Thread writer = new Thread(() -> {
			try {
				for (int i = 0; i < 300; i++) write.run();
			} catch (Throwable current) {
				failure.set(current);
			}
		});
		writer.setDaemon(true);
		writer.start();
		return writer;
	}

	private void assertOneFinishedState(long revision) {
		assertFalse(facts.isEmpty());
		long end = predecessor.getEnd();
		long start = successor.getStart();
		assertTrue(start >= end);
		for (Fact fact : facts) {
			assertEquals(revision, fact.revision(), fact::toString);
			assertEquals(end, fact.predecessorEnd(), "calculated before publication");
			assertEquals(start, fact.successorStart(), "calculated before publication");
		}
	}
}
