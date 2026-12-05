package com.dcaidc.dcmarket;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Collections;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

final class TestApi implements AutoCloseable {
    private final BlockingQueue<Reply> replies = new LinkedBlockingQueue<>();
    private final BlockingQueue<CapturedRequest> requests = new LinkedBlockingQueue<>();
    private final HttpServer server;
    private final DcMarket client;

    TestApi() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", exchange -> {
            try {
                requests.add(new CapturedRequest(exchange.getRequestMethod(), exchange.getRequestURI().toASCIIString(),
                        readBody(exchange.getRequestBody()),
                        exchange.getRequestHeaders()));
                Reply reply = replies.poll();
                if (reply == null) reply = new Reply(500, "Unexpected request", Collections.emptyMap());
                reply.headers.forEach((k,v) -> exchange.getResponseHeaders().set(k,v));
                byte[] bytes = reply.body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(reply.status, bytes.length);
                exchange.getResponseBody().write(bytes);
            } finally {
                exchange.close();
            }
        });
        server.start();
        client = DcMarket.builder().apiKey("test-key").baseUrl(baseUrl()).build();
    }

    private static String readBody(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) out.write(buffer, 0, count);
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    URI baseUrl() { return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1"); }
    DcMarket client() { return client; }
    void enqueue(int status, String body) { enqueue(status, body, Collections.emptyMap()); }
    void enqueue(int status, String body, Map<String,String> headers) { replies.add(new Reply(status, body, headers)); }
    CapturedRequest take() {
        try {
            CapturedRequest request = requests.poll(3, TimeUnit.SECONDS);
            if (request == null) throw new AssertionError("Timed out waiting for request");
            return request;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }
    @Override public void close() { client.close(); server.stop(0); }

    private static final class Reply {
        final int status;
        final String body;
        final Map<String,String> headers;
        Reply(int status, String body, Map<String,String> headers) {
            this.status = status;
            this.body = body;
            this.headers = headers;
        }
    }
}

final class CapturedRequest {
    private final String method;
    private final String path;
    private final String body;
    private final com.sun.net.httpserver.Headers headers;
    CapturedRequest(String method, String path, String body, com.sun.net.httpserver.Headers headers) {
        this.method = method;
        this.path = path;
        this.body = body;
        this.headers = headers;
    }
    String method() { return method; }
    String path() { return path; }
    String body() { return body; }
    String header(String key) { return headers.getFirst(key); }
}
