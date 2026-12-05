package com.dcaidc.dcmarket;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

class ModelsTest {
    @Test
    void missingModelPreservesNotFoundError() throws Exception {
        try (TestApi server = new TestApi(); DcMarket client = server.client()) {
            Models models = client.models();
            String body = "{\"error\":{\"code\":\"model_not_found\",\"message\":\"Unknown model\"}}";
            server.enqueue(404, body);
            ApiException sync = assertThrows(ApiException.class, () -> models.get("missing"));
            assertEquals(404, sync.statusCode());
            assertEquals("model_not_found", sync.code());
            server.enqueue(404, body);
            CompletionException failed = assertThrows(CompletionException.class, () -> models.getAsync("missing").join());
            assertTrue(failed.getCause() instanceof ApiException);
            ApiException async = (ApiException) failed.getCause();
            assertEquals(404, async.statusCode());
            assertEquals("model_not_found", async.code());
        }
    }

    @Test
    void syncAndAsyncReturnCatalogAndPreserveUnknownFields() throws Exception {
        try (TestApi server = new TestApi(); DcMarket client = server.client()) {
            Models models = client.models();
            for (boolean async : new boolean[] {false, true}) {
                server.enqueue(200, "{\"data\":[{\"id\":\"alpha\"}],\"extra\":{\"cursor\":2}}");
                JsonNode catalog = async ? models.listAsync().join() : models.list();
                assertEquals("alpha", catalog.at("/data/0/id").asText());
                assertEquals(2, catalog.at("/extra/cursor").asInt());
                CapturedRequest catalogCall = server.take();
                assertEquals("GET", catalogCall.method());
                assertEquals("/v1/models", catalogCall.path());
                assertEquals("", catalogCall.body());

                String id = "\u6a21\u578b A?%#";
                server.enqueue(200, "{\"id\":\"alpha\",\"supported_endpoint_types\":[\"video\"]}");
                JsonNode model = async ? models.getAsync(id).join() : models.get(id);
                assertEquals("video", model.at("/supported_endpoint_types/0").asText());
                CapturedRequest modelCall = server.take();
                assertEquals("GET", modelCall.method());
                assertEquals("/v1/models/%E6%A8%A1%E5%9E%8B%20A%3F%25%23", modelCall.path());
            }
        }
    }

    @Test
    void rejectsInvalidIdsBeforeRequesting() throws Exception {
        try (TestApi server = new TestApi(); DcMarket client = server.client()) {
            Models models = client.models();
            for (String id : new String[] {null, "", " ", ".", "..", "a/b", "a\\b"}) {
                assertThrows(IllegalArgumentException.class, () -> models.get(id));
                assertThrows(IllegalArgumentException.class, () -> models.getAsync(id));
            }
            server.enqueue(200, "{\"id\":\"valid\"}");
            assertEquals("valid", models.get("valid").get("id").asText());
            assertEquals("/v1/models/valid", server.take().path());
        }
    }
}
