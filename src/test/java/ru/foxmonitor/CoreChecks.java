package ru.foxmonitor;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import static ru.foxmonitor.Models.*;

/** Runs with javac alone; also invoked by the Maven/JUnit suite. */
public final class CoreChecks {
    private static final Instant BASE = Instant.parse("2026-12-08T10:00:00Z");
    private static Instant at(long seconds) { return BASE.plusSeconds(seconds); }
    private static Check c(long sec, String status, String reason) { return new Check(1,status,reason,null,10,at(sec)); }
    private static void eq(Object expected, Object actual) { if(!Objects.equals(expected, actual)) throw new AssertionError("expected="+expected+" actual="+actual); }
    private static void test(String name, Runnable f) { f.run(); System.out.println("PASS " + name); }
    public static void main(String[] args) {
        test("UP_200", () -> eq(new ProbeClassifier.Result("UP","OK"),ProbeClassifier.classify(200,"UP")));
        test("DOWN_503", () -> eq(new ProbeClassifier.Result("DOWN","SERVICE_DOWN"),ProbeClassifier.classify(503,"DOWN")));
        test("DOWN_200", () -> eq("SERVICE_DOWN",ProbeClassifier.classify(200,"DOWN").reason()));
        test("HTTP_500", () -> eq("HTTP_5XX",ProbeClassifier.classify(500,null).reason()));
        test("HTTP_404", () -> eq("HTTP_ERROR",ProbeClassifier.classify(404,null).reason()));
        test("INVALID_JSON_STATUS", () -> eq("INVALID_RESPONSE",ProbeClassifier.classify(200,null).reason()));
        test("UPTIME_60_PERCENT", () -> {
            var s=StatisticsCalculator.calculate(1,at(0),at(100),List.of(c(-10,"UP","OK"),c(30,"DOWN","TIMEOUT"),c(70,"UP","OK")));
            eq(60.0,s.uptimePercent()); eq(40000L,s.downtimeMillis()); eq(true,s.completeCoverage());
            eq(List.of(new Outage(at(30),at(70),"TIMEOUT")),s.downtimes());
        });
        test("NO_DATA", () -> { var s=StatisticsCalculator.calculate(1,at(0),at(100),List.of()); eq(null,s.uptimePercent()); eq(0L,s.observedMillis()); });
        test("PARTIAL_COVERAGE", () -> { var s=StatisticsCalculator.calculate(1,at(0),at(100),List.of(c(50,"UP","OK"))); eq(50000L,s.observedMillis()); eq(false,s.completeCoverage()); eq(100.0,s.uptimePercent()); });
        test("OPEN_OUTAGE", () -> { var s=StatisticsCalculator.calculate(1,at(0),at(100),List.of(c(-10,"DOWN","SERVICE_DOWN"))); eq(0.0,s.uptimePercent()); eq(List.of(new Outage(at(0),at(100),"SERVICE_DOWN")),s.downtimes()); });
        test("MERGE_SAME_REASON", () -> { var s=StatisticsCalculator.calculate(1,at(0),at(100),List.of(c(0,"DOWN","TIMEOUT"),c(20,"DOWN","TIMEOUT"),c(50,"UP","OK"))); eq(1,s.downtimes().size()); eq(50000L,s.downtimeMillis()); });
        test("DISTINCT_REASONS", () -> { var s=StatisticsCalculator.calculate(1,at(0),at(100),List.of(c(0,"DOWN","TIMEOUT"),c(20,"DOWN","SERVICE_DOWN"))); eq(2,s.downtimes().size()); eq(100000L,s.downtimeMillis()); });
        test("IGNORE_OTHER_APP_AND_END_BOUNDARY", () -> { var s=StatisticsCalculator.calculate(1,at(0),at(100),List.of(c(0,"UP","OK"),c(100,"DOWN","TIMEOUT"),new Check(2,"DOWN","TIMEOUT",null,1,at(10)))); eq(100.0,s.uptimePercent()); });
        test("INVALID_INTERVAL", () -> { try { StatisticsCalculator.calculate(1,at(0),at(0),List.of()); } catch(IllegalArgumentException e) {return;} throw new AssertionError("expected exception"); });
        System.out.println("14 core checks passed");
    }
}
