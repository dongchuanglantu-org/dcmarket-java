package com.dcaidc.dcmarket;

/** A non-success HTTP response, including the platform error code and request ID when supplied. */
public final class ApiException extends DcMarketException {
    private final int statusCode;
    private final String code;
    private final String requestId;
    ApiException(int status, String message, String code, String requestId) {
        super(message);
        this.statusCode = status;
        this.code = code;
        this.requestId = requestId;
    }
    /** HTTP status code returned by the service. */
    public int statusCode() { return statusCode; }
    /** Platform error code, or null when omitted. */
    public String code() { return code; }
    /** Server request ID, or null when omitted. */
    public String requestId() { return requestId; }
}
