package com.dcaidc.dcmarket;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ImagesTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String OK = "{\"data\":[{\"url\":\"https://media.test/image.png\"}],\"usage\":{\"n\":1}}";

    @Test void generatesJsonWithAllOptionsAndReadsUrlOrBase64() throws Exception {
        try (TestApi server = new TestApi()) {
            String body = "{\"data\":[{\"url\":\"https://media.test/image.png\"},"
                    + "{\"b64_json\":\"YWJj\",\"mime_type\":\"image/png\"}],\"usage\":{\"n\":2}}";
            server.enqueue(200, body);
            ImageResult result = server.client().images().generate(ImageRequest.of("image-model", "draw")
                    .n(2).responseFormat("b64_json").style("natural").moderation("auto")
                    .outputCompression(0).watermark(false).quality("high").outputFormat("png")
                    .user("user").size("1024x1024").background("opaque"));
            assertEquals(JSON.readTree(body), result.raw());
            assertEquals("https://media.test/image.png", result.data().get(0).url());
            assertNull(result.data().get(0).b64Json());
            assertEquals("YWJj", result.data().get(1).b64Json());
            assertEquals("image/png", result.data().get(1).mimeType());
            assertNull(result.data().get(1).url());
            CapturedRequest request = server.take();
            assertEquals("POST", request.method());
            assertEquals("/v1/images/generations", request.path());
            assertEquals("Bearer test-key", request.header("Authorization"));
            assertEquals(JSON.readTree("{\"model\":\"image-model\",\"prompt\":\"draw\",\"n\":2,"
                    + "\"response_format\":\"b64_json\",\"style\":\"natural\",\"moderation\":\"auto\","
                    + "\"output_compression\":0,\"watermark\":false,\"quality\":\"high\","
                    + "\"output_format\":\"png\",\"user\":\"user\",\"size\":\"1024x1024\",\"background\":\"opaque\"}"),
                    JSON.readTree(request.body()));
        }
    }

    @Test void preservesSingleReferenceAndOrderedJsonList() throws Exception {
        try (TestApi server = new TestApi()) {
            Images images = server.client().images();
            server.enqueue(200, OK);
            images.edit(ImageRequest.of("m", "p").image("YWJj"));
            CapturedRequest first = server.take();
            assertEquals("/v1/images/edits", first.path());
            assertEquals("YWJj", JSON.readTree(first.body()).get("image").textValue());
            server.enqueue(200, OK);
            images.editAsync(ImageRequest.of("m", "p").images(Arrays.asList("https://example.test/a", "data:image/png;base64,Yg=="))
                    .mask("bWFzaw==")).get(5, TimeUnit.SECONDS);
            JsonNode body = JSON.readTree(server.take().body());
            assertEquals("bWFzaw==", body.get("mask").textValue());
            assertEquals(JSON.readTree("[\"https://example.test/a\",\"data:image/png;base64,Yg==\"]"), body.get("image"));
        }
    }

    @Test void uploadsOrderedFilesAndMaskWithCorrectLength(@TempDir Path dir) throws Exception {
        byte[] large = new byte[100 * 1024];
        Arrays.fill(large, (byte) 'z');
        Path first = Files.write(dir.resolve("first\".png"), large);
        Path second = Files.write(dir.resolve("second.jpg"), "binary-second".getBytes(StandardCharsets.UTF_8));
        Path mask = Files.write(dir.resolve("mask.png"), "binary-mask".getBytes(StandardCharsets.UTF_8));
        try (TestApi server = new TestApi()) {
            server.enqueue(200, OK);
            ImageResult result = server.client().images().editAsync(ImageRequest.of("m", "修图")
                    .files(Arrays.asList(first, second)).mask(mask).outputCompression(0).watermark(false))
                    .get(5, TimeUnit.SECONDS);
            assertNotNull(result.data().get(0).url());
            CapturedRequest request = server.take();
            assertEquals("/v1/images/edits", request.path());
            assertEquals("Bearer test-key", request.header("Authorization"));
            String contentType = request.header("Content-Type");
            assertTrue(contentType.startsWith("multipart/form-data; boundary="));
            String boundary = contentType.substring(contentType.lastIndexOf('=') + 1);
            String content = request.body();
            assertTrue(content.startsWith("--" + boundary + "\r\n"));
            assertTrue(content.endsWith("--" + boundary + "--\r\n"));
            assertEquals(Integer.toString(content.getBytes(StandardCharsets.UTF_8).length), request.header("Content-Length"));
            String[] parts = content.split("--" + java.util.regex.Pattern.quote(boundary));
            assertEquals(9, parts.length);
            checkPart(parts[1], "model", "m");
            checkPart(parts[2], "prompt", "修图");
            checkPart(parts[3], "output_compression", "0");
            checkPart(parts[4], "watermark", "false");
            checkPart(parts[5], "image", new String(large, StandardCharsets.UTF_8));
            assertTrue(parts[5].contains("filename=\"first%22.png\""));
            assertTrue(parts[5].contains("Content-Type: image/png"));
            checkPart(parts[6], "image", "binary-second");
            assertTrue(parts[6].contains("filename=\"second.jpg\""));
            checkPart(parts[7], "mask", "binary-mask");
            assertTrue(parts[7].contains("filename=\"mask.png\""));
        }
    }

    private static void checkPart(String part, String name, String body) {
        int headersEnd = part.indexOf("\r\n\r\n");
        assertTrue(headersEnd > 0);
        assertTrue(part.substring(0, headersEnd).contains("name=\"" + name + "\""));
        assertEquals(body + "\r\n", part.substring(headersEnd + 4));
    }

    @Test void validatesInputAndRecoversAfterMissingFile(@TempDir Path dir) throws Exception {
        try (TestApi server = new TestApi()) {
            Images images = server.client().images();
            Path missing = dir.resolve("gone.png");
            assertThrows(IllegalArgumentException.class, () -> images.generate("  ", "prompt"));
            assertThrows(IllegalArgumentException.class, () -> images.generate("m", ""));
            assertThrows(IllegalArgumentException.class, () -> images.generate(ImageRequest.of("m", "p").image("url")));
            assertThrows(IllegalArgumentException.class, () -> images.edit(ImageRequest.of("m", "p")));
            assertThrows(IllegalArgumentException.class, () -> ImageRequest.of("m", "p").files(Collections.emptyList()));
            assertThrows(IllegalArgumentException.class, () -> ImageRequest.of("m", "p").images(Collections.emptyList()));
            assertThrows(IllegalArgumentException.class, () -> images.edit(ImageRequest.of("m", "p").image(missing).mask("url")));
            assertThrows(IllegalArgumentException.class, () -> images.edit(ImageRequest.of("m", "p").image("url").mask(missing)));
            Path empty = Files.createFile(dir.resolve("empty.png"));
            assertThrows(IllegalArgumentException.class, () -> images.edit(ImageRequest.of("m", "p").image(empty)));
            CompletionException error = assertThrows(CompletionException.class,
                    () -> images.editAsync(ImageRequest.of("m", "p").image(missing)).join());
            assertTrue(error.getCause() instanceof UncheckedIOException);
            server.enqueue(200, OK);
            assertNotNull(images.generateAsync("m", "p").get(5, TimeUnit.SECONDS).data().get(0).url());
            assertEquals("/v1/images/generations", server.take().path());
        }
    }

    @Test void concurrentSubmissionsTakeIndependentSnapshots() throws Exception {
        try (TestApi server = new TestApi()) {
            server.enqueue(200, OK);
            server.enqueue(200, OK);
            Images images = server.client().images();
            ImageRequest request = ImageRequest.of("m", "p");
            CompletableFuture<ImageResult> a = images.editAsync(request.image("first"));
            CompletableFuture<ImageResult> b = images.editAsync(request.image("second"));
            CompletableFuture.allOf(a, b).get(5, TimeUnit.SECONDS);
            List<String> references = Arrays.asList(JSON.readTree(server.take().body()).get("image").asText(),
                    JSON.readTree(server.take().body()).get("image").asText());
            assertTrue(references.containsAll(Arrays.asList("first", "second")));
        }
    }

    @Test void rejectsMalformedSuccessResponse() {
        try (TestApi server = new TestApi()) {
            Images images = server.client().images();
            for (String body : Arrays.asList("{}", "{\"data\":[]}", "{\"data\":[null]}", "{\"data\":[{\"url\":8}]}")) {
                server.enqueue(200, body);
                assertThrows(ProtocolException.class, () -> images.generate("m", "p"));
            }
        }
    }
}
