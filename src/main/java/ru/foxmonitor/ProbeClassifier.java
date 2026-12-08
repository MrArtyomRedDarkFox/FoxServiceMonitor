package ru.foxmonitor;

/** Classification independent of network and framework. */
public final class ProbeClassifier {
    private ProbeClassifier() {}
    public record Result(String status, String reason) {}
    public static Result classify(int code, String status) {
        // Actuator returns HTTP 503 for a valid DOWN response.
        if ("DOWN".equals(status) && (code >= 200 && code < 300 || code == 503)) return new Result("DOWN", "SERVICE_DOWN");
        if (code >= 500) return new Result("DOWN", "HTTP_5XX");
        if (code < 200 || code >= 300) return new Result("DOWN", "HTTP_ERROR");
        if ("UP".equals(status)) return new Result("UP", "OK");
        return new Result("DOWN", "INVALID_RESPONSE");
    }
}
