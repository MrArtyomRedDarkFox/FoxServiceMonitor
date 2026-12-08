package ru.foxmonitor;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.net.URI;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import static ru.foxmonitor.Models.*;

@RestController
@RequestMapping("/api")
public class MonitorController {
    private final MonitorRepository repo;
    public MonitorController(MonitorRepository repo) { this.repo=repo; }
    public record AddApp(@NotBlank @Size(max=100) String name, @NotBlank @Size(max=2048) String healthUrl) {}
    @PostMapping("/admin/apps") @ResponseStatus(HttpStatus.CREATED)
    public App add(@Valid @RequestBody AddApp request, Principal principal) {
        try {
            URI u = URI.create(request.healthUrl());
            if (!List.of("http","https").contains(u.getScheme()) || u.getHost()==null || u.getUserInfo()!=null || u.getFragment()!=null)
                throw new IllegalArgumentException();
        } catch (IllegalArgumentException | NullPointerException e) { throw bad("healthUrl must be an HTTP(S) URL without credentials or fragment"); }
        try { return repo.add(request.name().strip(), request.healthUrl(), principal.getName()); }
        catch (DuplicateKeyException e) { throw new ResponseStatusException(HttpStatus.CONFLICT,"App name already exists"); }
    }
    @GetMapping("/apps") public List<App> list() { return repo.apps(); }
    @DeleteMapping("/admin/apps/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) { if (!repo.delete(id)) throw missing(); }
    @GetMapping("/apps/{id}/health") public Map<String,Object> health(@PathVariable long id) {
        requireApp(id);
        return repo.latest(id).<Map<String,Object>>map(c -> Map.of("status",c.status(),"details",c))
            .orElseGet(() -> Map.of("status","UNKNOWN","details",Map.of("reason","NO_CHECKS")));
    }
    @GetMapping("/apps/{id}/checks") public List<Check> history(@PathVariable long id,@RequestParam(defaultValue="100") int limit) {
        requireApp(id); if(limit<1 || limit>1000) throw bad("limit must be 1..1000"); return repo.history(id,limit);
    }
    @GetMapping("/stats/uptime") public Statistics uptime(@RequestParam long appId,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to) { return stats(appId,from,to); }
    @GetMapping("/stats/downtimes") public List<Outage> downtimes(@RequestParam long appId,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant from,
        @RequestParam @DateTimeFormat(iso=DateTimeFormat.ISO.DATE_TIME) Instant to) { return stats(appId,from,to).downtimes(); }
    private Statistics stats(long id, Instant from, Instant to) {
        requireApp(id);
        if (!from.isBefore(to) || to.isAfter(Instant.now()) || Duration.between(from,to).compareTo(Duration.ofDays(31))>0)
            throw bad("Require from < to <= now and interval <= 31 days");
        return StatisticsCalculator.calculate(id,from,to,repo.range(id,from,to));
    }
    private void requireApp(long id) { if(repo.app(id).isEmpty()) throw missing(); }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"App not found"); }
    private static ResponseStatusException bad(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,message); }
}
