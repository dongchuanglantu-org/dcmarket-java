package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.JsonNode;

/** The platform reported a failed video task. */
public final class TaskFailedException extends DcMarketException {
    private final VideoTask task;

    TaskFailedException(VideoTask task) {
        super("Video task " + task.id() + " failed: " + message(task.raw().path("error")));
        this.task = task;
    }

    private static String message(JsonNode error) {
        return error.isTextual() ? error.textValue() : error.path("message").asText("unknown error");
    }

    /** Platform task ID. */
    public String taskId() { return task.id(); }

    /** Full failed task snapshot including provider metadata. */
    public VideoTask task() { return task; }

    /** Platform error code, if present. */
    public String code() { return task.raw().path("error").path("code").textValue(); }
}
