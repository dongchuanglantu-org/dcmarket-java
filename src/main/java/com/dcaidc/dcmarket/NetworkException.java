package com.dcaidc.dcmarket;

/** An API request was interrupted or could not complete on the network. */
public final class NetworkException extends DcMarketException {
    NetworkException(String message, Throwable cause) { super(message, cause); }
}
