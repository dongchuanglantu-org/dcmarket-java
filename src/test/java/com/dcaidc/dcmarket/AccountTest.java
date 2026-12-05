package com.dcaidc.dcmarket;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

class AccountTest {
    @Test
    void concurrentClientsKeepCredentialsAndModelFiltersSeparate() throws Exception {
        try (TestApi server = new TestApi();
             DcMarket firstClient = DcMarket.builder().baseUrl(server.baseUrl()).apiKey("account-one").build();
             DcMarket secondClient = DcMarket.builder().baseUrl(server.baseUrl()).apiKey("account-two").build()) {
            server.enqueue(200, "{}");
            server.enqueue(200, "{}");
            CompletableFuture<JsonNode> one = firstClient.account().usageRecordsAsync(null, null, "first", 1, 1);
            CompletableFuture<JsonNode> two = secondClient.account().usageRecordsAsync(null, null, "second", 1, 1);
            one.join();
            two.join();
            Map<String, String> authorizedPaths = new HashMap<>();
            for (int i = 0; i < 2; i++) {
                CapturedRequest request = server.take();
                authorizedPaths.put(request.header("Authorization"), request.path());
            }
            assertEquals("/v1/openapi/usage/records?model=first&page=1&page_size=1",
                    authorizedPaths.get("Bearer account-one"));
            assertEquals("/v1/openapi/usage/records?model=second&page=1&page_size=1",
                    authorizedPaths.get("Bearer account-two"));
        }
    }

    @Test
    void preservesPermissionErrorsAndCanQueryAgain() throws Exception {
        try (TestApi server = new TestApi(); DcMarket client = server.client()) {
            Account account = client.account();
            for (int status : new int[] {401, 403}) {
                String code = status == 401 ? "invalid_api_key" : "platform_openapi_not_enabled";
                String body = "{\"error\":{\"message\":\"denied\",\"code\":\"" + code + "\"}}";
                for (boolean async : new boolean[] {false, true}) {
                    server.enqueue(status, body, Collections.singletonMap("X-Request-Id", "test-permissions"));
                    ApiException error;
                    if (async) {
                        CompletionException failed = assertThrows(CompletionException.class,
                                () -> account.balanceAsync().join());
                        assertTrue(failed.getCause() instanceof ApiException);
                        error = (ApiException) failed.getCause();
                    } else {
                        error = assertThrows(ApiException.class, account::balance);
                    }
                    assertEquals(code, error.code());
                    assertEquals(status, error.statusCode());
                    assertEquals("test-permissions", error.requestId());
                    assertTrue(error.getMessage().contains("denied"));
                    assertEquals("/v1/openapi/balance", server.take().path());
                }
            }
            server.enqueue(200, "{\"available\":\"0.000\"}");
            assertEquals("0.000", account.balance().get("available").textValue());
        }
    }

    @Test
    void readsBalancesAndKeyMetadataInBothModes() throws Exception {
        try (TestApi server = new TestApi(); DcMarket client = server.client()) {
            Account account = client.account();
            String amount = "12345678901234567890.00000000000000000010";
            for (boolean async : new boolean[] {false, true}) {
                server.enqueue(200, "{\"available\":\"" + amount + "\",\"current\":\"-0.0001\"}");
                JsonNode balance = async ? account.balanceAsync().join() : account.balance();
                assertTrue(balance.get("available").isTextual());
                assertEquals(amount, balance.get("available").textValue());
                assertEquals("-0.0001", balance.get("current").textValue());
                CapturedRequest request = server.take();
                assertEquals("GET", request.method());
                assertEquals("/v1/openapi/balance", request.path());
                assertEquals("", request.body());

                server.enqueue(200, "{\"data\":[{\"key_prefix\":\"example\",\"quota_remaining\":null}]}");
                JsonNode page = async ? account.keysAsync().join() : account.keys();
                assertTrue(page.at("/data/0/quota_remaining").isNull());
                assertEquals("example", page.at("/data/0/key_prefix").asText());
                assertEquals("/v1/openapi/keys?page=1&page_size=20", server.take().path());
                server.enqueue(200, "{\"page\":2,\"data\":[]}");
                JsonNode next = async ? account.keysAsync(2, 100).join() : account.keys(2, 100);
                assertEquals(2, next.get("page").asInt());
                assertEquals("/v1/openapi/keys?page=2&page_size=100", server.take().path());
            }
        }
    }

    @Test
    void defaultAndFilteredUsageShareTheSameWireContract() throws Exception {
        try (TestApi server = new TestApi(); DcMarket client = server.client()) {
            Account account = client.account();
            LocalDate start = LocalDate.of(2024, 1, 1);
            LocalDate end = start.plusDays(91);
            String model = "A+B&\u4e2d";
            for (boolean async : new boolean[] {false, true}) {
                server.enqueue(200, "{\"summary\":{\"cost\":\"0.0000\"}}");
                JsonNode defaults = async ? account.usageSummaryAsync().join() : account.usageSummary();
                assertEquals("0.0000", defaults.at("/summary/cost").textValue());
                assertEquals("/v1/openapi/usage/summary?group_by=day", server.take().path());
                server.enqueue(200, "{\"extra\":42}");
                JsonNode grouped = async ? account.usageSummaryAsync(start, end, "model").join()
                        : account.usageSummary(start, end, "model");
                assertEquals(42, grouped.get("extra").asInt());
                assertEquals("/v1/openapi/usage/summary?start=2024-01-01&end=2024-04-01&group_by=model",
                        server.take().path());

                server.enqueue(200, "{\"data\":[]}");
                JsonNode all = async ? account.usageRecordsAsync().join() : account.usageRecords();
                assertTrue(all.get("data").isArray());
                assertEquals("/v1/openapi/usage/records?page=1&page_size=20", server.take().path());
                server.enqueue(200, "{\"data\":[{\"cost\":\"2.50000\"}]}");
                JsonNode filtered = async ? account.usageRecordsAsync(null, end, model, 2, 1).join()
                        : account.usageRecords(null, end, model, 2, 1);
                assertEquals("2.50000", filtered.at("/data/0/cost").textValue());
                assertEquals("/v1/openapi/usage/records?end=2024-04-01&model=A%2BB%26%E4%B8%AD&page=2&page_size=1",
                        server.take().path());
            }

            server.enqueue(200, "{}");
            account.usageSummary(start, start, "day");
            assertEquals("/v1/openapi/usage/summary?start=2024-01-01&end=2024-01-01&group_by=day", server.take().path());
            server.enqueue(200, "{}");
            account.usageRecords(start, null, null, 1, 1);
            assertEquals("/v1/openapi/usage/records?start=2024-01-01&page=1&page_size=1", server.take().path());
        }
    }

    @Test
    void rejectsInvalidDatesGroupsAndPageBoundsBeforeSending() throws Exception {
        try (TestApi server = new TestApi(); DcMarket client = server.client()) {
            Account account = client.account();
            LocalDate start = LocalDate.of(2024, 2, 29);
            for (LocalDate end : new LocalDate[] {start.minusDays(1), start.plusDays(92)}) {
                assertThrows(IllegalArgumentException.class, () -> account.usageSummary(start, end, "day"));
                assertThrows(IllegalArgumentException.class, () -> account.usageRecordsAsync(start, end, null, 1, 20));
            }
            for (String group : new String[] {"", "month", null}) {
                assertThrows(IllegalArgumentException.class, () -> account.usageSummaryAsync(null, null, group));
            }
            assertThrows(IllegalArgumentException.class, () -> account.usageSummary(LocalDate.MIN, null, "day"));
            assertThrows(IllegalArgumentException.class, () -> account.usageRecordsAsync(null, LocalDate.MAX, null, 1, 1));
            for (int[] page : new int[][] {{0, 1}, {-1, 20}, {1, 0}, {1, 101}}) {
                assertThrows(IllegalArgumentException.class, () -> account.keysAsync(page[0], page[1]));
                assertThrows(IllegalArgumentException.class, () -> account.usageRecords(null, null, null, page[0], page[1]));
            }
            server.enqueue(200, "{}");
            account.balance();
            assertEquals("/v1/openapi/balance", server.take().path());
        }
    }
}
