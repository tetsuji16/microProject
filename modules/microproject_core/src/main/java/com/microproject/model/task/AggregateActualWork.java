/*******************************************************************************
 * MIT License
 * Copyright (c) 2026 microProject
 ******************************************************************************/
package com.microproject.model.task;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.microproject.datatype.Duration;
import com.microproject.field.FieldContext;
import com.microproject.i18n.Messages;
import com.microproject.model.assignment.Assignment;
import com.microproject.model.assignment.HasTimeDistributedData;
import com.microproject.model.assignment.contour.AbstractContourBucket;
import com.microproject.model.time.ImmutableInterval;

/** One immutable distribution of a task's authored time-phased Actual Work (#3709). */
final class AggregateActualWork {
    private AggregateActualWork() { }

    static NormalTask.AggregateActualWorkRejection unsupported() {
        return new NormalTask.AggregateActualWorkRejection(Messages.getString("Message.aggregateActualWorkUnsupported"));
    }

    private static NormalTask.AggregateActualWorkRejection inexact() {
        return new NormalTask.AggregateActualWorkRejection(Messages.getString("Message.aggregateActualWorkInexact"));
    }

    static Plan prepare(NormalTask task, long encoded, FieldContext context) {
        long requested = Duration.millis(encoded), start = context.getStart(), end = context.getEnd();
        Project owner = task.getOwningProject();
        if (requested < 0 || end <= start || !TaskProgressHistory.ownsOrdinaryActualWork(owner, task)) throw unsupported();
        FieldContext fixed = context.copy();
        fixed.setInterval(new ImmutableInterval(start, end));
        List<Assignment> assignments = task.getAssignments().stream().map(a -> (Assignment) a).toList();
        long displayed = Duration.millis(task.getActualWork(fixed));
        // Retyping the same total must not redistribute actuals already entered independently.
        if (requested == displayed) return new Plan(task, owner, fixed, requested, List.of());
        long[] weights = new long[assignments.size()];
        long[] actuals = new long[assignments.size()];
        BigInteger totalWork = BigInteger.ZERO, totalActual = BigInteger.ZERO;
        for (int i = 0; i < assignments.size(); i++) {
            Assignment a = assignments.get(i);
            weights[i] = Duration.millis(a.getWork(fixed));
            actuals[i] = Duration.millis(a.getActualWork(fixed));
            if (weights[i] < 0 || actuals[i] < 0) throw unsupported();
            totalWork = totalWork.add(BigInteger.valueOf(weights[i]));
            totalActual = totalActual.add(BigInteger.valueOf(actuals[i]));
        }
        if (!totalActual.equals(BigInteger.valueOf(displayed))
                || !totalWork.equals(BigInteger.valueOf(Duration.millis(task.getWork(fixed))))) throw unsupported();
        long[] shares = allocate(requested, weights);
        List<Share> distribution = new ArrayList<>();
        for (int i = 0; i < shares.length; i++) {
            Assignment a = assignments.get(i);
            if (shares[i] != actuals[i] && !workingPeriod(a, task, owner, fixed)) throw unsupported();
            distribution.add(new Share(a, actuals[i], shares[i], a.actualWork(FieldContext.defaultStart, start),
                a.actualWork(end, FieldContext.defaultEnd), outsideProfile(a, fixed)));
        }
        return new Plan(task, owner, fixed, requested, List.copyOf(distribution));
    }

    /** Exact floor shares plus largest fractional remainders; ties keep the task's assignment order. */
    static long[] allocate(long amount, long[] weights) {
        if (amount < 0) throw unsupported();
        BigInteger total = BigInteger.ZERO;
        for (long weight : weights) {
            if (weight < 0) throw unsupported();
            total = total.add(BigInteger.valueOf(weight));
        }
        long[] shares = new long[weights.length];
        if (amount == 0) return shares;
        if (weights.length == 1) { shares[0] = amount; return shares; }
        if (total.signum() == 0)
            throw new NormalTask.AggregateActualWorkRejection(Messages.getString("Message.aggregateActualWorkNoWeights"));
        record Remainder(int index, BigInteger value) { }
        List<Remainder> remainders = new ArrayList<>();
        long assigned = 0;
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] == 0) continue;
            var result = BigInteger.valueOf(amount).multiply(BigInteger.valueOf(weights[i])).divideAndRemainder(total);
            shares[i] = result[0].longValueExact();
            assigned = Math.addExact(assigned, shares[i]);
            remainders.add(new Remainder(i, result[1]));
        }
        remainders.sort(Comparator.comparing(Remainder::value).reversed().thenComparingInt(Remainder::index));
        long remaining = amount - assigned;
        if (remaining < 0 || remaining > remainders.size()) throw inexact();
        for (int i = 0; i < remaining; i++) shares[remainders.get(i).index()]++;
        return shares;
    }

    private static boolean workingPeriod(Assignment a, NormalTask task, Project owner, FieldContext fixed) {
        if (!TaskProgressHistory.ownsOrdinaryActualWork(owner, task) || a.getTask() != task
                || a.getOwningProject() != owner || a.isReadOnlyActualWork(fixed)) return false;
        var calendar = a.getEffectiveWorkCalendar();
        long start = calendar.adjustInsideCalendar(fixed.getStart(), false);
        long end = calendar.adjustInsideCalendar(fixed.getEnd(), true);
        // The direct-assignment setter can prompt at earlier dates. Aggregate edits never prompt in a model command.
        return end > start && start >= owner.getStart() && start >= task.getStart()
            && start >= a.getStart() && end <= a.getEnd();
    }

    /** Positive rate spans on the actual calendar timeline, excluding the edited interval.
     * Coalesce equal adjacent rates even across a nonworking calendar gap.
     * Do not iterate every day of a potentially long task. */
    private static List<RateSpan> outsideProfile(Assignment assignment, FieldContext period) {
        List<RateSpan> spans = new ArrayList<>();
        var generator = assignment.contourGeneratorInstance(HasTimeDistributedData.ACTUAL_WORK);
        var calendar = assignment.getEffectiveWorkCalendar();
        while (generator.hasNext() && generator.test(null)) {
            var bucket = (AbstractContourBucket) generator.current();
            if (bucket == null) continue;
            double rate = bucket.getEffectiveUnits(assignment.getUnits());
            if (rate == 0D) continue;
            long start = Math.max(assignment.getStart(), generator.currentStart());
            long end = Math.min(assignment.getStop(), generator.currentEnd());
            appendRate(spans, calendar, start, Math.min(end, period.getStart()), rate);
            appendRate(spans, calendar, Math.max(start, period.getEnd()), end, rate);
        }
        return List.copyOf(spans);
    }

    private static void appendRate(List<RateSpan> spans, com.microproject.model.calendar.WorkCalendar calendar,
            long start, long end, double rate) {
        if (!Double.isFinite(rate) || rate < 0D) throw inexact();
        if (end <= start) return;
        start = calendar.adjustInsideCalendar(start, false);
        end = calendar.adjustInsideCalendar(end, true);
        if (end <= start) return;
        if (!spans.isEmpty()) {
            RateSpan last = spans.getLast();
            if (last.rate() == rate && start >= last.end() && calendar.compare(start, last.end(), false) == 0L) {
                spans.set(spans.size() - 1, new RateSpan(last.start(), end, rate));
                return;
            }
        }
        spans.add(new RateSpan(start, end, rate));
    }

    private record RateSpan(long start, long end, double rate) { }
    private record Share(Assignment assignment, long before, long target, long earlier, long later,
        List<RateSpan> outsideProfile) { }

    record Plan(NormalTask task, Project owner, FieldContext period, long requested, List<Share> shares) {
        boolean changed() { return !shares.isEmpty(); }
        void apply() {
            for (Share share : shares) {
                if (share.before() == share.target()) continue;
                if (!workingPeriod(share.assignment(), task, owner, period)) throw unsupported();
                share.assignment().setActualWork(share.target(), period);
            }
        }
        void verify() {
            if (!TaskProgressHistory.ownsOrdinaryActualWork(owner, task)
                    || task.getAssignments().size() != shares.size()) throw inexact();
            for (Share share : shares) {
                Assignment a = share.assignment();
                if (task.getAssignments().stream().noneMatch(item -> item == a)
                        || Duration.millis(a.getActualWork(period)) != share.target()
                        || a.actualWork(FieldContext.defaultStart, period.getStart()) != share.earlier()
                        || a.actualWork(period.getEnd(), FieldContext.defaultEnd) != share.later()
                        || !outsideProfile(a, period).equals(share.outsideProfile())) throw inexact();
            }
            if (Duration.millis(task.getActualWork(period)) != requested) throw inexact();
        }
    }
}
