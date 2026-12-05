package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.JsonNode;

import java.net.URI;
import java.util.concurrent.CompletableFuture;

/** Unified video submission, task lookup and signed content URLs. */
public final class Videos {
    private final ApiTransport api;

    Videos(ApiTransport api) { this.api = api; }

    /** Submits one video generation task. */
    public VideoTask generate(VideoRequest request) { return ApiTransport.await(generateAsync(request)); }

    /** Submits one video generation task asynchronously. */
    public CompletableFuture<VideoTask> generateAsync(VideoRequest request) { return submit("videos", request); }

    /** Submits an edit using a prompt and a source video. */
    public VideoTask edit(VideoRequest request) { return ApiTransport.await(editAsync(request)); }

    /** Submits a video edit asynchronously. */
    public CompletableFuture<VideoTask> editAsync(VideoRequest request) { return submit("videos/edits", request); }

    /** Submits an extension using a prompt and a source video. */
    public VideoTask extend(VideoRequest request) { return ApiTransport.await(extendAsync(request)); }

    /** Submits a video extension asynchronously. */
    public CompletableFuture<VideoTask> extendAsync(VideoRequest request) { return submit("videos/extensions", request); }

    private CompletableFuture<VideoTask> submit(String path, VideoRequest request) {
        ObjectNode body = request.body();
        return api.post(path, body).thenApply(raw -> new VideoTask(this, raw, null));
    }

    /** Looks up a task by its platform ID. */
    public VideoTask get(String id) { return ApiTransport.await(getAsync(id)); }

    /** Looks up a task asynchronously, retaining all server metadata. */
    public CompletableFuture<VideoTask> getAsync(String id) {
        CompletableFuture<JsonNode> request = api.get("videos/" + ApiTransport.segment(id));
        CompletableFuture<VideoTask> snapshot = request.thenApply(raw -> new VideoTask(this, raw, id));
        snapshot.whenComplete((task, error) -> {
            if (snapshot.isCancelled()) request.cancel(false);
        });
        return snapshot;
    }

    /** Gets a signed download URL. Download it with a client without platform credentials. */
    public URI contentUrl(String id) { return ApiTransport.await(contentUrlAsync(id)); }

    /** Gets the signed download URL asynchronously. */
    public CompletableFuture<URI> contentUrlAsync(String id) {
        return api.redirect("videos/" + ApiTransport.segment(id) + "/content");
    }
}
