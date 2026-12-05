package com.dcaidc.dcmarket;

/** Local polling timed out. The same platform task can be queried again. */
public final class TaskTimeoutException extends DcMarketException {
    private final String taskId;

    TaskTimeoutException(String taskId) {
        super("Timed out waiting for video task " + taskId);
        this.taskId = taskId;
    }

    /** Platform task ID for resuming polling. */
    public String taskId() { return taskId; }
}
