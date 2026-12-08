package ru.foxmonitor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static ru.foxmonitor.Models.*;

/** Piecewise constant estimate: each observation holds until the next check. */
public final class StatisticsCalculator {
    private StatisticsCalculator() {}

    public static Statistics calculate(long appId, Instant from, Instant to, List<Check> input) {
        if (!from.isBefore(to)) throw new IllegalArgumentException("from must precede to");
        List<Check> checks = input.stream().filter(c -> c.appId() == appId && c.checkedAt().isBefore(to))
                .sorted(Comparator.comparing(Check::checkedAt)).toList();
        Check current = null;
        Instant cursor = from;
        long observed = 0, down = 0;
        List<Outage> outages = new ArrayList<>();
        for (Check next : checks) {
            if (!next.checkedAt().isAfter(from)) { current = next; continue; }
            if (current != null) {
                long ms = Duration.between(cursor, next.checkedAt()).toMillis();
                observed += ms;
                if ("DOWN".equals(current.status())) { down += ms; append(outages, cursor, next.checkedAt(), current.reason()); }
            }
            cursor = next.checkedAt();
            current = next;
        }
        if (current != null) {
            long ms = Duration.between(cursor, to).toMillis();
            observed += ms;
            if ("DOWN".equals(current.status())) { down += ms; append(outages, cursor, to, current.reason()); }
        }
        long total = Duration.between(from, to).toMillis();
        // Percent for known time only; do not report unknown time as uptime.
        Double percent = observed == 0 ? null : 100.0 * (observed - down) / observed;
        return new Statistics(appId, from, to, total, observed, down, percent,
                !checks.isEmpty() && !checks.getFirst().checkedAt().isAfter(from), List.copyOf(outages));
    }

    private static void append(List<Outage> list, Instant from, Instant to, String reason) {
        if (!from.isBefore(to)) return;
        if (!list.isEmpty()) {
            Outage last = list.getLast();
            if (last.to().equals(from) && last.reason().equals(reason)) {
                list.set(list.size()-1, new Outage(last.from(), to, reason));
                return;
            }
        }
        list.add(new Outage(from, to, reason));
    }
}
