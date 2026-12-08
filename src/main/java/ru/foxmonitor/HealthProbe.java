package ru.foxmonitor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.time.Instant;
import static ru.foxmonitor.Models.*;

@Service
public class HealthProbe {
    private final HttpClient client;
    private final ObjectMapper json;
    private final Duration timeout;
    public HealthProbe(ObjectMapper json, @Value("${monitor.timeout}") long millis) {
        this.json = json; this.timeout = Duration.ofMillis(millis);
        this.client = HttpClient.newBuilder().connectTimeout(timeout).followRedirects(HttpClient.Redirect.NEVER).build();
    }
    public Check poll(App app) {
        long start = System.nanoTime();
        Integer code = null;
        ProbeClassifier.Result result;
        try {
            var req = HttpRequest.newBuilder(URI.create(app.healthUrl())).timeout(timeout).GET().build();
            var res = client.send(req, HttpResponse.BodyHandlers.ofString());
            code = res.statusCode();
            String status = null;
            try {
                JsonNode root = json.readTree(res.body());
                if (root != null && root.path("status").isTextual()) status = root.path("status").asText();
            } catch (IOException ignored) { /* classifier handles malformed JSON */ }
            result = ProbeClassifier.classify(code, status);
        } catch (HttpTimeoutException e) { result = new ProbeClassifier.Result("DOWN", "TIMEOUT"); }
          catch (IOException e) { result = new ProbeClassifier.Result("DOWN", "CONNECTION_ERROR"); }
          catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException("Probe interrupted", e); }
          catch (IllegalArgumentException e) { result = new ProbeClassifier.Result("DOWN", "INVALID_URL"); }
        return new Check(app.id(), result.status(), result.reason(), code, Duration.ofNanos(System.nanoTime()-start).toMillis(), Instant.now());
    }
}
