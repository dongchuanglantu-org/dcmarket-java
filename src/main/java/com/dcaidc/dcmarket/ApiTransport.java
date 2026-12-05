package com.dcaidc.dcmarket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.URLEncoder;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.BufferedSink;

final class ApiTransport {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final MediaType JSON_TYPE = MediaType.get("application/json; charset=utf-8");
    private final OkHttpClient client;
    private final URI base;
    private final String bearer;
    private volatile boolean closed;

    ApiTransport(URI baseUrl, String key, Duration timeout) {
        if (!isHttp(baseUrl) || baseUrl.getRawQuery() != null || baseUrl.getRawFragment() != null) {
            throw new IllegalArgumentException("baseUrl must be an absolute HTTP(S) URI without credentials, query or fragment");
        }
        if (key == null || key.trim().isEmpty()) throw new IllegalArgumentException("Set DCMARKET_API_KEY or supply apiKey");
        if (timeout.compareTo(Duration.ofMillis(1)) < 0 || timeout.compareTo(Duration.ofMillis(Integer.MAX_VALUE)) > 0) {
            throw new IllegalArgumentException("timeout must be between 1 and 2147483647 milliseconds");
        }
        String prefix = baseUrl.toASCIIString();
        base = URI.create(prefix.endsWith("/") ? prefix : prefix + "/");
        bearer = "Bearer " + key.trim();
        long millis = timeout.toMillis();
        client = new OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).callTimeout(millis, TimeUnit.MILLISECONDS)
                .connectTimeout(millis, TimeUnit.MILLISECONDS).readTimeout(millis, TimeUnit.MILLISECONDS)
                .writeTimeout(millis, TimeUnit.MILLISECONDS).build();
    }

    static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException ex) {
            throw new AssertionError(ex);
        }
    }

    static String segment(String value) {
        if (value == null || value.trim().isEmpty() || value.equals(".") || value.equals("..")
                || value.contains("/") || value.contains("\\")) {
            throw new IllegalArgumentException("Expected one nonempty path segment");
        }
        return encode(value);
    }

    static ObjectNode object() { return JSON.createObjectNode(); }

    private static boolean isHttp(URI url) {
        return url != null && ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()))
                && url.getHost() != null && url.getRawUserInfo() == null;
    }

    private Request.Builder request(String path) {
        if (closed) throw new IllegalStateException("DC Market client is closed");
        return new Request.Builder().url(base.resolve(path).toASCIIString())
                .header("Authorization", bearer).header("Accept", "application/json");
    }

    private interface Reader<T> { T read(Response response) throws IOException; }

    private <T> CompletableFuture<T> send(Request request, Reader<T> reader) {
        Call call = client.newCall(request);
        CompletableFuture<T> result = new CompletableFuture<>();
        result.whenComplete((value, error) -> { if (result.isCancelled()) call.cancel(); });
        call.enqueue(new Callback() {
            @Override public void onFailure(Call ignored, IOException cause) {
                result.completeExceptionally(new NetworkException(request.method() + " request failed", cause));
            }

            @Override public void onResponse(Call ignored, Response response) {
                try (Response closeable = response) {
                    result.complete(reader.read(closeable));
                } catch (IOException cause) {
                    result.completeExceptionally(new NetworkException("Could not read API response", cause));
                } catch (RuntimeException cause) {
                    result.completeExceptionally(cause);
                }
            }
        });
        return result;
    }

    CompletableFuture<JsonNode> get(String path) {
        return send(request(path).build(), ApiTransport::readObject);
    }

    CompletableFuture<JsonNode> post(String path, ObjectNode json) {
        return post(path, RequestBody.create(json.toString(), JSON_TYPE));
    }

    CompletableFuture<JsonNode> post(String path, RequestBody body) {
        // Media submissions can incur charges. Even an HTTP follow-up must not replay the body.
        RequestBody singleSubmission = new RequestBody() {
            @Override public boolean isOneShot() { return true; }
            @Override public MediaType contentType() { return body.contentType(); }
            @Override public long contentLength() throws IOException { return body.contentLength(); }
            @Override public void writeTo(BufferedSink sink) throws IOException { body.writeTo(sink); }
        };
        return send(request(path).post(singleSubmission).build(), ApiTransport::readObject);
    }

    CompletableFuture<URI> redirect(String path) {
        return send(request(path).build(), response -> {
            int status = response.code();
            if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                checkStatus(response);
                throw new ProtocolException("Expected a redirect for video content");
            }
            String location = response.header("Location");
            if (location == null || location.trim().isEmpty()) throw new ProtocolException("Missing video content Location");
            try {
                URI url = response.request().url().uri().resolve(location);
                if (isHttp(url)) return url;
            } catch (IllegalArgumentException ex) {
                throw new ProtocolException("Invalid video content Location", ex);
            }
            throw new ProtocolException("Expected an HTTP(S) video content URL");
        });
    }

    private static JsonNode readObject(Response response) throws IOException {
        checkStatus(response);
        ResponseBody body = response.body();
        if (body == null) throw new ProtocolException("Expected a JSON object");
        try {
            JsonNode result = JSON.readTree(body.byteStream());
            if (result != null && result.isObject()) return result;
        } catch (JsonProcessingException ex) {
            throw new ProtocolException("Invalid JSON response", ex);
        }
        throw new ProtocolException("Expected a JSON object");
    }

    private static void checkStatus(Response response) throws IOException {
        int status = response.code();
        if (status >= 200 && status < 300) return;
        String message = "HTTP " + status;
        String code = null;
        try {
            ResponseBody content = response.body();
            JsonNode body = content == null ? null : JSON.readTree(content.byteStream());
            if (body != null && body.isObject()) {
                JsonNode err = body.has("error") ? body.get("error") : body;
                JsonNode detail = err.isTextual() ? err : err.path("message");
                if (detail.isTextual() && !detail.asText().trim().isEmpty()) message = detail.asText();
                code = err.path("code").asText(null);
            }
        } catch (JsonProcessingException ignored) {
            // Proxies may return HTML. The HTTP status and request ID are still useful.
        }
        throw new ApiException(status, message, code, response.header("x-request-id"));
    }

    void close() {
        closed = true;
        client.dispatcher().cancelAll();
        client.dispatcher().executorService().shutdown();
        client.connectionPool().evictAll();
    }

    static <T> T await(CompletableFuture<T> result) {
        try {
            return result.get();
        } catch (InterruptedException ex) {
            result.cancel(false);
            Thread.currentThread().interrupt();
            throw new NetworkException("Interrupted while waiting for the API", ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            while (cause instanceof CompletionException && cause.getCause() != null) cause = cause.getCause();
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            throw new DcMarketException("API request failed", cause);
        }
    }
}
