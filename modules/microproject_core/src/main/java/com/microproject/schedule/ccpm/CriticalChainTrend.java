/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.schedule.ccpm;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import com.microproject.model.task.Project;

/**
 * Read-only buffer trend of one plan generation. All times are wall-clock times read as UTC, like
 * stored schedule dates. Measurements come from {@link CriticalChainReplay}, the recorded
 * observations and the caller's current analysis; this class only lines them up.
 */
public record CriticalChainTrend(Generation generation, String baselineId, long bufferMillis,
		long workingDayMillis, List<Sample> reconstructed, Sample forecast, List<Sample> observations,
		Map<Long, String> taskNames, CriticalChainReplay.Missing missing) {

	public enum Basis { RECONSTRUCTED, FORECAST, OBSERVED, RETRACTED }

	public enum Period { DAY, WEEK, MONTH }

	/** A selectable plan generation. The start is the earliest fixed task start. */
	public record Generation(UUID id, boolean active, long startMillis) { }

	/**
	 * One point, bar or table row. Unknown measurements are null. The rate is (consumed + overrun)
	 * / buffer, so it exceeds 100 only on overrun. The change is that of consumed + overrun too. For a retraction the time is when it was retracted.
	 */
	public record Sample(Instant time, List<Long> taskIds, Basis basis, Double progressPercent,
			Long consumedMillis, Long remainingMillis, Long overrunMillis, Long changeMillis,
			Double ratePercent, boolean otherBaseline, String retractionReason, CriticalChainReplay.Missing missing) {
		public Sample {
			Objects.requireNonNull(time, "time");
			Objects.requireNonNull(basis, "basis");
			taskIds = List.copyOf(taskIds);
		}
	}

	/** The value at the end of a period: the last reconstructed point so far, or null before the first. */
	public record Bucket(LocalDate start, LocalDate end, Sample value) { }

	public CriticalChainTrend {
		reconstructed = List.copyOf(reconstructed);
		observations = List.copyOf(observations);
		taskNames = Map.copyOf(taskNames);
	}

	/** The active generation first, then the archived ones from newest to oldest. */
	public static List<Generation> generations(Project project) {
		PlanGenerations generations = PlanGenerations.read(project);
		List<Generation> result = new ArrayList<>();
		if (generations.active() != null) result.add(generation(generations.active(), true));
		for (int i = generations.archived().size() - 1; i >= 0; i--)
			result.add(generation(generations.archived().get(i).plan(), false));
		return List.copyOf(result);
	}

	private static Generation generation(PlanGenerations.Plan plan, boolean active) {
		return new Generation(plan.id(), active,
			plan.activities().values().stream().mapToLong(PlanGenerations.Activity::start).min().orElse(0L));
	}

	/**
	 * @param current today's project buffer, or null when it cannot be measured; used for the active
	 *        generation only
	 * @param zone the zone in which observation timestamps are shown on the wall-clock axis
	 * @return the trend, or null when the project has no such generation
	 */
	public static CriticalChainTrend of(Project project, UUID generationId, CriticalChainService.Buffer current,
			Instant now, long workingDayMillis, ZoneId zone) {
		PlanGenerations generations = PlanGenerations.read(project);
		PlanGenerations.Plan active = generations.active();
		if (active != null && active.id().equals(generationId))
			return build(generations.snapshot(project), true, current, now, workingDayMillis, zone);
		for (PlanGenerations.Archive archive : generations.archived())
			if (archive.plan().id().equals(generationId))
				return build(withLaterRetractions(project, archive), false, null, now, workingDayMillis, zone);
		return null;
	}

	/** An archive holds copies, so observations retracted after re-planning are retracted here for display. */
	private static PlanGenerations.Archive withLaterRetractions(Project project, PlanGenerations.Archive archive) {
		CriticalChainBufferHistory history = project.findTransientDocumentState(CriticalChainBufferHistory.class);
		if (history == null) return archive;
		Set<UUID> held = new LinkedHashSet<>();
		archive.observations().forEach(point -> held.add(point.observationId()));
		List<CriticalChainBufferHistory.Retraction> later = history.retractions().stream()
			.filter(retraction -> held.remove(retraction.observationId())).toList();
		if (later.isEmpty()) return archive;
		List<CriticalChainBufferHistory.Retraction> retractions = new ArrayList<>(archive.retractions());
		retractions.addAll(later);
		return new PlanGenerations.Archive(archive.plan(), archive.actuals(),
			archive.observations().stream().filter(point -> held.contains(point.observationId())).toList(), retractions);
	}

	static CriticalChainTrend build(PlanGenerations.Archive archive, boolean active,
			CriticalChainService.Buffer current, Instant now, long workingDayMillis, ZoneId zone) {
		PlanGenerations.Plan plan = archive.plan();
		long buffer = plan.baseline().projectBufferMillis();
		String baselineId = plan.baseline().id();
		CriticalChainReplay.Replay replay = CriticalChainReplay.replay(plan, archive.actuals());
		List<Sample> reconstructed = new ArrayList<>();
		Sample previous = null;
		for (CriticalChainReplay.Point point : replay.points()) {
			List<Long> ids = point.completedTaskIds().stream().sorted().toList();
			Long used = point.consumedMillis() == null ? null
				: Long.valueOf(point.consumedMillis() + point.overrunMillis());
			// A change is only meaningful against a measured neighbour; the first one is against nothing used.
			Long change = used == null || previous != null && previous.consumedMillis() == null ? null
				: Long.valueOf(used - (previous == null ? 0L : used(previous)));
			Double rate = used == null ? null : 100D * used / buffer;
			previous = new Sample(point.observedAt(), ids, Basis.RECONSTRUCTED, point.progressPercent(),
				point.consumedMillis(), point.remainingMillis(), point.overrunMillis(), change, rate,
				false, null, point.missing());
			reconstructed.add(previous);
		}

		Sample forecast = null;
		if (active && current != null && buffer > 0L && current.plannedMillis() > 0L) {
			Set<Long> completed = new LinkedHashSet<>();
			archive.actuals().forEach((id, actual) -> {
				if (actual.finish() > 0L) completed.add(id);
			});
			long planned = current.plannedMillis();
			long consumed = Math.min(planned, current.consumedMillis());
			Long change = previous == null || previous.consumedMillis() == null ? null
				: Long.valueOf(current.consumedMillis() - used(previous));
			forecast = new Sample(wallClock(now, zone), List.of(), Basis.FORECAST,
				CriticalChainReplay.progress(plan, completed), consumed, planned - consumed,
				Math.max(0L, current.consumedMillis() - planned), change,
				100D * current.consumedMillis() / planned, false, null, null);
		}

		List<Sample> observations = new ArrayList<>();
		for (CriticalChainBufferHistory.Point point : archive.observations()) {
			boolean other = !point.baselineId().equals(baselineId);
			// Days can only be derived from a percentage of this generation's own buffer.
			Long consumed = other || buffer <= 0L ? null : Math.round(buffer * point.consumptionPercent() / 100D);
			observations.add(new Sample(wallClock(point.observedAt(), zone), List.of(), Basis.OBSERVED,
				point.progressPercent(), consumed, consumed == null ? null : buffer - consumed, null, null,
				point.consumptionPercent(), other, null, null));
		}
		// The history keeps no values for a retracted observation, only who, when and why.
		for (CriticalChainBufferHistory.Retraction retraction : archive.retractions())
			observations.add(new Sample(wallClock(retraction.retractedAt(), zone), List.of(), Basis.RETRACTED,
				null, null, null, null, null, null, false, retraction.reason(), null));
		observations.sort(Comparator.comparing(Sample::time));

		Map<Long, String> names = new LinkedHashMap<>();
		plan.activities().forEach((id, activity) -> names.put(id, Objects.toString(activity.name(), "")));
		return new CriticalChainTrend(generation(plan, active), baselineId, buffer, workingDayMillis,
			reconstructed, forecast, observations, names, replay.missing());
	}

	private static long used(Sample measured) {
		return measured.consumedMillis() + (measured.overrunMillis() == null ? 0L : measured.overrunMillis());
	}

	private static Instant wallClock(Instant instant, ZoneId zone) {
		return LocalDateTime.ofInstant(instant, zone).toInstant(ZoneOffset.UTC);
	}

	/** Reconstructed points, the forecast, then the observations, each in time order. */
	public List<Sample> samples() {
		List<Sample> result = new ArrayList<>(reconstructed);
		if (forecast != null) result.add(forecast);
		result.addAll(observations);
		return List.copyOf(result);
	}

	/** One bucket per day, week or month from the first sample to the last one. */
	public List<Bucket> buckets(Period period, DayOfWeek firstDayOfWeek) {
		List<Sample> all = samples();
		if (all.isEmpty()) return List.of();
		LocalDate first = all.stream().map(CriticalChainTrend::date).min(Comparator.naturalOrder()).orElseThrow();
		LocalDate last = all.stream().map(CriticalChainTrend::date).max(Comparator.naturalOrder()).orElseThrow();
		LocalDate start = switch (period) {
			case DAY -> first;
			case WEEK -> first.with(TemporalAdjusters.previousOrSame(firstDayOfWeek));
			case MONTH -> first.withDayOfMonth(1);
		};
		List<Bucket> result = new ArrayList<>();
		int index = 0;
		Sample value = null;
		while (!start.isAfter(last)) {
			LocalDate next = switch (period) {
				case DAY -> start.plusDays(1);
				case WEEK -> start.plusWeeks(1);
				case MONTH -> start.plusMonths(1);
			};
			while (index < reconstructed.size() && date(reconstructed.get(index)).isBefore(next))
				value = reconstructed.get(index++);
			result.add(new Bucket(start, next.minusDays(1), value));
			start = next;
		}
		return List.copyOf(result);
	}

	private static LocalDate date(Sample sample) {
		return LocalDate.ofInstant(sample.time(), ZoneOffset.UTC);
	}
}
