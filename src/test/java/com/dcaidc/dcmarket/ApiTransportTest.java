package com.dcaidc.dcmarket;

import static org.junit.jupiter.api.Assertions.*;
import java.net.URI;
import java.net.ServerSocket;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

class ApiTransportTest {
    @Test void neverReplaysPaidSubmissionsOnAnImmediateRetryResponse() {
        try (TestApi server = new TestApi()) {
            server.enqueue(503, "unavailable", Collections.singletonMap("Retry-After", "0"));
            server.enqueue(200, "{\"data\":[]}");
            ApiException failure = assertThrows(ApiException.class, () -> server.client().images().generate("demo", "test"));
            assertEquals(503, failure.statusCode());
            assertTrue(server.client().models().list().has("data"));
            assertEquals("POST", server.take().method());
            assertEquals("GET", server.take().method());
        }
    }
    @Test void rejectsInvalidConfigurationBeforeSendingRequests() {
        for (String url : new String[] {"ftp://example.org", "/v1", "http://user@localhost/v1", "http://localhost/v1?q", "http://localhost/#f"}) {
            assertThrows(IllegalArgumentException.class, () -> DcMarket.builder().apiKey("demo").baseUrl(URI.create(url)).build());
        }
        assertThrows(IllegalArgumentException.class, () -> DcMarket.builder().apiKey("  ").build());
        for (Duration timeout : new Duration[]{Duration.ZERO, Duration.ofNanos(999), Duration.ofDays(50)}) {
            assertThrows(IllegalArgumentException.class, () -> DcMarket.builder().apiKey("demo").timeout(timeout).build());
        }
    }

    @Test void distinguishesInvalidJsonFromServiceErrorsAndSupportsRecovery() {
        try (TestApi server = new TestApi()) {
            for (String body : new String[] {"<html>", "", "[]", "42", "null"}) {
                server.enqueue(200, body);
                assertThrows(ProtocolException.class, () -> server.client().models().list());
            }
            for (String body : new String[] {"maintenance", "{\"error\":\"maintenance\"}", "{}", "{\"message\":\"maintenance\"}"}) {
                server.enqueue(503, body);
                ApiException e = assertThrows(ApiException.class, () -> server.client().models().list());
                assertEquals(503, e.statusCode());
                assertNull(e.code());
            }
            server.enqueue(200, "{\"data\":[]}");
            assertEquals(0, server.client().models().list().get("data").size());
        }
    }

    @Test void checksContentLocationWithoutFollowingRedirects() {
        try (TestApi server = new TestApi()) {
            for (int code : new int[] {301, 302, 303, 307, 308}) {
                server.enqueue(code, "", Collections.singletonMap("Location", "https://storage.example/download?sig=a"));
                assertEquals("storage.example", server.client().videos().contentUrl("id").getHost());
            }
            server.enqueue(302, "", Collections.singletonMap("Location", "/content/file"));
            assertEquals(server.baseUrl().resolve("/content/file"), server.client().videos().contentUrl("id"));
            for (String location : new String[]{"", "file:///tmp/v.mp4", "https://user@storage.example", "[bad"}) {
                server.enqueue(302, "", Collections.singletonMap("Location", location));
                assertThrows(ProtocolException.class, () -> server.client().videos().contentUrl("id"));
            }
            server.enqueue(200, "{}");
            assertThrows(ProtocolException.class, () -> server.client().videos().contentUrl("id"));
        }
    }

    @Test void reportsConnectionFailureAndRejectsRequestsAfterClose() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) { port = socket.getLocalPort(); }
        DcMarket dc = DcMarket.builder().apiKey("demo").baseUrl(URI.create("http://127.0.0.1:" + port + "/v1/")).build();
        try (DcMarket ignored = dc) {
            assertTrue(assertThrows(CompletionException.class, () -> dc.models().listAsync().join()).getCause() instanceof NetworkException);
        }
        assertThrows(IllegalStateException.class, () -> dc.models().list());
    }

    @Test void preservesInterruptionAndCancelsSynchronousWait() {
        CompletableFuture<String> pending = new CompletableFuture<>();
        Thread.currentThread().interrupt();
        try {
            assertThrows(NetworkException.class, () -> ApiTransport.await(pending));
            assertTrue(pending.isCancelled());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
