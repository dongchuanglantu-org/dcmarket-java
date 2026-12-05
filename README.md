# DC Market Java SDK

**English** · [简体中文](README.zh-CN.md)

Use DC Market from Java 8 or later to generate and edit images, submit video tasks, discover models, and read account usage. One `DcMarket` client supports both synchronous calls and asynchronous calls returning `CompletableFuture`.

## Install with Maven

From the SDK repository root, build the SDK and install it into your local Maven repository.

```shell
mvn install
```

Add the dependency to your application's `pom.xml`.

```xml
<dependency>
    <groupId>com.dcaidc</groupId>
    <artifactId>dcmarket-java</artifactId>
    <version>0.1.0</version>
</dependency>
```

Set your API key in the environment before running an example.

```shell
export DCMARKET_API_KEY="your-api-key"
```

`DcMarket.create()` reads this variable and connects to `https://market.dcaidc.com/v1`. Use `DcMarket.builder()` to set an explicit key with `apiKey(String)`, a base URI with `baseUrl(URI)`, or a per-request timeout with `timeout(Duration)`. Reuse the client across calls and close it when all pending work has finished.

## Generate and edit an image

Choose a model enabled for your key. With URL output, pass the first result directly to the editing call. For a local image, pass a `java.nio.file.Path` to `image()` and an optional local path to `mask()`.

```java
import com.dcaidc.dcmarket.DcMarket;
import com.dcaidc.dcmarket.ImageRequest;
import com.dcaidc.dcmarket.ImageResult;

class MugImage {
    public static void main(String[] args) {
        try (DcMarket dc = DcMarket.create()) {
            ImageResult photo = dc.images().generate(ImageRequest.of(
                    "gpt-image-2", "A white ceramic mug on an oak table in daylight.")
                    .responseFormat("url"));
            String photoUrl = photo.data().get(0).url();
            ImageResult edited = dc.images().edit(ImageRequest.of(
                    "gpt-image-2", "Change the body to navy blue and keep the handle white.")
                    .image(photoUrl).responseFormat("url"));
            System.out.println(edited.data().get(0).url());
        }
    }
}
```

For Base64 output, request `responseFormat("b64_json")` and read `b64Json()` on the result entry. `ImageResult.raw()` exposes the full JSON response.

## Submit and resume a video

Run this example with a public image URL as the first argument. To guide the timing with reference audio, pass its URL as the second argument. The example then selects an audio-capable model. The model must be able to fetch each reference.

```java
import com.dcaidc.dcmarket.AspectRatio;
import com.dcaidc.dcmarket.DcMarket;
import com.dcaidc.dcmarket.Resolution;
import com.dcaidc.dcmarket.TaskFailedException;
import com.dcaidc.dcmarket.TaskTimeoutException;
import com.dcaidc.dcmarket.VideoRequest;
import com.dcaidc.dcmarket.VideoTask;
import java.net.URI;
import java.time.Duration;
import java.util.Collections;

class MugVideo {
    public static void main(String[] args) {
        if (args.length < 1 || args.length > 2) {
            throw new IllegalArgumentException("Supply an image URL and an optional audio URL");
        }
        boolean withAudio = args.length == 2;
        String model = withAudio ? "doubao-seedance-2-0-260128-max" : "grok-imagine-video-1.5";
        VideoRequest.Builder request = VideoRequest.builder(model)
                .prompt("Orbit the mug slowly. Keep its shape and colors.")
                .referenceImages(Collections.singletonList(args[0]))
                .resolution(Resolution.P720).aspectRatio(AspectRatio.R9_16).duration(5);
        if (withAudio) {
            request.referenceAudios(Collections.singletonList(args[1])).generateAudio(true);
        }
        try (DcMarket dc = DcMarket.create()) {
            VideoTask submitted = dc.videos().generate(request.build());
            System.out.println("Submitted task " + submitted.id());
            try {
                VideoTask done = submitted.waitForCompletion(Duration.ofMinutes(10), Duration.ofSeconds(5));
                URI download = done.url() != null ? done.url() : dc.videos().contentUrl(done.id());
                System.out.println(download);
            } catch (TaskTimeoutException e) {
                System.err.println("Resume polling task " + e.taskId());
            } catch (TaskFailedException e) {
                System.err.println("Task " + e.taskId() + " failed: " + e.getMessage());
            }
        }
    }
}
```

Save the task ID on submission. After a restart or local timeout, call `dc.videos().get(savedId).waitForCompletion()` to resume polling the same task. Download from the signed URI with an ordinary HTTP client. The storage host needs only the signed URL.

Use `videos().edit(request)` or `videos().extend(request)` with a source URL supplied through `VideoRequest.builder(model).video(url)`. For an extension, `duration` is the number of seconds to **add**. Each method returns a `VideoTask`. The complete media workflow is in [MediaExample.java](examples/MediaExample.java).

## Models and account queries

`models().list()` returns the catalog visible to your key. Pass an ID from the catalog to `models().get(id)` for model details. Both return Jackson `JsonNode` objects with the original response fields.

Account queries cover the account that owns the current key, including activity across its other keys. In the console, enable **API Key 管理 → 访问 & 安全 → OpenAPI 查询** for the calling key. A disabled switch yields HTTP 403 with code `platform_openapi_not_enabled`.

```java
import com.dcaidc.dcmarket.DcMarket;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;

class AccountUsage {
    public static void main(String[] args) {
        try (DcMarket dc = DcMarket.create()) {
            JsonNode models = dc.models().list().path("data");
            if (models.size() > 0) {
                JsonNode model = dc.models().get(models.get(0).get("id").textValue());
                System.out.println(model.get("id").textValue());
            }
            BigDecimal available = new BigDecimal(dc.account().balance().get("available").textValue());
            JsonNode keys = dc.account().keys(1, 20);
            LocalDate end = LocalDate.now(ZoneOffset.ofHours(8));
            LocalDate start = end.minusDays(6);
            JsonNode summary = dc.account().usageSummary(start, end, "model");
            JsonNode records = dc.account().usageRecords(start, end, null, 1, 20);
            System.out.println("Records on this page: " + records.path("data").size());
        }
    }
}
```

The API sends monetary amounts in yuan as decimal strings. Pass their text directly to `BigDecimal` to retain precision. Usage dates follow UTC+8 and include both endpoints, up to 92 days. Use `null` for either date to accept the service default. `usageSummary()` groups by day, and the explicit form accepts `"day"` or `"model"`. To filter records, pass the exact model ID in place of the third argument. Key and usage pages start at 1, default to 20 items, and accept up to 100.

## Asynchronous calls and errors

Methods ending in `Async` accept the same parameters as their synchronous counterparts. Start independent requests together and combine their futures. Keep the client open until the combined future completes.

```java
import com.dcaidc.dcmarket.ApiException;
import com.dcaidc.dcmarket.DcMarket;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

class AsyncUsage {
    public static void main(String[] args) {
        try (DcMarket dc = DcMarket.create()) {
            CompletableFuture<JsonNode> models = dc.models().listAsync();
            CompletableFuture<JsonNode> usage = dc.account().usageSummaryAsync();
            try {
                models.thenCombine(usage, (catalog, summary) ->
                        catalog.path("data").size() + " models, " +
                        summary.path("summary").path("requests").asLong() + " requests")
                        .thenAccept(System.out::println).join();
            } catch (CompletionException e) {
                if (e.getCause() instanceof ApiException) {
                    ApiException error = (ApiException) e.getCause();
                    System.err.println("HTTP " + error.statusCode() + ", code " + error.code()
                            + ", request " + error.requestId());
                }
                throw e;
            }
        }
    }
}
```

For an asynchronous video workflow, chain `generateAsync(request).thenCompose(VideoTask::waitForCompletionAsync)` on `dc.videos()`. Synchronous calls throw SDK exceptions directly. `ApiException` carries the HTTP status and the service's code and request ID when available. A `NetworkException` during submission can leave the task's server status unknown. Check the account's usage records before submitting again.

## License

[Apache License 2.0](LICENSE)
