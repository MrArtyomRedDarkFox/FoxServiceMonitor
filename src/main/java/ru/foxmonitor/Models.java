package ru.foxmonitor;

import java.time.Instant;
import java.util.List;

public final class Models {
    private Models() {}
    public record App(long id, String name, String healthUrl, Instant createdAt, String createdBy) {}
    public record Check(long appId, String status, String reason, Integer httpStatus,
                        long responseMs, Instant checkedAt) {}
    public record Outage(Instant from, Instant to, String reason) {}
    public record Statistics(long appId, Instant from, Instant to, long totalMillis,
                             long observedMillis, long downtimeMillis, Double uptimePercent,
                             boolean completeCoverage, List<Outage> downtimes) {}
}
