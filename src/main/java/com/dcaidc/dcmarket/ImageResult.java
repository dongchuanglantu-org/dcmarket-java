package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Images returned by a synchronous or asynchronous image request. */
public final class ImageResult {
    /** One image's URL or base64 content and optional MIME type. */
    public static final class ImageData {
        private final String url;
        private final String b64Json;
        private final String mimeType;

        private ImageData(JsonNode node) {
            url = node.path("url").textValue();
            b64Json = node.path("b64_json").textValue();
            mimeType = node.path("mime_type").textValue();
            if ((url == null || url.isEmpty()) && (b64Json == null || b64Json.isEmpty())) {
                throw new ProtocolException("Image data item has no URL or base64 content");
            }
        }

        /** Returns the image URL, or null for a base64-only result. */
        public String url() { return url; }
        /** Returns the base64 content, or null for a URL-only result. */
        public String b64Json() { return b64Json; }
        /** Returns the MIME type if provided by the API. */
        public String mimeType() { return mimeType; }
    }

    private final JsonNode raw;
    private final List<ImageData> data;

    ImageResult(JsonNode response) {
        raw = response;
        JsonNode items = response.path("data");
        if (!items.isArray() || items.size() == 0) {
            throw new ProtocolException("Image response has no data array or images");
        }
        List<ImageData> images = new ArrayList<>();
        items.forEach(node -> images.add(new ImageData(node)));
        data = Collections.unmodifiableList(images);
    }

    /** Returns the images in their original order. */
    public List<ImageData> data() { return data; }
    /** Returns the full JSON response, including usage and model-specific fields. */
    public JsonNode raw() { return raw; }
}
