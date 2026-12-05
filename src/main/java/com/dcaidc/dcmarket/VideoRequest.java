package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Objects;

/**
 * Immutable input to a video generation, edit or extension. Specify only the
 * fields supported by the selected model and operation. Media URLs must remain
 * accessible to the platform while the task is running.
 */
public final class VideoRequest {
    private final ObjectNode body;

    private VideoRequest(ObjectNode body) { this.body = body.deepCopy(); }

    /** Starts a request for a platform model available to the account. */
    public static Builder builder(String model) { return new Builder(model); }

    ObjectNode body() { return body.deepCopy(); }

    /** Builder for the unified video request fields. */
    public static final class Builder {
        private final ObjectNode fields = ApiTransport.object();
        private ObjectNode extras = ApiTransport.object();

        private Builder(String model) { fields.put("model", text(model, "model")); }

        private static String text(String value, String name) {
            if (value == null || value.trim().isEmpty()) {
                throw new IllegalArgumentException(name + " must be nonempty");
            }
            return value;
        }

        /** Describes the scene or the change to make. */
        public Builder prompt(String value) { fields.put("prompt", text(value, "prompt")); return this; }

        /** Sets the duration in seconds. For extension this is the additional time. */
        public Builder duration(int seconds) { fields.put("duration", seconds); return this; }

        /** Sets a standard resolution. */
        public Builder resolution(Resolution value) { return resolution(value.value()); }

        /** Sets a model-specific resolution such as 720p. */
        public Builder resolution(String value) { fields.put("resolution", text(value, "resolution")); return this; }

        /** Sets a standard aspect ratio. */
        public Builder aspectRatio(AspectRatio value) { return aspectRatio(value.value()); }

        /** Sets a model-specific aspect ratio such as 9:16. */
        public Builder aspectRatio(String value) { fields.put("aspect_ratio", text(value, "aspect ratio")); return this; }

        /** Sets the target dimensions, for example 1280x720. */
        public Builder size(String value) { fields.put("size", text(value, "size")); return this; }

        /** Supplies the first frame as an image URL or supported image data URI. */
        public Builder firstFrameImage(String value) { fields.put("first_frame_image", text(value, "first frame")); return this; }

        /** Supplies the last frame as an image URL or supported image data URI. */
        public Builder lastFrameImage(String value) { fields.put("last_frame_image", text(value, "last frame")); return this; }

        /** Supplies the source video URL for an edit or extension. */
        public Builder video(String url) { fields.putObject("video").put("url", text(url, "video")); return this; }

        /** Supplies reference image URLs in prompt order. */
        public Builder referenceImages(List<String> urls) { return references("reference_images", urls); }

        /** Supplies reference video URLs in prompt order. */
        public Builder referenceVideos(List<String> urls) { return references("reference_videos", urls); }

        /** Supplies reference audio URLs in prompt order. */
        public Builder referenceAudios(List<String> urls) { return references("reference_audios", urls); }

        private Builder references(String name, List<String> urls) {
            ArrayNode refs = fields.arrayNode();
            for (String url : Objects.requireNonNull(urls, name)) {
                refs.addObject().put("url", text(url, name));
            }
            fields.set(name, refs);
            return this;
        }

        /** Requests or disables output audio where supported. */
        public Builder generateAudio(boolean value) { fields.put("generate_audio", value); return this; }

        /** Sets a repeatable seed where supported. */
        public Builder seed(long value) { fields.put("seed", value); return this; }

        /** Requests or disables watermarking where supported. */
        public Builder watermark(boolean value) { fields.put("watermark", value); return this; }

        /** Supplies provider metadata. */
        public Builder metadata(ObjectNode value) { fields.set("metadata", value.deepCopy()); return this; }

        /** References an existing draft task. */
        public Builder draftTask(String id) { fields.put("draft_task", text(id, "draft task")); return this; }

        /** Supplies a structured draft reference as required by the provider. */
        public Builder draftTask(JsonNode value) { fields.set("draft_task", value.deepCopy()); return this; }

        /** Supplies additional top-level fields, including native content or structured media. */
        public Builder extraBody(ObjectNode value) { extras = value.deepCopy(); return this; }

        /** Takes a snapshot. Duplicate fields in extraBody are rejected. */
        public VideoRequest build() {
            ObjectNode body = fields.deepCopy();
            extras.fields().forEachRemaining(entry -> {
                if (body.has(entry.getKey())) {
                    throw new IllegalArgumentException("extraBody duplicates field " + entry.getKey());
                }
                body.set(entry.getKey(), entry.getValue());
            });
            return new VideoRequest(body);
        }
    }
}
