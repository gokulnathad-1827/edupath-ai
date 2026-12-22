package com.edupath.edupathservice.service.impl;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.edupath.edupathservice.dto.StudentAiFeatureDTO;
import com.edupath.edupathservice.dto.ai.CareerAssessmentRequestDTO;
import com.edupath.edupathservice.dto.ai.CareerRecommendationResponseDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationRequestDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationResponseDTO;
import com.edupath.edupathservice.exception.AiServiceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiProxyServiceImplTest {

    private static final String TEST_KEY = "test-only-internal-api-key-987654";

    @Mock
    private RestTemplate aiProxyRestTemplate;

    private AiProxyServiceImpl service;
    private Logger logger;
    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void setUp() {
        service = new AiProxyServiceImpl(aiProxyRestTemplate);
        ReflectionTestUtils.setField(service, "aiServiceBaseUrl", "http://localhost:8084/");
        ReflectionTestUtils.setField(service, "internalApiKey", TEST_KEY);

        logger = (Logger) LoggerFactory.getLogger(AiProxyServiceImpl.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        logger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logAppender);
    }

    private CareerAssessmentRequestDTO sampleCareerRequest() {
        return CareerAssessmentRequestDTO.builder()
                .interests(List.of("Computer Science"))
                .computerSkills("Advanced")
                .overallPercentage(88.0)
                .careerGoal("Software Engineer")
                .build();
    }

    private DropoutExplanationRequestDTO sampleExplanationRequest() {
        return DropoutExplanationRequestDTO.builder()
                .dropoutRisk("Low")
                .confidence(91.0)
                .student(StudentAiFeatureDTO.builder()
                        .age(15)
                        .gender("Female")
                        .grade(10)
                        .attendancePercentage(95.0)
                        .previousPercentage(85.0)
                        .currentPercentage(90.0)
                        .mathematicsScore(91.0)
                        .scienceScore(89.0)
                        .englishScore(88.0)
                        .computerScore(93.0)
                        .assignmentCompletionRate(94.0)
                        .studyHoursPerDay(3.0)
                        .behaviorScore(9.0)
                        .parentalSupport("High")
                        .previousFailures(0)
                        .academicTrend("Improving")
                        .build())
                .build();
    }

    @Test
    void careerRecommendationForwardsPayloadWithInternalHeaderAndNormalizedUrl() {
        CareerAssessmentRequestDTO request = sampleCareerRequest();
        CareerRecommendationResponseDTO expected = CareerRecommendationResponseDTO.builder()
                .summary("Strong tech profile")
                .finalAdvice("Keep building projects")
                .build();
        when(aiProxyRestTemplate.postForEntity(
                eq("http://localhost:8084/api/ai/career-recommendation"),
                any(HttpEntity.class),
                eq(CareerRecommendationResponseDTO.class)
        )).thenReturn(ResponseEntity.ok(expected));

        CareerRecommendationResponseDTO actual = service.getCareerRecommendation(request);

        assertEquals("Strong tech profile", actual.getSummary());
        ArgumentCaptor<HttpEntity<CareerAssessmentRequestDTO>> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(aiProxyRestTemplate).postForEntity(
                eq("http://localhost:8084/api/ai/career-recommendation"),
                captor.capture(),
                eq(CareerRecommendationResponseDTO.class)
        );
        assertEquals(TEST_KEY, captor.getValue().getHeaders().getFirst("X-Internal-API-Key"));
        assertEquals(MediaType.APPLICATION_JSON, captor.getValue().getHeaders().getContentType());
        assertSame(request, captor.getValue().getBody());
        assertNoSecretInLogs();
    }

    @Test
    void dropoutExplanationForwardsPayloadWithInternalHeader() {
        DropoutExplanationRequestDTO request = sampleExplanationRequest();
        DropoutExplanationResponseDTO expected = DropoutExplanationResponseDTO.builder()
                .dropoutRisk("Low")
                .confidence(91.0)
                .explanation("Consistent performance")
                .aiProvider("ollama")
                .model("llama3.2:3b")
                .ollamaAvailable(true)
                .build();
        when(aiProxyRestTemplate.postForEntity(
                eq("http://localhost:8084/api/ai/dropout-explanation"),
                any(HttpEntity.class),
                eq(DropoutExplanationResponseDTO.class)
        )).thenReturn(ResponseEntity.ok(expected));

        DropoutExplanationResponseDTO actual = service.getDropoutExplanation(request);

        assertEquals("ollama", actual.getAiProvider());
        ArgumentCaptor<HttpEntity<DropoutExplanationRequestDTO>> captor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(aiProxyRestTemplate).postForEntity(
                eq("http://localhost:8084/api/ai/dropout-explanation"),
                captor.capture(),
                eq(DropoutExplanationResponseDTO.class)
        );
        assertEquals(TEST_KEY, captor.getValue().getHeaders().getFirst("X-Internal-API-Key"));
        assertSame(request, captor.getValue().getBody());
        assertNoSecretInLogs();
    }

    @Test
    void missingOrBlankInternalKeyFailsClosedWith503WithoutCallingUpstream() {
        for (String badKey : new String[]{null, "", "   "}) {
            ReflectionTestUtils.setField(service, "internalApiKey", badKey);
            AiServiceException ex = assertThrows(
                    AiServiceException.class,
                    () -> service.getCareerRecommendation(sampleCareerRequest())
            );
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
            assertEquals("AI service authentication is not configured.", ex.getMessage());
        }
        verifyNoInteractions(aiProxyRestTemplate);
    }

    @Test
    void upstream401And403MapToSanitized503NeverFrontend401() {
        String rawSecretBody = "SECRET_UPSTREAM_BODY_" + TEST_KEY;
        for (HttpStatus upstreamStatus : List.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN)) {
            when(aiProxyRestTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(CareerRecommendationResponseDTO.class)))
                    .thenThrow(HttpClientErrorException.create(
                            upstreamStatus,
                            upstreamStatus.getReasonPhrase(),
                            null,
                            rawSecretBody.getBytes(StandardCharsets.UTF_8),
                            StandardCharsets.UTF_8
                    ));

            AiServiceException ex = assertThrows(
                    AiServiceException.class,
                    () -> service.getCareerRecommendation(sampleCareerRequest())
            );
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
            assertFalse(ex.getMessage().contains(TEST_KEY));
            assertFalse(ex.getMessage().contains("SECRET_UPSTREAM_BODY"));
        }
        assertNoSecretInLogs();
    }

    @Test
    void upstream400And413And422MapToGenericStatuses() {
        String rawSecretBody = "RAW_VALIDATION_INTERNAL_INFO";
        HttpStatus[] statuses = {HttpStatus.BAD_REQUEST, HttpStatus.PAYLOAD_TOO_LARGE, HttpStatus.UNPROCESSABLE_ENTITY};
        for (HttpStatus status : statuses) {
            when(aiProxyRestTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(CareerRecommendationResponseDTO.class)))
                    .thenThrow(HttpClientErrorException.create(
                            status,
                            status.getReasonPhrase(),
                            null,
                            rawSecretBody.getBytes(StandardCharsets.UTF_8),
                            StandardCharsets.UTF_8
                    ));

            AiServiceException ex = assertThrows(
                    AiServiceException.class,
                    () -> service.getCareerRecommendation(sampleCareerRequest())
            );
            assertEquals(status, ex.getStatus());
            assertFalse(ex.getMessage().contains(rawSecretBody));
        }
        assertNoRawTextInLogs(rawSecretBody);
    }

    @Test
    void upstream500And503MapToSanitized503() {
        String rawSecretBody = "PYTHON_TRACEBACK_SECRET_VALUE";
        for (HttpStatus status : List.of(HttpStatus.INTERNAL_SERVER_ERROR, HttpStatus.SERVICE_UNAVAILABLE)) {
            when(aiProxyRestTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(DropoutExplanationResponseDTO.class)))
                    .thenThrow(HttpServerErrorException.create(
                            status,
                            status.getReasonPhrase(),
                            null,
                            rawSecretBody.getBytes(StandardCharsets.UTF_8),
                            StandardCharsets.UTF_8
                    ));

            AiServiceException ex = assertThrows(
                    AiServiceException.class,
                    () -> service.getDropoutExplanation(sampleExplanationRequest())
            );
            assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
            assertFalse(ex.getMessage().contains(rawSecretBody));
        }
        assertNoRawTextInLogs(rawSecretBody);
    }

    @Test
    void readTimeoutMapsTo504AndConnectionFailureMapsTo503() {
        when(aiProxyRestTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(CareerRecommendationResponseDTO.class)))
                .thenThrow(new ResourceAccessException("Read timed out", new SocketTimeoutException("read timeout")));

        AiServiceException timeoutEx = assertThrows(
                AiServiceException.class,
                () -> service.getCareerRecommendation(sampleCareerRequest())
        );
        assertEquals(HttpStatus.GATEWAY_TIMEOUT, timeoutEx.getStatus());

        when(aiProxyRestTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(CareerRecommendationResponseDTO.class)))
                .thenThrow(new ResourceAccessException("Connection refused", new ConnectException("refused")));

        AiServiceException connEx = assertThrows(
                AiServiceException.class,
                () -> service.getCareerRecommendation(sampleCareerRequest())
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, connEx.getStatus());
        assertNoSecretInLogs();
    }

    private void assertNoSecretInLogs() {
        assertNoRawTextInLogs(TEST_KEY);
    }

    private void assertNoRawTextInLogs(String sensitive) {
        for (ILoggingEvent event : logAppender.list) {
            assertFalse(event.getFormattedMessage().contains(sensitive),
                    "Sensitive value leaked into log: " + event.getFormattedMessage());
        }
    }
}
