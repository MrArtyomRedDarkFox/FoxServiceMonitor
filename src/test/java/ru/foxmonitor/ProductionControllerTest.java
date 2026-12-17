package ru.foxmonitor;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProductionControllerTest {
    private final JdbcTemplate db = mock(JdbcTemplate.class);
    private final MonitorRepository repo = mock(MonitorRepository.class);
    private final ProductionController controller = new ProductionController(db, repo);
    private final Instant from = Instant.parse("2025-01-01T00:00:00Z");
    private final Instant to = from.plusSeconds(600);

    @Test void availabilityCallsParameterizedDatabaseFunction() {
        when(repo.app(1L)).thenReturn(Optional.of(new Models.App(1L,"Demo","http://demo:8081",from,"admin")));
        String sql = "SELECT * FROM public.calculate_uptime(?, ?, ?)";
        Map<String,Object> row = Map.of("uptime_percent",50,"complete_coverage",true);
        when(db.queryForMap(sql, 1L, Timestamp.from(from), Timestamp.from(to))).thenReturn(row);
        assertEquals(row, controller.availability(1L,from,to));
        verify(db).queryForMap(sql,1L,Timestamp.from(from),Timestamp.from(to));
    }

    @Test void invalidIntervalRejectedBeforeSql() {
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> controller.availability(1L,to,from)).getStatusCode().value());
        verifyNoInteractions(db,repo);
    }

    @Test void missingApplicationRejected() {
        when(repo.app(99L)).thenReturn(Optional.empty());
        assertEquals(404, assertThrows(ResponseStatusException.class,
            () -> controller.availability(99L,from,to)).getStatusCode().value());
        verifyNoInteractions(db);
    }

    @Test void limitsValidated() {
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> controller.audit(0)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
            () -> controller.backups(1001)).getStatusCode().value());
        verifyNoInteractions(db);
    }
}
