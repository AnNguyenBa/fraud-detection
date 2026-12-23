package com.fraud.detection.backend.service;

import com.fraud.detection.backend.exception.MlServiceException;
import com.fraud.detection.backend.model.dto.request.MlScoreRequest;
import com.fraud.detection.backend.model.dto.response.MlScoreResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class MlScoringClient {

    private static final Logger logger =
            LoggerFactory.getLogger(MlScoringClient.class);

    private final RestClient restClient;
    private final String apiKey;

    public MlScoringClient(
            RestClient mlRestClient,
            @Value("${ml-service.api-key}") String apiKey
    ) {
        this.restClient = mlRestClient;
        this.apiKey = apiKey;

        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "Chưa cấu hình ML_API_KEY"
            );
        }
    }

    public MlScoreResponse score(MlScoreRequest request) {
        return score(request, null, null);
    }

    public MlScoreResponse score(
            MlScoreRequest request,
            String targetModelVersion,
            String correlationId
    ) {
        if (request == null
                || request.transactions() == null
                || request.transactions().isEmpty()) {
            throw new MlServiceException(
                    "Dữ liệu gửi đến ML Service không được để trống",
                    HttpStatus.BAD_REQUEST
            );
        }

        try {
            List<Map<String, Double>> transactions =
                    request.transactions().stream()
                            .map(this::toTransactionPayload)
                            .toList();

            RestClient.RequestBodySpec spec = restClient.post()
                    .uri("/score")
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("X-API-Key", apiKey);

            if (targetModelVersion != null && !targetModelVersion.isBlank()) {
                spec = spec.header("X-Model-Version", targetModelVersion.trim());
            }
            if (correlationId != null && !correlationId.isBlank()) {
                spec = spec.header("X-Correlation-ID", correlationId.trim());
            }

            return spec.body(Map.of("transactions", transactions))
                    .retrieve()
                    .body(MlScoreResponse.class);
        } catch (ResourceAccessException ex) {
            throw mapConnectionException(ex);
        } catch (RestClientResponseException ex) {
            logger.warn("ML Service returned HTTP status {}",
                    ex.getStatusCode().value());
            throw new MlServiceException(
                    "ML Service từ chối hoặc không xử lý được yêu cầu",
                    HttpStatus.BAD_GATEWAY
            );
        } catch (RestClientException ex) {
            logger.warn("ML Service response could not be processed");
            throw new MlServiceException(
                    "Không thể xử lý phản hồi từ ML Service",
                    HttpStatus.BAD_GATEWAY
            );
        }
    }

    public Map<String, Object> getMetrics() {
        return getMap("/metrics", "Không thể lấy thông số mô hình từ ML Service");
    }

    public Map<String, Object> getRegistry() {
        return getMap("/registry", "Không thể lấy danh sách phiên bản mô hình từ ML Service");
    }

    public Map<String, Object> promoteModel(String version, String reason) {
        return postMap(
                "/registry/promote",
                Map.of("version", version, "reason", reason == null ? "" : reason),
                "Không thể kích hoạt phiên bản mô hình trên ML Service"
        );
    }

    public Map<String, Object> rollbackModel(String version, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (version != null && !version.isBlank()) {
            body.put("version", version.trim());
        }
        body.put("reason", reason == null ? "" : reason);
        return postMap(
                "/registry/rollback",
                body,
                "Không thể rollback phiên bản mô hình trên ML Service"
        );
    }

    public Map<String, Object> getMonitoringSummary() {
        return getMap("/monitoring/summary", "Không thể lấy dữ liệu giám sát từ ML Service");
    }

    private Map<String, Object> getMap(String uri, String errorMessage) {
        try {
            return restClient.get()
                    .uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("X-API-Key", apiKey)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
        } catch (ResourceAccessException ex) {
            throw mapConnectionException(ex);
        } catch (RestClientResponseException ex) {
            logger.warn("ML Service {} returned HTTP status {}", uri, ex.getStatusCode().value());
            throw new MlServiceException(errorMessage, HttpStatus.BAD_GATEWAY);
        } catch (RestClientException ex) {
            logger.warn("ML Service {} response could not be processed", uri);
            throw new MlServiceException(errorMessage, HttpStatus.BAD_GATEWAY);
        }
    }

    private Map<String, Object> postMap(String uri, Map<String, Object> payload, String errorMessage) {
        try {
            return restClient.post()
                    .uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("X-API-Key", apiKey)
                    .body(payload)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {
                    });
        } catch (ResourceAccessException ex) {
            throw mapConnectionException(ex);
        } catch (RestClientResponseException ex) {
            logger.warn("ML Service {} returned HTTP status {}", uri, ex.getStatusCode().value());
            throw new MlServiceException(errorMessage, HttpStatus.BAD_GATEWAY);
        } catch (RestClientException ex) {
            logger.warn("ML Service {} response could not be processed", uri);
            throw new MlServiceException(errorMessage, HttpStatus.BAD_GATEWAY);
        }
    }

    private MlServiceException mapConnectionException(ResourceAccessException ex) {
        boolean timedOut = hasSocketTimeoutCause(ex);
        logger.warn("ML Service request failed: {}",
                timedOut ? "timeout" : "connection unavailable");
        return new MlServiceException(
                timedOut
                        ? "ML Service không phản hồi trong thời gian cho phép"
                        : "Không thể kết nối đến ML Service",
                timedOut
                        ? HttpStatus.GATEWAY_TIMEOUT
                        : HttpStatus.SERVICE_UNAVAILABLE
        );
    }

    private Map<String, Double> toTransactionPayload(Map<String, Object> transaction) {
        Map<String, Double> values = new LinkedHashMap<>();
        transaction.forEach((key, value) -> {
            if (value instanceof Number number) {
                values.put(key, number.doubleValue());
            } else {
                throw new MlServiceException(
                        "Giá trị trường " + key + " phải là số",
                        HttpStatus.BAD_REQUEST
                );
            }
        });
        return values;
    }

    private boolean hasSocketTimeoutCause(Throwable throwable) {
        Throwable cause = throwable;
        while (cause != null) {
            if (cause instanceof SocketTimeoutException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
