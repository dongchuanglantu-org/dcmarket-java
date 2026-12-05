package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.CompletableFuture;

/** Read the models available to the current API key. */
public final class Models {
    private final ApiTransport api;

    Models(ApiTransport api) {
        this.api = api;
    }

    /** Returns the catalog, including the server's {@code data} array and other fields. */
    public JsonNode list() {
        return ApiTransport.await(listAsync());
    }

    /** Asynchronously returns the catalog available to this key. */
    public CompletableFuture<JsonNode> listAsync() {
        return api.get("models");
    }

    /** Returns the model identified by a single, unescaped platform model ID. */
    public JsonNode get(String modelId) {
        return ApiTransport.await(getAsync(modelId));
    }

    /** Asynchronously returns the model identified by a single, unescaped platform model ID. */
    public CompletableFuture<JsonNode> getAsync(String modelId) {
        return api.get("models/" + ApiTransport.segment(modelId));
    }
}
