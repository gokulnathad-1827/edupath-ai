package com.edupath.edupathservice.controller;

import com.edupath.edupathservice.config.CorsConfig;
import com.edupath.edupathservice.config.JwtProperties;
import com.edupath.edupathservice.config.SecurityConfig;
import com.edupath.edupathservice.dto.ai.CareerRecommendationResponseDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationResponseDTO;
import com.edupath.edupathservice.exception.AiServiceException;
import com.edupath.edupathservice.exception.GlobalExceptionHandler;
import com.edupath.edupathservice.security.JwtAuthFilter;
import com.edupath.edupathservice.security.JwtUtil;
import com.edupath.edupathservice.service.AiProxyService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AiProxyController.class)
@Import({
        SecurityConfig.class,
        CorsConfig.class,
        JwtAuthFilter.class,
        JwtUtil.class,
        JwtProperties.class,
        GlobalExceptionHandler.class
})
@TestPropertySource(properties = {
        "jwt.secret=test-only-signing-key-at-least-32-bytes-long!",
        "cors.origins=http://localhost:5173,http://127.0.0.1:5173"
})
class AiProxyControllerSecurityTest {

    private static final String TEST_SECRET = "test-only-signing-key-at-least-32-bytes-long!";

    private static final String VALID_CAREER_JSON = """
            {
              "interests": ["Computer Science", "Math"],
              "computerSkills": "Advanced",
              "overallPercentage": 88.5,
              "careerGoal": "Software Engineer"
            }
            """;

    private static final String VALID_EXPLANATION_JSON = """
            {
              "dropout_risk": "Low",
              "confidence": 91.5,
              "student": {
                "age": 15,
                "gender": "Female",
                "grade": 10,
                "attendance_percentage": 94.0,
                "previous_percentage": 85.0,
                "current_percentage": 90.0,
                "mathematics_score": 92.0,
                "science_score": 89.0,
                "english_score": 87.0,
                "computer_score": 95.0,
                "assignment_completion_rate": 93.0,
                "study_hours_per_day": 3.5,
                "behavior_score": 9.0,
                "parental_support": "High",
                "previous_failures": 0,
                "academic_trend": "Improving"
              }
            }
            """;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AiProxyService aiProxyService;

    @Test
    void anonymousRequestsReceiveFixedJson401OnBothEndpoints() throws Exception {
        mockMvc.perform(post("/api/ai/career-recommendation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CAREER_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Authentication required"));

        mockMvc.perform(post("/api/ai/dropout-explanation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_EXPLANATION_JSON))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Authentication required"));

        verifyNoInteractions(aiProxyService);
    }

    @Test
    void authenticatedStudentAndAdminCanInvokeBothProxyEndpointsWithPreservedContracts() throws Exception {
        CareerRecommendationResponseDTO careerRes = CareerRecommendationResponseDTO.builder()
                .summary("Strong technical profile")
                .topCareerRecommendations(List.of(
                        CareerRecommendationResponseDTO.CareerRecommendationItemDTO.builder()
                                .career("Backend Engineer")
                                .matchPercentage(90)
                                .reason("Strong CS skills")
                                .requiredSkills(List.of("Java", "SQL"))
                                .build()
                ))
                .recommendedSkillsToLearn(List.of("Spring Boot"))
                .learningRoadmap(List.of(
                        CareerRecommendationResponseDTO.LearningRoadmapStepDTO.builder()
                                .step(1)
                                .title("Core Java")
                                .description("Master fundamentals")
                                .build()
                ))
                .finalAdvice("Keep building")
                .build();

        DropoutExplanationResponseDTO explanationRes = DropoutExplanationResponseDTO.builder()
                .dropoutRisk("Low")
                .confidence(91.5)
                .explanation("Consistent improvement")
                .keyFactors(List.of("High attendance"))
                .recommendations(DropoutExplanationResponseDTO.RoleRecommendationsDTO.builder()
                        .student(List.of("Continue routine"))
                        .teacher(List.of("Offer advanced tasks"))
                        .parent(List.of("Encourage balance"))
                        .counselor(List.of("Quarterly check-in"))
                        .build())
                .aiProvider("ollama")
                .model("llama3.2:3b")
                .ollamaAvailable(true)
                .build();

        when(aiProxyService.getCareerRecommendation(any())).thenReturn(careerRes);
        when(aiProxyService.getDropoutExplanation(any())).thenReturn(explanationRes);

        for (String role : List.of("ROLE_STUDENT", "ROLE_ADMIN")) {
            String jwt = token(role);

            mockMvc.perform(post("/api/ai/career-recommendation")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_CAREER_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.summary").value("Strong technical profile"))
                    .andExpect(jsonPath("$.topCareerRecommendations[0].matchPercentage").value(90))
                    .andExpect(jsonPath("$.learningRoadmap[0].step").value(1));

            mockMvc.perform(post("/api/ai/dropout-explanation")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_EXPLANATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.dropout_risk").value("Low"))
                    .andExpect(jsonPath("$.key_factors[0]").value("High attendance"))
                    .andExpect(jsonPath("$.ai_provider").value("ollama"))
                    .andExpect(jsonPath("$.ollama_available").value(true));
        }
    }

    @Test
    void invalidRequestBodiesReturn400WithFieldErrors() throws Exception {
        String jwt = token("ROLE_STUDENT");

        mockMvc.perform(post("/api/ai/career-recommendation")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"overallPercentage\": 150.0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.interests").exists())
                .andExpect(jsonPath("$.fieldErrors.overallPercentage").exists());

        mockMvc.perform(post("/api/ai/dropout-explanation")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dropout_risk\":\"\",\"confidence\":120.0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.dropoutRisk").exists())
                .andExpect(jsonPath("$.fieldErrors.confidence").exists())
                .andExpect(jsonPath("$.fieldErrors.student").exists());

        verifyNoInteractions(aiProxyService);
    }

    @Test
    void aiServiceExceptionMapsToSanitizedHttpStatus() throws Exception {
        String jwt = token("ROLE_STUDENT");
        when(aiProxyService.getCareerRecommendation(any()))
                .thenThrow(new AiServiceException(HttpStatus.GATEWAY_TIMEOUT, "AI service request timed out."));

        mockMvc.perform(post("/api/ai/career-recommendation")
                        .header("Authorization", "Bearer " + jwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_CAREER_JSON))
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.status").value(504))
                .andExpect(jsonPath("$.message").value("AI service request timed out."));
    }

    private String token(String role) {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject("user@example.test")
                .issuer("EduPath-Auth-Service")
                .claim("role", role)
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }
}
