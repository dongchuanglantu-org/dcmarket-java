package com.dcaidc.dcmarket;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;

/** A reusable client for the DC Market API. Resource methods with an Async suffix return futures. */
public final class DcMarket implements AutoCloseable {
    private final ApiTransport transport;
    private final Images images;
    private final Videos videos;
    private final Models models;
    private final Account account;

    private DcMarket(Builder config) {
        String key = config.apiKey != null ? config.apiKey : System.getenv("DCMARKET_API_KEY");
        transport = new ApiTransport(config.baseUrl, key, config.timeout);
        images = new Images(transport);
        videos = new Videos(transport);
        models = new Models(transport);
        account = new Account(transport);
    }

    /** Creates a client using DCMARKET_API_KEY and the default API endpoint. */
    public static DcMarket create() { return builder().build(); }
    /** Configures a client with explicit credentials or a custom API endpoint. */
    public static Builder builder() { return new Builder(); }
    /** Accesses image generation and editing. */
    public Images images() { return images; }
    /** Accesses video tasks and their content URLs. */
    public Videos videos() { return videos; }
    /** Lists or retrieves models available to the current key. */
    public Models models() { return models; }
    /** Queries balance, keys, and usage for the account that owns the current key. */
    public Account account() { return account; }

    /** Cancels outstanding HTTP calls and releases the client's connection pool. */
    @Override public void close() { transport.close(); }

    /** Client settings, applied to the HTTP connection pool shared by all resources. */
    public static final class Builder {
        private String apiKey;
        private URI baseUrl = URI.create("https://market.dcaidc.com/v1");
        private Duration timeout = Duration.ofMinutes(5);
        private Builder() {}
        /** Supplies the API key in place of the DCMARKET_API_KEY environment variable. */
        public Builder apiKey(String key) { apiKey = Objects.requireNonNull(key); return this; }
        /** Sets the absolute base URI, including any version prefix such as /v1. */
        public Builder baseUrl(URI url) { baseUrl = Objects.requireNonNull(url); return this; }
        /** Sets a positive timeout for each API request. */
        public Builder timeout(Duration value) { timeout = Objects.requireNonNull(value); return this; }
        /** Builds a client that can be shared by concurrent callers. */
        public DcMarket build() { return new DcMarket(this); }
    }
}
