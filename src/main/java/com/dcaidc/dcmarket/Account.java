package com.dcaidc.dcmarket;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.StringJoiner;
import java.util.concurrent.CompletableFuture;

/**
 * Read-only account queries. The API key must have platform OpenAPI access.
 * Responses retain the server's JSON fields, including amounts expressed as decimal strings.
 */
public final class Account {
    private final ApiTransport api;

    Account(ApiTransport api) {
        this.api = api;
    }

    /** Returns the current balance, available balance, and credit information. */
    public JsonNode balance() {
        return ApiTransport.await(balanceAsync());
    }

    /** Asynchronously returns the account balance and credit information. */
    public CompletableFuture<JsonNode> balanceAsync() {
        return api.get("openapi/balance");
    }

    /** Returns the first page of up to 20 API keys belonging to this account. */
    public JsonNode keys() {
        return ApiTransport.await(keysAsync());
    }

    /** Asynchronously returns the first page of the account's API key metadata. */
    public CompletableFuture<JsonNode> keysAsync() {
        return keysAsync(1, 20);
    }

    /** Returns the requested 1-based page of the account's API key metadata (1 to 100 per page). */
    public JsonNode keys(int page, int pageSize) {
        return ApiTransport.await(keysAsync(page, pageSize));
    }

    /** Asynchronously returns a page of the account's API key metadata. */
    public CompletableFuture<JsonNode> keysAsync(int page, int pageSize) {
        return api.get("openapi/keys?" + pagination(page, pageSize));
    }

    /** Returns daily usage for the service's default date range. */
    public JsonNode usageSummary() {
        return ApiTransport.await(usageSummaryAsync());
    }

    /** Asynchronously returns daily usage for the service's default date range. */
    public CompletableFuture<JsonNode> usageSummaryAsync() {
        return usageSummaryAsync(null, null, "day");
    }

    /**
     * Groups usage by {@code day} or {@code model}. Dates use UTC+8 and include both
     * endpoints, up to 92 calendar days. Pass {@code null} for either date to use its server default.
     */
    public JsonNode usageSummary(LocalDate start, LocalDate end, String groupBy) {
        return ApiTransport.await(usageSummaryAsync(start, end, groupBy));
    }

    /** Asynchronously returns usage grouped by day or model for the requested dates. */
    public CompletableFuture<JsonNode> usageSummaryAsync(LocalDate start, LocalDate end, String groupBy) {
        if (!"day".equals(groupBy) && !"model".equals(groupBy)) {
            throw new IllegalArgumentException("groupBy must be 'day' or 'model'");
        }
        StringJoiner query = dateQuery(start, end);
        query.add("group_by=" + groupBy);
        return api.get("openapi/usage/summary?" + query);
    }

    /** Returns the first 20 usage records for the default dates and all models. */
    public JsonNode usageRecords() {
        return ApiTransport.await(usageRecordsAsync());
    }

    /** Asynchronously returns the first page of usage records with the default filters. */
    public CompletableFuture<JsonNode> usageRecordsAsync() {
        return usageRecordsAsync(null, null, null, 1, 20);
    }

    /**
     * Returns a 1-based page (1 to 100 records) filtered by exact model ID and inclusive
     * UTC+8 dates. Either date and the model may be {@code null} to omit that filter.
     */
    public JsonNode usageRecords(LocalDate start, LocalDate end, String model, int page, int pageSize) {
        return ApiTransport.await(usageRecordsAsync(start, end, model, page, pageSize));
    }

    /** Asynchronously returns a page of usage records with the supplied filters. */
    public CompletableFuture<JsonNode> usageRecordsAsync(
            LocalDate start, LocalDate end, String model, int page, int pageSize) {
        StringJoiner query = dateQuery(start, end);
        if (model != null) {
            query.add("model=" + ApiTransport.encode(model));
        }
        query.add(pagination(page, pageSize));
        return api.get("openapi/usage/records?" + query);
    }

    private static String pagination(int page, int pageSize) {
        if (page < 1 || pageSize < 1 || pageSize > 100) {
            throw new IllegalArgumentException("page must be positive and pageSize must be between 1 and 100");
        }
        return "page=" + page + "&page_size=" + pageSize;
    }

    private static StringJoiner dateQuery(LocalDate start, LocalDate end) {
        StringJoiner query = new StringJoiner("&");
        addDate(query, "start", start);
        addDate(query, "end", end);
        if (start != null && end != null) {
            long elapsed = ChronoUnit.DAYS.between(start, end);
            if (elapsed < 0 || elapsed >= 92) {
                throw new IllegalArgumentException("Date range must cover 1 to 92 days, including start and end");
            }
        }
        return query;
    }

    private static void addDate(StringJoiner query, String name, LocalDate date) {
        if (date != null) {
            if (date.getYear() < 1 || date.getYear() > 9999) {
                throw new IllegalArgumentException(name + " must be representable as YYYY-MM-DD");
            }
            query.add(name + "=" + date);
        }
    }
}
