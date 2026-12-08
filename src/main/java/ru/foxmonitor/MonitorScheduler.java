package ru.foxmonitor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class MonitorScheduler {
    private static final Logger log = LoggerFactory.getLogger(MonitorScheduler.class);
    private final MonitorRepository repository;
    private final HealthProbe probe;
    public MonitorScheduler(MonitorRepository repository, HealthProbe probe) { this.repository=repository; this.probe=probe; }
    @Scheduled(cron="${monitor.cron}", zone="UTC")
    public void checkAll() {
        for (var app : repository.apps()) {
            if (Thread.currentThread().isInterrupted()) break;
            try {
                var c = probe.poll(app);
                repository.save(c);
                log.info("app={} status={} reason={} elapsedMs={}", app.id(),c.status(),c.reason(),c.responseMs());
            } catch (RuntimeException e) { log.warn("Could not store check for app {}",app.id(),e); }
        }
    }
}
