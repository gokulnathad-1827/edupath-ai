package com.edupath.careerservice.controller;

import com.edupath.careerservice.config.CorsConfig;
import com.edupath.careerservice.config.JwtProperties;
import com.edupath.careerservice.config.SecurityConfig;
import com.edupath.careerservice.entity.Career;
import com.edupath.careerservice.exception.GlobalExceptionHandler;
import com.edupath.careerservice.exception.ResourceNotFoundException;
import com.edupath.careerservice.security.JwtAuthFilter;
import com.edupath.careerservice.security.JwtUtil;
import com.edupath.careerservice.service.CareerService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(CareerController.class)
@Import({
        SecurityConfig.class,
        CorsConfig.class,
        JwtAuthFilter.class,
        JwtUtil.class,
        JwtProperties.class,
        GlobalExceptionHandler.class,
        CareerSecurityControllerTest.ActuatorStubController.class
})
@TestPropertySource(properties = {
        "jwt.secret=test-only-signing-key-at-least-32-bytes-long!",
        "cors.origins=http://localhost:5173,http://127.0.0.1:5173"
})
class CareerSecurityControllerTest {

    private static final String TEST_SECRET = "test-only-signing-key-at-least-32-bytes-long!";
    private static final String OTHER_SECRET = "different-signing-key-at-least-32-bytes-long!";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CareerService careerService;

    @TestConfiguration
    static class ActuatorStubController {
        @RestController
        static class StubController {
            @GetMapping("/actuator/health")
            public String health() {
                return "{\"status\":\"UP\"}";
            }

            @GetMapping("/actuator/info")
            public String info() {
                return "{}";
            }

            @GetMapping("/actuator/env")
            public String env() {
                return "sensitive";
            }
        }
    }

    @Test
    void actuatorHealthAndInfoArePublicWhileOtherActuatorEndpointsRequireAuth() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void corsPreflightAllowsConfiguredOriginAndRejectsDisallowedOrigin() throws Exception {
        mockMvc.perform(options("/api/careers")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mockMvc.perform(options("/api/careers")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void getCareersWithoutOrInvalidExpiredRefreshNoExpOrTamperedTokenReturns401Json() throws Exception {
        mockMvc.perform(get("/api/careers"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"));

        String expired = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", -60_000);
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        String wrongSig = token(OTHER_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + wrongSig))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Signed token without role (refresh-token shape)
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String refreshLike = Jwts.builder()
                .subject("student@example.test")
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + refreshLike))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Signed token without exp claim
        String noExp = Jwts.builder()
                .subject("student@example.test")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + noExp))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Tampered payload
        String valid = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        String[] parts = valid.split("\\.");
        String tamperedPayload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replace("ROLE_STUDENT", "ROLE_ADMIN");
        String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(tamperedPayload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void getCareersAllowsAuthenticatedStudentAndTeacher() throws Exception {
        Career career = new Career("Software Engineer", "Build systems", "Tech", "Java", "BSc", "70k", "High");
        career.setId(1L);
        when(careerService.getAllCareers()).thenReturn(List.of(career));

        String studentToken = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Software Engineer"));

        String teacherToken = token(TEST_SECRET, "teacher@example.test", "ROLE_TEACHER", 60_000);
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Software Engineer"));
    }

    @Test
    void studentAndTeacherCannotMutateOrBypassViaAlternateMethods() throws Exception {
        String studentToken = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        String teacherToken = token(TEST_SECRET, "teacher@example.test", "ROLE_TEACHER", 60_000);
        String body = "{\"title\":\"Data Scientist\",\"description\":\"ML\"}";

        for (String jwt : List.of(studentToken, teacherToken)) {
            mockMvc.perform(post("/api/careers")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.error").value("Forbidden"));

            mockMvc.perform(put("/api/careers/1")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());

            mockMvc.perform(patch("/api/careers/1")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());

            mockMvc.perform(delete("/api/careers/1")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());

            // Alternate HTTP method/path shapes cannot bypass authorization
            mockMvc.perform(post("/api/careers/1")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());

            mockMvc.perform(delete("/api/careers")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
        }

        // Anonymous PATCH also rejected with 401
        mockMvc.perform(patch("/api/careers/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(careerService);
    }

    @Test
    void adminCreateIgnoresClientSuppliedIdAndTrimsTitle() throws Exception {
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        Career saved = new Career("Data Scientist", "ML", "Tech", "Python", "BSc", "80k", "High");
        saved.setId(10L);
        when(careerService.createCareer(any(Career.class))).thenReturn(saved);

        String body = "{\"id\":999,\"title\":\"  Data Scientist  \",\"description\":\"ML\",\"category\":\"Tech\",\"requiredSkills\":\"Python\",\"education\":\"BSc\",\"salaryRange\":\"80k\",\"demandLevel\":\"High\"}";

        mockMvc.perform(post("/api/careers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10));

        ArgumentCaptor<Career> captor = ArgumentCaptor.forClass(Career.class);
        verify(careerService).createCareer(captor.capture());
        assertNull(captor.getValue().getId());
        assertEquals("Data Scientist", captor.getValue().getTitle());
    }

    @Test
    void adminUpdateIgnoresSpoofedIdInBodyAndTargetsPathId() throws Exception {
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        Career updated = new Career("ML Engineer", "Updated", "Tech", "Python", "MSc", "90k", "High");
        updated.setId(10L);
        when(careerService.updateCareer(eq(10L), any(Career.class))).thenReturn(updated);

        mockMvc.perform(put("/api/careers/10")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":999,\"title\":\"ML Engineer\",\"description\":\"Updated\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.title").value("ML Engineer"));

        ArgumentCaptor<Career> captor = ArgumentCaptor.forClass(Career.class);
        verify(careerService).updateCareer(eq(10L), captor.capture());
        assertNull(captor.getValue().getId());

        mockMvc.perform(delete("/api/careers/10")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        verify(careerService).deleteCareer(10L);
    }

    @Test
    void validationErrorsReturn400WithFieldErrors() throws Exception {
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);

        mockMvc.perform(post("/api/careers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.title").exists());

        verifyNoInteractions(careerService);
    }

    @Test
    void missingRecordConflictBadFormatAndUnexpectedErrorsMapCorrectly() throws Exception {
        String studentToken = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);

        when(careerService.getCareerById(404L)).thenThrow(new ResourceNotFoundException("Career not found with id: 404"));
        mockMvc.perform(get("/api/careers/404").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/api/careers/not-a-number").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        when(careerService.createCareer(any(Career.class))).thenThrow(new DataIntegrityViolationException("duplicate"));
        mockMvc.perform(post("/api/careers")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Dup\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        when(careerService.getAllCareers()).thenThrow(new RuntimeException("internal-db-secret-stacktrace"));
        mockMvc.perform(get("/api/careers").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(content().string(not(containsString("internal-db-secret-stacktrace"))));
    }

    private String token(String secret, String subject, String role, long offsetMillis) {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject(subject)
                .issuer("EduPath-Auth-Service")
                .claim("role", role)
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + offsetMillis))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }
}
