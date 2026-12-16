package com.fraud.detection.backend.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.fraud.detection.backend.exception.MlServiceException;
import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class MlScoringClientTest {

    private static final String API_KEY = "test-key-not-for-client";
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void sendsApiKeyAndReturnsMlContract() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ml.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        String response = """
                {
                  "status": "SUCCESS",
                  "total": 1,
                  "model_version": "fraud_detection_v1",
                  "results": [{
                    "anomaly_score": 40.0,
                    "fraud_probability": 75.0,
                    "top_features": [{"feature": "v14", "importance": 0.25}],
                    "model_version": "fraud_detection_v1"
                  }]
                }
                """;
        MlScoreRequest request = new MlScoreRequest(List.of(transaction()));

        server.expect(requestTo("http://ml.test/score"))
                .andExpect(method(POST))
                .andExpect(header("X-API-Key", API_KEY))
                .andExpect(clientRequest -> {
                    JsonNode body = objectMapper.readTree(
                            ((MockClientHttpRequest) clientRequest).getBodyAsBytes()
                    );
                    assertEquals(1, body.path("transactions").size());
                    assertEquals(
                            30,
                            body.path("transactions").get(0).size(),
                            body.toPrettyString()
                    );
                    assertEquals(
                            1000,
                            body.path("transactions").get(0).path("time").asInt()
                    );
                })
                .andRespond(withSuccess(response, MediaType.APPLICATION_JSON));

        MlScoringClient client = new MlScoringClient(builder.build(), API_KEY);

        client.score(request);

        server.verify();
    }

    @Test
    void doesNotExposeMlErrorBodyToCaller() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ml.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://ml.test/score"))
                .andExpect(method(POST))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"detail\":\"sensitive-upstream-detail\"}"));

        MlScoringClient client = new MlScoringClient(builder.build(), API_KEY);
        MlServiceException exception = assertThrows(
                MlServiceException.class,
                () -> client.score(
                        new MlScoreRequest(List.of(transaction()))
                )
        );

        assertFalse(exception.getMessage().contains("sensitive-upstream-detail"));
        assertFalse(exception.getMessage().contains(API_KEY));
        server.verify();
    }

    @Test
    void mapsTimeoutToGatewayTimeoutAndConnectionRefusedToServiceUnavailable() {
        RestClient.Builder timeoutBuilder = RestClient.builder().baseUrl("http://ml.test");
        MockRestServiceServer timeoutServer = MockRestServiceServer.bindTo(timeoutBuilder).build();
        timeoutServer.expect(requestTo("http://ml.test/score"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        MlScoringClient timeoutClient = new MlScoringClient(timeoutBuilder.build(), API_KEY);
        MlServiceException timeoutEx = assertThrows(
                MlServiceException.class,
                () -> timeoutClient.score(new MlScoreRequest(List.of(transaction())))
        );
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, timeoutEx.getStatus());

        RestClient.Builder unavailableBuilder = RestClient.builder().baseUrl("http://ml.test");
        MockRestServiceServer unavailableServer = MockRestServiceServer.bindTo(unavailableBuilder).build();
        unavailableServer.expect(requestTo("http://ml.test/score"))
                .andRespond(withException(new IOException("Connection refused")));

        MlScoringClient unavailableClient = new MlScoringClient(unavailableBuilder.build(), API_KEY);
        MlServiceException unavailableEx = assertThrows(
                MlServiceException.class,
                () -> unavailableClient.score(new MlScoreRequest(List.of(transaction())))
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, unavailableEx.getStatus());
    }

    @Test
    void fetchesMetricsWithApiKey() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://ml.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://ml.test/metrics"))
                .andExpect(method(GET))
                .andExpect(header("X-API-Key", API_KEY))
                .andRespond(withSuccess("{\"status\":\"SUCCESS\",\"model_version\":\"v1\"}", MediaType.APPLICATION_JSON));

        MlScoringClient client = new MlScoringClient(builder.build(), API_KEY);
        Map<String, Object> metrics = client.getMetrics();
        assertNotNull(metrics);
        assertEquals("v1", metrics.get("model_version"));
        server.verify();
    }

    private Map<String, Object> transaction() {
        Map<String, Object> transaction = new LinkedHashMap<>();
        transaction.put("time", 1000);
        transaction.put("amount", 250.5);
        for (int i = 1; i <= 28; i++) {
            transaction.put("v" + i, 0.1);
        }
        return transaction;
    }

}
