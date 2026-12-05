package com.dcaidc.dcmarket;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class VideosTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration TIMEOUT = Duration.ofSeconds(4);
    private static final Duration INTERVAL = Duration.ofMillis(1);
    private static final String QUEUED = "{\"id\":\"v1\",\"status\":\"queued\"}";
    private static final String DONE = "{\"id\":\"v1\",\"status\":\"completed\",\"url\":\"https://cdn.test/v.mp4?sig=a\"}";

    @Test
    void generatePreservesTypesOrderingAndSnapshots() throws Exception {
        try (TestApi server = new TestApi()) {
            Videos videos = server.client().videos();
            ObjectNode metadata = JSON.createObjectNode().put("mode", "draft");
            ObjectNode extras = JSON.createObjectNode().put("new_field", "native");
            VideoRequest.Builder builder = VideoRequest.builder("demo").duration(5).size("720x1280")
                    .resolution(Resolution.P720).aspectRatio(AspectRatio.R9_16)
                    .firstFrameImage("first").lastFrameImage("last")
                    .referenceImages(Arrays.asList("a", "b")).referenceVideos(Collections.singletonList("v"))
                    .referenceAudios(Collections.emptyList())
                    .generateAudio(false).watermark(false).seed(0)
                    .draftTask("draft-id").metadata(metadata).extraBody(extras);
            metadata.removeAll();
            extras.removeAll();
            VideoRequest built = builder.build();
            builder.prompt("new submission");
            server.enqueue(200, QUEUED);
            VideoTask task = videos.generateAsync(built).get(3, TimeUnit.SECONDS);
            assertEquals("v1", task.id());
            assertEquals("queued", task.status());
            assertNull(task.url());
            CapturedRequest req = server.take();
            assertEquals("POST", req.method());
            assertEquals("/v1/videos", req.path());
            JsonNode body = JSON.readTree(req.body());
            assertFalse(body.has("prompt"));
            assertEquals("demo", body.path("model").asText());
            assertEquals(5, body.path("duration").asInt());
            assertEquals("720x1280", body.path("size").asText());
            assertEquals("720p", body.path("resolution").asText());
            assertEquals("9:16", body.path("aspect_ratio").asText());
            assertEquals("first", body.path("first_frame_image").asText());
            assertEquals("last", body.path("last_frame_image").asText());
            assertEquals(JSON.readTree("[{\"url\":\"a\"},{\"url\":\"b\"}]"), body.path("reference_images"));
            assertEquals("v", body.at("/reference_videos/0/url").asText());
            assertEquals(JSON.createArrayNode(), body.path("reference_audios"));
            assertEquals(false, body.path("generate_audio").booleanValue());
            assertTrue(body.has("generate_audio") && body.has("watermark") && body.has("seed"));
            assertFalse(body.path("watermark").booleanValue());
            assertEquals(0, body.path("seed").intValue());
            assertEquals("draft-id", body.path("draft_task").asText());
            assertEquals("draft", body.at("/metadata/mode").asText());
            assertEquals("native", body.path("new_field").asText());
        }
    }

    @Test
    void validatesReferencesAndDuplicateParameters() {
        assertThrows(IllegalArgumentException.class, () -> VideoRequest.builder(" "));
        assertThrows(IllegalArgumentException.class, () -> VideoRequest.builder("m").referenceImages(Collections.singletonList(" ")));
        assertThrows(IllegalArgumentException.class, () -> VideoRequest.builder("m")
                .extraBody(JSON.createObjectNode().put("model", "another")).build());
    }

    @Test
    void editingAndExtendingUseDistinctEndpointsAndAllowOptionalDuration() throws Exception {
        try (TestApi server = new TestApi()) {
            Videos videos = server.client().videos();
            for (boolean async : new boolean[]{false, true}) {
                VideoRequest.Builder builder = VideoRequest.builder("m").video("https://media.test/input").prompt("change");
                server.enqueue(200, QUEUED);
                VideoTask edited = async ? videos.editAsync(builder.build()).join() : videos.edit(builder.build());
                assertEquals("queued", edited.status());
                CapturedRequest edit = server.take();
                assertEquals("/v1/videos/edits", edit.path());
                assertEquals("https://media.test/input", JSON.readTree(edit.body()).at("/video/url").asText());
                server.enqueue(200, QUEUED);
                if (async) videos.extendAsync(builder.duration(5).build()).join();
                else videos.extend(builder.build());
                CapturedRequest extend = server.take();
                assertEquals("/v1/videos/extensions", extend.path());
                JsonNode body = JSON.readTree(extend.body());
                assertEquals(async, body.has("duration"));
                if (async) assertEquals(5, body.path("duration").intValue());
                assertFalse(body.has("reference_images"));
            }
        }
    }

    @Test
    void pollsOnlyOriginalTaskAndPreservesUnknownMetadata() {
        try (TestApi server = new TestApi()) {
            Videos videos = server.client().videos();
            server.enqueue(200, QUEUED);
            server.enqueue(200, "{\"id\":\"v1\",\"status\":\"in_progress\",\"progress\":50}");
            server.enqueue(200, "{\"id\":\"v1\",\"status\":\"completed\",\"usage\":{\"credits\":2}}");
            VideoTask start = videos.generate(VideoRequest.builder("m").prompt("render").build());
            VideoTask done = start.waitForCompletion(TIMEOUT, INTERVAL);
            assertEquals("completed", done.status());
            assertNull(done.url());
            ((ObjectNode) done.raw()).removeAll();
            assertEquals(2, done.raw().at("/usage/credits").asInt());
            assertSame(done, done.waitForCompletion());
            assertEquals("POST", server.take().method());
            assertEquals("/v1/videos/v1", server.take().path());
            assertEquals("/v1/videos/v1", server.take().path());
        }
    }

    @Test
    void submissionAlreadyCompletedWithoutLinkNeedsOneLookup() {
        try (TestApi server = new TestApi()) {
            server.enqueue(200, "{\"id\":\"v1\",\"status\":\"completed\"}");
            server.enqueue(200, DONE);
            VideoTask initial = server.client().videos().generate(VideoRequest.builder("m").prompt("paint").build());
            assertEquals(URI.create("https://cdn.test/v.mp4?sig=a"), initial.waitForCompletionAsync().join().url());
            assertEquals("POST", server.take().method());
            assertEquals("GET", server.take().method());
        }
    }

    @Test
    void returnsSignedLocationAndEscapesReservedId() {
        try (TestApi server = new TestApi()) {
            Videos videos = server.client().videos();
            String link = "https://cdn.test/video.mp4?sig=a";
            for (boolean async : new boolean[]{true, false}) {
                server.enqueue(302, "", Collections.singletonMap("Location", link));
                URI location = async ? videos.contentUrlAsync("v?#").join() : videos.contentUrl("v?#");
                assertEquals(URI.create(link), location);
                assertEquals("/v1/videos/v%3F%23/content", server.take().path());
            }
        }
    }

    @Test
    void rejectsMalformedAndMismatchedTasksAndUnknownStates() {
        try (TestApi server = new TestApi()) {
            Videos videos = server.client().videos();
            for (String bad : Arrays.asList("{}", "{\"id\":\"v1\"}", "{\"id\":\"../x\",\"status\":\"queued\"}",
                    "{\"id\":\"unrelated\",\"status\":\"completed\"}",
                    "{\"id\":\"v1\",\"status\":\"completed\",\"url\":\"file:///a\"}")) {
                server.enqueue(200, bad);
                assertThrows(ProtocolException.class, () -> videos.get("v1"));
            }
            server.enqueue(200, "{\"id\":\"v1\",\"status\":\"unknown\"}");
            VideoTask task = videos.getAsync("v1").join();
            assertThrows(ProtocolException.class, task::waitForCompletion);
            assertThrows(IllegalArgumentException.class, () -> task.waitForCompletionAsync(Duration.ZERO, INTERVAL));
            assertThrows(IllegalArgumentException.class, () -> task.waitForCompletionAsync(TIMEOUT, Duration.ofSeconds(-1)));
            assertThrows(IllegalArgumentException.class, () -> task.waitForCompletionAsync(Duration.ofSeconds(Long.MAX_VALUE), INTERVAL));
        }
    }

    @Test
    void terminalFailureExposesTaskAndCode() {
        try (TestApi server = new TestApi()) {
            server.enqueue(200, QUEUED);
            server.enqueue(200, "{\"id\":\"v1\",\"status\":\"failed\",\"error\":{\"code\":\"denied\",\"message\":\"refused\"}}");
            VideoTask task = server.client().videos().get("v1");
            TaskFailedException error = assertThrows(TaskFailedException.class, task::waitForCompletion);
            assertEquals("v1", error.taskId());
            assertEquals("denied", error.code());
            assertTrue(error.getMessage().contains("refused"));
            assertEquals("failed", error.task().status());
        }
    }

    @Test
    void waitTimeoutCanResumeByIdWithoutSubmitting() {
        try (TestApi server = new TestApi()) {
            server.enqueue(200, QUEUED);
            server.enqueue(200, QUEUED);
            Videos videos = server.client().videos();
            VideoTask task = videos.get("v1");
            TaskTimeoutException timeout = assertThrows(TaskTimeoutException.class,
                    () -> task.waitForCompletion(Duration.ofMillis(250), Duration.ofSeconds(10)));
            assertEquals("v1", timeout.taskId());
            server.enqueue(200, DONE);
            assertEquals("completed", videos.get(timeout.taskId()).waitForCompletion().status());
            for (int i = 0; i < 3; i++) assertEquals("GET", server.take().method());
        }
    }

    @Test
    void deadlineExpiresWhileLookupIsInFlight() throws Exception {
        CountDownLatch received = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/videos/v1", exchange -> {
            received.countDown();
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            Videos videos = DcMarket.builder().apiKey("test").baseUrl(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v1")).build().videos();
            VideoTask task = new VideoTask(videos, JSON.readTree(QUEUED), "v1");
            CompletableFuture<VideoTask> wait = task.waitForCompletionAsync(Duration.ofMillis(500), INTERVAL);
            assertTrue(received.await(2, TimeUnit.SECONDS));
            ExecutionException timeout = assertThrows(ExecutionException.class, () -> wait.get(2, TimeUnit.SECONDS));
            assertInstanceOf(TaskTimeoutException.class, timeout.getCause());
            assertEquals("v1", ((TaskTimeoutException) timeout.getCause()).taskId());
        } finally {
            release.countDown();
            server.stop(0);
        }
    }

    @Test
    void cancelledWaitDoesNotStopIndependentJob() throws Exception {
        try (TestApi first = new TestApi(); TestApi second = new TestApi()) {
            first.enqueue(200, QUEUED);
            first.enqueue(200, QUEUED);
            second.enqueue(200, "{\"id\":\"v2\",\"status\":\"queued\"}");
            second.enqueue(200, "{\"id\":\"v2\",\"status\":\"completed\"}");
            VideoTask task = first.client().videos().get("v1");
            assertEquals("GET", first.take().method());
            CompletableFuture<VideoTask> cancelled = task.waitForCompletionAsync(TIMEOUT, TIMEOUT);
            assertEquals("/v1/videos/v1", first.take().path());
            assertTrue(cancelled.cancel(false));
            VideoTask other = second.client().videos().get("v2").waitForCompletionAsync(TIMEOUT, INTERVAL)
                    .get(2, TimeUnit.SECONDS);
            assertEquals("v2", other.id());
            first.enqueue(200, DONE);
            assertEquals("v1", task.waitForCompletion().id());
            assertTrue(cancelled.isCancelled());
        }
    }

    @Test
    void httpFailureDoesNotResubmitPaidTask() {
        try (TestApi server = new TestApi()) {
            server.enqueue(200, QUEUED);
            server.enqueue(503, "{\"error\":{\"message\":\"unavailable\"}}");
            server.enqueue(200, DONE);
            VideoTask task = server.client().videos().generate(VideoRequest.builder("m").prompt("paint").build());
            CompletionException error = assertThrows(CompletionException.class,
                    () -> task.waitForCompletionAsync(TIMEOUT, INTERVAL).join());
            assertInstanceOf(DcMarketException.class, error.getCause());
            assertEquals("completed", task.waitForCompletion().status());
            assertEquals("POST", server.take().method());
            assertEquals("GET", server.take().method());
            assertEquals("GET", server.take().method());
        }
    }
}
