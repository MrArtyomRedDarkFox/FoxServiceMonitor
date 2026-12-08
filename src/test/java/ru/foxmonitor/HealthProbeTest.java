package ru.foxmonitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static ru.foxmonitor.Models.*;

class HealthProbeTest {
    @Test void realHttpResponsesAndTimeout() throws Exception {
        HttpServer s=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        s.createContext("/", ex -> {
            String path=ex.getRequestURI().getPath();
            int code=200;
            String body="{\"status\":\"UP\"}";
            if(path.equals("/down")) { code=503; body="{\"status\":\"DOWN\"}"; }
            if(path.equals("/error")) { code=500; body="oops"; }
            if(path.equals("/invalid")) body="oops";
            if(path.equals("/slow")) try { Thread.sleep(2000); } catch(InterruptedException e) { Thread.currentThread().interrupt(); }
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
            try { ex.sendResponseHeaders(code,bytes.length); ex.getResponseBody().write(bytes); } finally { ex.close(); }
        });
        s.start();
        String base="http://127.0.0.1:"+s.getAddress().getPort();
        HealthProbe probe=new HealthProbe(new ObjectMapper(),500);
        try {
            assertEquals("UP",probe.poll(app(base+"/up")).status());
            assertEquals("SERVICE_DOWN",probe.poll(app(base+"/down")).reason());
            assertEquals("HTTP_5XX",probe.poll(app(base+"/error")).reason());
            assertEquals("INVALID_RESPONSE",probe.poll(app(base+"/invalid")).reason());
            assertEquals("TIMEOUT",probe.poll(app(base+"/slow")).reason());
        } finally { s.stop(0); }
        assertEquals("CONNECTION_ERROR",probe.poll(app(base+"/up")).reason());
    }
    private App app(String url) { return new App(1,"demo",url,Instant.now(),"admin"); }
}
