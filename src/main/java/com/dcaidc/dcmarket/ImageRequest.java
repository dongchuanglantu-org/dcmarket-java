package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Fluent parameters for generating or editing images. Build a request before submitting it. */
public final class ImageRequest {
    private final ObjectNode body = ApiTransport.object();
    private List<Path> files = Collections.emptyList();
    private Path maskFile;

    private ImageRequest(String model, String prompt) {
        body.put("model", text(model, "model")).put("prompt", text(prompt, "prompt"));
    }

    /** Starts an image request with the model ID and prompt. */
    public static ImageRequest of(String model, String prompt) {
        return new ImageRequest(model, prompt);
    }

    /** Sets the number of images to return. */
    public ImageRequest n(int value) {
        body.put("n", value);
        return this;
    }

    /** Sets a model-supported output size, such as {@code 1024x1024}. */
    public ImageRequest size(String value) { return option("size", value); }
    /** Sets the quality level accepted by the model. */
    public ImageRequest quality(String value) { return option("quality", value); }
    /** Requests {@code url} or {@code b64_json} results. */
    public ImageRequest responseFormat(String value) { return option("response_format", value); }
    /** Sets the style for image generation. */
    public ImageRequest style(String value) { return option("style", value); }
    /** Sets the background mode. */
    public ImageRequest background(String value) { return option("background", value); }
    /** Sets the image encoding, such as {@code png} or {@code jpeg}. */
    public ImageRequest outputFormat(String value) { return option("output_format", value); }
    /** Sets output compression for a supported format. */
    public ImageRequest outputCompression(int value) {
        body.put("output_compression", value);
        return this;
    }
    /** Sets the moderation level for image generation. */
    public ImageRequest moderation(String value) { return option("moderation", value); }
    /** Provides the end user identifier. */
    public ImageRequest user(String value) { return option("user", value); }
    /** Enables or disables a watermark. */
    public ImageRequest watermark(boolean value) {
        body.put("watermark", value);
        return this;
    }

    /** Uses one remote URL, data URI or base64-encoded image for editing. */
    public ImageRequest image(String value) {
        option("image", value);
        files = Collections.emptyList();
        return this;
    }

    /** Uses an ordered list of image URLs, data URIs or base64 strings for editing. */
    public ImageRequest images(List<String> values) {
        if (values.isEmpty()) throw new IllegalArgumentException("images must not be empty");
        ArrayNode array = body.arrayNode();
        values.forEach(value -> array.add(text(value, "image")));
        body.set("image", array);
        files = Collections.emptyList();
        return this;
    }

    /** Uploads a local reference image for editing. */
    public ImageRequest image(Path value) { return files(Collections.singletonList(value)); }

    /** Uploads an ordered list of local images, with one multipart field per image. */
    public ImageRequest files(List<Path> values) {
        if (values.isEmpty()) throw new IllegalArgumentException("files must not be empty");
        List<Path> copy = new ArrayList<>(values);
        copy.forEach(path -> Objects.requireNonNull(path, "image"));
        files = Collections.unmodifiableList(copy);
        body.remove("image");
        return this;
    }

    /** Supplies a mask for URL/base64 input. */
    public ImageRequest mask(String value) {
        option("mask", value);
        maskFile = null;
        return this;
    }

    /** Uploads a mask for local file input. */
    public ImageRequest mask(Path value) {
        maskFile = Objects.requireNonNull(value, "mask");
        body.remove("mask");
        return this;
    }

    ObjectNode generateBody() {
        if (body.has("image") || body.has("mask") || !files.isEmpty() || maskFile != null) {
            throw new IllegalArgumentException("Use edit() to supply reference images or a mask");
        }
        return body.deepCopy();
    }

    ObjectNode editBody() {
        if (files.isEmpty() && !body.has("image")) {
            throw new IllegalArgumentException("edit() requires at least one image");
        }
        if ((files.isEmpty() && maskFile != null) || (!files.isEmpty() && body.has("mask"))) {
            throw new IllegalArgumentException("Use the same reference type for the images and mask");
        }
        return body.deepCopy();
    }

    List<Path> localImages() { return files; }
    Path localMask() { return maskFile; }

    private ImageRequest option(String name, String value) {
        body.put(name, text(value, name));
        return this;
    }

    private static String text(String value, String name) {
        if (value == null || value.codePoints().allMatch(Character::isWhitespace)) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }
}
