package ru.foxmonitor;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Read-only API for the V002/V003 database schema. */
@RestController
@RequestMapping("/api")
public class ProductionController {
    private final JdbcTemplate db;
    private final MonitorRepository repo;

    public ProductionController(JdbcTemplate db, MonitorRepository repo) {
        this.db = db;
        this.repo = repo;
    }

    @GetMapping("/status")
    public List<Map<String,Object>> status() {
        return db.queryForList("""
            SELECT app_id, name, health_url, status, reason, http_status, response_ms, checked_at
            FROM public.v_app_current_status ORDER BY app_id
            """);
    }

    @GetMapping("/stats/availability")
    public Map<String,Object> availability(@RequestParam long appId,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to) {
        if (!from.isBefore(to) || to.isAfter(Instant.now()) ||
                Duration.between(from, to).compareTo(Duration.ofDays(31)) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid interval (maximum 31 days)");
        }
        if (repo.app(appId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "App not found");
        }
        return db.queryForMap("SELECT * FROM public.calculate_uptime(?, ?, ?)",
                appId, Timestamp.from(from), Timestamp.from(to));
    }

    @GetMapping("/admin/audit")
    public List<Map<String,Object>> audit(@RequestParam(defaultValue="100") int limit) {
        validateLimit(limit);
        return db.queryForList("""
            SELECT id, occurred_at, db_actor, table_name, operation, entity_id,
                   old_data::text AS old_data, new_data::text AS new_data
            FROM public.audit_log ORDER BY occurred_at DESC, id DESC LIMIT ?
            """, limit);
    }

    @GetMapping("/admin/backups")
    public List<Map<String,Object>> backups(@RequestParam(defaultValue="100") int limit) {
        validateLimit(limit);
        return db.queryForList("""
            SELECT id, started_at, finished_at, status, file_name, size_bytes
            FROM public.backup_log ORDER BY id DESC LIMIT ?
            """, limit);
    }

    private static void validateLimit(int limit) {
        if (limit < 1 || limit > 1000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "limit must be 1..1000");
        }
    }
}
