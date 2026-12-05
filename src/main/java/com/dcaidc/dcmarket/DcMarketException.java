package com.dcaidc.dcmarket;

/** Base exception for failures reported by the service or SDK. */
public class DcMarketException extends RuntimeException {
    /** Creates an exception with a diagnostic message. */
    public DcMarketException(String message) { super(message); }
    /** Creates an exception preserving its original cause. */
    public DcMarketException(String message, Throwable cause) { super(message, cause); }
}
