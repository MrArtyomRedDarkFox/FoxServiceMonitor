package ru.foxmonitor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import static ru.foxmonitor.Models.*;

@Repository
public class MonitorRepository {
    private final JdbcTemplate db;
    public MonitorRepository(JdbcTemplate db) { this.db = db; }
    private static final RowMapper<App> APP = (r,n) -> new App(r.getLong("id"), r.getString("name"), r.getString("health_url"), r.getTimestamp("created_at").toInstant(), r.getString("created_by"));
    private static final RowMapper<Check> CHECK = (r,n) -> new Check(r.getLong("app_id"), r.getString("status"), r.getString("reason"), r.getObject("http_status", Integer.class), r.getLong("response_ms"), r.getTimestamp("checked_at").toInstant());
    public List<App> apps() { return db.query("SELECT * FROM apps ORDER BY id", APP); }
    public Optional<App> app(long id) { return db.query("SELECT * FROM apps WHERE id=?", APP, id).stream().findFirst(); }
    public App add(String name, String url, String user) {
        return db.queryForObject("INSERT INTO apps(name,health_url,created_by) VALUES (?,?,?) RETURNING *", APP, name, url, user);
    }
    public boolean delete(long id) { return db.update("DELETE FROM apps WHERE id=?", id) != 0; }
    public void save(Check c) {
        db.update("INSERT INTO health_checks(app_id,status,reason,http_status,response_ms,checked_at) VALUES (?,?,?,?,?,?)", c.appId(), c.status(), c.reason(), c.httpStatus(), c.responseMs(), Timestamp.from(c.checkedAt()));
    }
    public Optional<Check> latest(long id) {
        return db.query("SELECT * FROM health_checks WHERE app_id=? ORDER BY checked_at DESC,id DESC LIMIT 1", CHECK, id).stream().findFirst();
    }
    public List<Check> history(long id, int limit) {
        return db.query("SELECT * FROM health_checks WHERE app_id=? ORDER BY checked_at DESC,id DESC LIMIT ?", CHECK, id, limit);
    }
    public List<Check> range(long id, Instant from, Instant to) {
        // One observation at/before from plus every observation strictly inside the interval.
        return db.query("""
            SELECT * FROM (
              (SELECT * FROM health_checks WHERE app_id=? AND checked_at<=? ORDER BY checked_at DESC,id DESC LIMIT 1)
              UNION ALL
              (SELECT * FROM health_checks WHERE app_id=? AND checked_at>? AND checked_at<?)
            ) s ORDER BY checked_at,id
            """, CHECK, id, Timestamp.from(from), id, Timestamp.from(from), Timestamp.from(to));
    }
}
