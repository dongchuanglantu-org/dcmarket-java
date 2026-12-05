package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;

/** Generate and edit images using the platform's unified image endpoints. */
public final class Images {
    private final ApiTransport api;

    Images(ApiTransport api) { this.api = api; }

    /** Generates a single image using the model's defaults. */
    public ImageResult generate(String model, String prompt) {
        return generate(ImageRequest.of(model, prompt));
    }

    /** Generates images with the supplied options. */
    public ImageResult generate(ImageRequest request) {
        return ApiTransport.await(generateAsync(request));
    }

    /** Asynchronously generates a single image using the model's defaults. */
    public CompletableFuture<ImageResult> generateAsync(String model, String prompt) {
        return generateAsync(ImageRequest.of(model, prompt));
    }

    /** Asynchronously generates images with the supplied options. */
    public CompletableFuture<ImageResult> generateAsync(ImageRequest request) {
        return api.post("images/generations", request.generateBody()).thenApply(ImageResult::new);
    }

    /** Edits images supplied as URL/base64 references or local files. */
    public ImageResult edit(ImageRequest request) {
        return ApiTransport.await(editAsync(request));
    }

    /** Asynchronously edits images. Local images and masks are streamed from disk. */
    public CompletableFuture<ImageResult> editAsync(ImageRequest request) {
        ObjectNode body = request.editBody();
        if (request.localImages().isEmpty()) {
            return api.post("images/edits", body).thenApply(ImageResult::new);
        }
        try {
            MultipartBody.Builder upload = new MultipartBody.Builder().setType(MultipartBody.FORM);
            body.fields().forEachRemaining(field -> upload.addFormDataPart(field.getKey(), field.getValue().asText()));
            for (Path file : request.localImages()) addFile(upload, "image", file);
            if (request.localMask() != null) addFile(upload, "mask", request.localMask());
            return api.post("images/edits", upload.build()).thenApply(ImageResult::new);
        } catch (IOException failure) {
            CompletableFuture<ImageResult> result = new CompletableFuture<>();
            result.completeExceptionally(new UncheckedIOException("Cannot prepare image upload", failure));
            return result;
        }
    }

    private static void addFile(MultipartBody.Builder upload, String field, Path path) throws IOException {
        if (!Files.isRegularFile(path)) throw new IOException("Expected a regular image file: " + path);
        if (Files.size(path) == 0) throw new IllegalArgumentException("Empty image file: " + path);
        String filename = path.getFileName().toString();
        String mime;
        switch (filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)) {
            case "png": mime = "image/png"; break;
            case "jpg":
            case "jpeg": mime = "image/jpeg"; break;
            case "webp": mime = "image/webp"; break;
            case "gif": mime = "image/gif"; break;
            default: mime = Files.probeContentType(path);
        }
        MediaType type = MediaType.get(mime == null ? "application/octet-stream" : mime);
        upload.addFormDataPart(field, filename, RequestBody.create(path.toFile(), type));
    }
}
