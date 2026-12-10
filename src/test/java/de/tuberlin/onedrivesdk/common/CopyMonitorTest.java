/*
 * Copyright (c) 2026 by Naohide Sano, All rights reserved.
 *
 * Programmed by Naohide Sano
 */

package de.tuberlin.onedrivesdk.common;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import de.tuberlin.onedrivesdk.OneDriveException;
import okhttp3.OkHttpClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;


/**
 * {@link CopyMonitor} w/ a local fake server.
 */
class CopyMonitorTest {

    HttpServer server;
    String base;
    CopyMonitor monitor;
    AtomicInteger polls = new AtomicInteger();
    AtomicReference<String> auth = new AtomicReference<>();

    @BeforeEach
    void setup() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.start();
        base = "http://localhost:" + server.getAddress().getPort();
        monitor = new CopyMonitor(new OkHttpClient(), 2000, 1);
    }

    @AfterEach
    void teardown() {
        server.stop(0);
    }

    /** responses for each poll, the last one repeats */
    void serve(List<Object[]> responses) {
        server.createContext("/monitor", ex -> {
            if (ex.getRequestHeaders().getFirst("Authorization") != null) auth.set("sent");
            Object[] r = responses.get(Math.min(polls.getAndIncrement(), responses.size() - 1));
            if (r.length > 2) ex.getResponseHeaders().add((String) r[2], (String) r[3]);
            respond(ex, (int) r[0], (String) r[1]);
        });
    }

    static void respond(HttpExchange ex, int code, String json) throws IOException {
        byte[] b = json == null ? new byte[0] : json.getBytes(StandardCharsets.UTF_8);
        ex.sendResponseHeaders(code, b.length == 0 ? -1 : b.length);
        if (b.length > 0) try (OutputStream os = ex.getResponseBody()) { os.write(b); }
        ex.close();
    }

    @Test
    void completedWithResourceId() throws Exception {
        serve(List.of(new Object[] {202, "{\"status\":\"inProgress\",\"percentageComplete\":50}"},
                      new Object[] {200, "{\"status\":\"completed\",\"resourceId\":\"new\"}"}));
        CopyMonitor.Result result = monitor.monitor(base + "/monitor");
        assertEquals("new", result.resourceId);
        assertEquals(2, polls.get());
        assertNull(auth.get());
    }

    @Test
    void seeOtherIsNotFollowed() throws Exception {
        serve(List.of(new Object[] {202, "{\"status\":\"inProgress\"}"},
                      new Object[] {303, null, "Location", "https://example.com/drive/items/new"}));
        CopyMonitor.Result result = monitor.monitor(base + "/monitor");
        assertEquals("https://example.com/drive/items/new", result.location);
    }

    @Test
    void redirectedItem() throws Exception {
        serve(List.<Object[]>of(new Object[] {200, "{\"id\":\"new\",\"name\":\"copy.bin\"}"}));
        CopyMonitor.Result result = monitor.monitor(base + "/monitor");
        assertNotNull(result.itemJson);
    }

    @Test
    void failed() {
        serve(List.of(new Object[] {202, "{\"status\":\"inProgress\"}"},
                      new Object[] {200, "{\"status\":\"failed\"}"}));
        OneDriveException e = assertThrows(OneDriveException.class, () -> monitor.monitor(base + "/monitor"));
        assertTrue(e.getMessage().contains("failed"), e.getMessage());
    }

    @Test
    void failedIn202() {
        serve(List.<Object[]>of(new Object[] {202, "{\"status\":\"deleteFailed\"}"}));
        assertThrows(OneDriveException.class, () -> monitor.monitor(base + "/monitor"));
    }

    @Test
    void clientError() {
        serve(List.<Object[]>of(new Object[] {404, "{\"error\":{\"code\":\"itemNotFound\"}}"}));
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () ->
                assertThrows(OneDriveException.class, () -> monitor.monitor(base + "/monitor")));
        assertEquals(1, polls.get());
    }

    @Test
    void unexpected200() {
        serve(List.<Object[]>of(new Object[] {200, "{\"foo\":\"bar\"}"}));
        assertThrows(OneDriveException.class, () -> monitor.monitor(base + "/monitor"));
    }

    @Test
    void timeout() {
        serve(List.<Object[]>of(new Object[] {503, null}));
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(15), () -> {
            OneDriveException e = assertThrows(OneDriveException.class, () -> monitor.monitor(base + "/monitor"));
            assertTrue(e.getMessage().contains("timed out"), e.getMessage());
        });
        assertTrue(polls.get() > 1);
    }

    @Test
    void interrupted() throws Exception {
        serve(List.<Object[]>of(new Object[] {202, "{\"status\":\"inProgress\"}"}));
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread t = new Thread(() -> {
            try {
                new CopyMonitor(new OkHttpClient(), 60_000, 500).monitor(base + "/monitor");
            } catch (Throwable e) {
                error.set(e);
            }
        });
        t.start();
        Thread.sleep(100);
        t.interrupt();
        t.join(5000);
        assertTrue(error.get() instanceof OneDriveException, String.valueOf(error.get()));
    }
}
