package com.dcaidc.dcmarket;

/** The service returned a successful response that the SDK could not interpret. */
public final class ProtocolException extends DcMarketException {
    /** Describes the unexpected response. */
    public ProtocolException(String message) { super(message); }
    /** Preserves the underlying parsing error. */
    public ProtocolException(String message, Throwable cause) { super(message, cause); }
}
