package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.ai.CareerAssessmentRequestDTO;
import com.edupath.edupathservice.dto.ai.CareerRecommendationResponseDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationRequestDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationResponseDTO;
import com.edupath.edupathservice.exception.AiServiceException;
import com.edupath.edupathservice.service.AiProxyService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;

@Service
@Slf4j
public class AiProxyServiceImpl implements AiProxyService {

    static final String INTERNAL_API_KEY_HEADER = "X-Internal-API-Key";
    private static final String CAREER_RECOMMENDATION_PATH = "/api/ai/career-recommendation";
    private static final String DROPOUT_EXPLANATION_PATH = "/api/ai/dropout-explanation";

    private final RestTemplate aiProxyRestTemplate;

    @Value("${ai.service.base-url:http://localhost:8084}")
    private String aiServiceBaseUrl;

    @Value("${ai.service.internal-api-key:}")
    private String internalApiKey;

    public AiProxyServiceImpl(@Qualifier("aiProxyRestTemplate") RestTemplate aiProxyRestTemplate) {
        this.aiProxyRestTemplate = aiProxyRestTemplate;
    }

    @Override
    public CareerRecommendationResponseDTO getCareerRecommendation(CareerAssessmentRequestDTO request) {
        return forwardPost(
                CAREER_RECOMMENDATION_PATH,
                request,
                CareerRecommendationResponseDTO.class,
                "career-recommendation"
        );
    }

    @Override
    public DropoutExplanationResponseDTO getDropoutExplanation(DropoutExplanationRequestDTO request) {
        return forwardPost(
                DROPOUT_EXPLANATION_PATH,
                request,
                DropoutExplanationResponseDTO.class,
                "dropout-explanation"
        );
    }

    private <REQ, RES> RES forwardPost(String path, REQ request, Class<RES> responseType, String operationName) {
        String configuredKey = internalApiKey == null ? "" : internalApiKey.trim();
        if (configuredKey.isEmpty()) {
            log.error("AI proxy aborted for [{}]: internal API key is not configured.", operationName);
            throw new AiServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI service authentication is not configured."
            );
        }

        String normalizedBaseUrl = (aiServiceBaseUrl == null ? "" : aiServiceBaseUrl.trim()).replaceAll("/+$", "");
        String targetUrl = normalizedBaseUrl + path;

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set(INTERNAL_API_KEY_HEADER, configuredKey);
        HttpEntity<REQ> entity = new HttpEntity<>(request, headers);

        try {
            ResponseEntity<RES> response = aiProxyRestTemplate.postForEntity(targetUrl, entity, responseType);
            if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                log.warn("AI proxy [{}] received unexpected empty/non-2xx response (status={}).",
                        operationName, response.getStatusCode().value());
                throw new AiServiceException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "AI service is temporarily unavailable."
                );
            }
            return response.getBody();
        } catch (AiServiceException ex) {
            throw ex;
        } catch (HttpStatusCodeException ex) {
            int code = ex.getStatusCode().value();
            if (code == 401 || code == 403) {
                log.error("AI proxy [{}] upstream authentication rejected (status={}).", operationName, code);
                throw new AiServiceException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "AI service is temporarily unavailable."
                );
            }
            if (code == 400) {
                log.warn("AI proxy [{}] upstream rejected request (status=400).", operationName);
                throw new AiServiceException(HttpStatus.BAD_REQUEST, "Invalid AI request.");
            }
            if (code == 413) {
                log.warn("AI proxy [{}] upstream rejected oversized request (status=413).", operationName);
                throw new AiServiceException(HttpStatus.PAYLOAD_TOO_LARGE, "AI request payload is too large.");
            }
            if (code == 422) {
                log.warn("AI proxy [{}] upstream validation failed (status=422).", operationName);
                throw new AiServiceException(HttpStatus.UNPROCESSABLE_ENTITY, "AI request failed validation.");
            }
            log.warn("AI proxy [{}] upstream error (status={}).", operationName, code);
            throw new AiServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI service is temporarily unavailable."
            );
        } catch (ResourceAccessException ex) {
            if (isTimeoutCause(ex)) {
                log.warn("AI proxy [{}] timed out ({}).", operationName, ex.getClass().getSimpleName());
                throw new AiServiceException(HttpStatus.GATEWAY_TIMEOUT, "AI service request timed out.");
            }
            log.warn("AI proxy [{}] connectivity failure ({}).", operationName, ex.getClass().getSimpleName());
            throw new AiServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI service is temporarily unavailable."
            );
        } catch (Exception ex) {
            log.error("AI proxy [{}] unexpected failure ({}).", operationName, ex.getClass().getSimpleName());
            throw new AiServiceException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI service is temporarily unavailable."
            );
        }
    }

    private boolean isTimeoutCause(Throwable ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SocketTimeoutException) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}
