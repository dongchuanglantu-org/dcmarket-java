package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.JsonNode;

import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Immutable task snapshot. A successful wait returns the completed snapshot. */
public final class VideoTask {
    private static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(10);
    private static final Duration DEFAULT_POLL_INTERVAL = Duration.ofSeconds(5);
    private static final ScheduledThreadPoolExecutor TIMER = makeTimer();

    private final Videos videos;
    private final JsonNode raw;
    private final String id;
    private final String status;
    private final URI url;
    private final boolean fromSubmit;

    VideoTask(Videos videos, JsonNode data, String expectedId) {
        if (!data.isObject()) {
            throw new ProtocolException("Expected a video task object");
        }
        this.videos = videos;
        raw = data.deepCopy();
        id = raw.path("id").textValue();
        if (id == null || id.trim().isEmpty() || id.contains("/") || id.contains("\\") || id.equals(".") || id.equals("..")) {
            throw new ProtocolException("Missing or invalid video task ID");
        }
        if (expectedId != null && !expectedId.equals(id)) {
            throw new ProtocolException("Video response ID does not match the requested task");
        }
        fromSubmit = expectedId == null;
        status = raw.path("status").textValue();
        if (status == null || status.trim().isEmpty()) {
            throw new ProtocolException("Missing video task status");
        }
        url = parseUrl(raw.path("url"));
    }

    private static URI parseUrl(JsonNode value) {
        if (value.isNull() || value.isMissingNode()) return null;
        if (value.isTextual()) {
            try {
                URI uri = URI.create(value.textValue());
                if (("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                        && uri.getHost() != null && uri.getUserInfo() == null) return uri;
            } catch (IllegalArgumentException ignored) {
                // Map malformed output to the SDK's protocol exception below.
            }
        }
        throw new ProtocolException("Expected an HTTP(S) video URL");
    }

    private static ScheduledThreadPoolExecutor makeTimer() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1, action -> {
            Thread thread = new Thread(action, "dcmarket-video-timer");
            thread.setDaemon(true);
            return thread;
        });
        executor.setRemoveOnCancelPolicy(true);
        return executor;
    }

    /** Platform task identifier. Keep it to resume polling after a restart. */
    public String id() { return id; }

    /** Current platform status, such as queued, in_progress, completed or failed. */
    public String status() { return status; }

    /** Signed video URI when available, or null. See also Videos.contentUrl. */
    public URI url() { return url; }

    /** Independent copy of the server response including usage, output and errors. */
    public JsonNode raw() { return raw.deepCopy(); }

    /** Waits up to ten minutes, polling every five seconds after the initial lookup. */
    public VideoTask waitForCompletion() { return ApiTransport.await(waitForCompletionAsync()); }

    /** Waits for the existing job using the supplied total time limit and poll interval. */
    public VideoTask waitForCompletion(Duration timeout, Duration pollInterval) {
        return ApiTransport.await(waitForCompletionAsync(timeout, pollInterval));
    }

    /** Asynchronously waits with the default ten-minute timeout and five-second poll interval. */
    public CompletableFuture<VideoTask> waitForCompletionAsync() {
        return waitForCompletionAsync(DEFAULT_TIMEOUT, DEFAULT_POLL_INTERVAL);
    }

    /**
     * Polls the existing task without blocking a caller or sleeping on an HTTP thread.
     * Cancellation and timeout stop local polling and leave the platform task running.
     * A failed task completes exceptionally with TaskFailedException.
     */
    public CompletableFuture<VideoTask> waitForCompletionAsync(Duration timeout, Duration pollInterval) {
        long timeoutNanos = positiveNanos(timeout, "timeout");
        long intervalNanos = positiveNanos(pollInterval, "pollInterval");
        return new Poller(timeoutNanos, intervalNanos).start();
    }

    private static long positiveNanos(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be a positive duration");
        }
        try {
            return value.toNanos();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(name + " is too large", e);
        }
    }

    /** One independently cancellable poll sequence per wait call. */
    private final class Poller {
        private final CompletableFuture<VideoTask> result = new CompletableFuture<>();
        private final long deadline;
        private final long interval;
        private ScheduledFuture<?> alarm;
        private ScheduledFuture<?> next;
        private CompletableFuture<VideoTask> lookup;

        Poller(long timeout, long interval) {
            this.deadline = System.nanoTime() + timeout;
            this.interval = interval;
        }

        synchronized CompletableFuture<VideoTask> start() {
            if (!finishIfTerminal(VideoTask.this)) {
                alarm = TIMER.schedule(this::expire, Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                result.whenComplete((task, error) -> cleanup());
                poll();
            }
            return result;
        }

        private boolean finishIfTerminal(VideoTask task) {
            switch (task.status) {
                case "completed":
                    if (task.fromSubmit && task.url == null) return false;
                    result.complete(task);
                    return true;
                case "failed":
                    result.completeExceptionally(new TaskFailedException(task));
                    return true;
                case "queued":
                case "in_progress":
                    return false;
                default:
                    result.completeExceptionally(new ProtocolException("Unexpected video task status: " + task.status));
                    return true;
            }
        }

        private synchronized void poll() {
            if (result.isDone()) return;
            if (deadline - System.nanoTime() <= 0) {
                expire();
                return;
            }
            try {
                lookup = videos.getAsync(id);
                lookup.whenComplete(this::received);
            } catch (RuntimeException error) {
                result.completeExceptionally(error);
            }
        }

        private synchronized void received(VideoTask task, Throwable error) {
            if (result.isDone()) return;
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                expire();
            } else if (error != null) {
                result.completeExceptionally(error);
            } else if (!finishIfTerminal(task) && interval < remaining) {
                next = TIMER.schedule(this::poll, interval, TimeUnit.NANOSECONDS);
            }
        }

        private void expire() {
            result.completeExceptionally(new TaskTimeoutException(id));
        }

        private synchronized void cleanup() {
            if (alarm != null) alarm.cancel(false);
            if (next != null) next.cancel(false);
            if (lookup != null && !lookup.isDone()) lookup.cancel(false);
        }
    }
}
