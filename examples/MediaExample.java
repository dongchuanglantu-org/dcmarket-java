import com.dcaidc.dcmarket.AspectRatio;
import com.dcaidc.dcmarket.DcMarket;
import com.dcaidc.dcmarket.ImageRequest;
import com.dcaidc.dcmarket.ImageResult;
import com.dcaidc.dcmarket.Resolution;
import com.dcaidc.dcmarket.VideoRequest;
import com.dcaidc.dcmarket.VideoTask;
import java.net.URI;
import java.time.Duration;
import java.util.Collections;

/** Creates a product clip or resumes an existing video task. Reads DCMARKET_API_KEY. */
public final class MediaExample {
    public static void main(String[] args) {
        if (args.length > 1 || (args.length == 1 && args[0].trim().isEmpty())) {
            throw new IllegalArgumentException("Usage: MediaExample [existing-task-id]");
        }
        DcMarket.Builder client = DcMarket.builder();
        String endpoint = System.getenv("DCMARKET_BASE_URL");
        if (endpoint != null && !endpoint.trim().isEmpty()) client.baseUrl(URI.create(endpoint));
        try (DcMarket dc = client.build()) {
            VideoTask task = args.length == 1 ? dc.videos().get(args[0]) : submit(dc);
            System.out.println("Task ID: " + task.id());
            VideoTask done = task.waitForCompletion(Duration.ofMinutes(10), Duration.ofSeconds(5));
            URI url = done.url() == null ? dc.videos().contentUrl(done.id()) : done.url();
            System.out.println(url);
        }
    }

    private static VideoTask submit(DcMarket dc) {
        String image = url(dc.images().generate(ImageRequest.of("gpt-image-2", "A white ceramic mug on a table")
                .responseFormat("url")));
        String edited = url(dc.images().edit(ImageRequest.of("gpt-image-2", "Make the mug navy blue")
                .image(image).responseFormat("url")));
        String audio = System.getenv("AUDIO_URL");
        boolean useAudio = audio != null && !audio.trim().isEmpty();
        String model = useAudio ? "doubao-seedance-2-0-260128-max" : "grok-imagine-video-1.5";
        VideoRequest.Builder request = VideoRequest.builder(model)
                .prompt("Move the camera slowly around the mug in @Image1.")
                .referenceImages(Collections.singletonList(edited))
                .aspectRatio(AspectRatio.R9_16).resolution(Resolution.P720).duration(5);
        if (useAudio) request.referenceAudios(Collections.singletonList(audio)).generateAudio(true);
        return dc.videos().generate(request.build());
    }

    private static String url(ImageResult result) {
        String image = result.data().get(0).url();
        if (image == null || image.isEmpty()) throw new IllegalStateException("Expected an image URL");
        return image;
    }
}
