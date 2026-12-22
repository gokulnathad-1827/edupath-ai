package com.edupath.courseservice.controller;

import com.edupath.courseservice.config.CorsConfig;
import com.edupath.courseservice.config.JwtProperties;
import com.edupath.courseservice.config.SecurityConfig;
import com.edupath.courseservice.entity.Course;
import com.edupath.courseservice.exception.GlobalExceptionHandler;
import com.edupath.courseservice.exception.ResourceNotFoundException;
import com.edupath.courseservice.security.JwtAuthFilter;
import com.edupath.courseservice.security.JwtUtil;
import com.edupath.courseservice.service.CourseService;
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

@WebMvcTest(CourseController.class)
@Import({
        SecurityConfig.class,
        CorsConfig.class,
        JwtAuthFilter.class,
        JwtUtil.class,
        JwtProperties.class,
        GlobalExceptionHandler.class,
        CourseSecurityControllerTest.ActuatorStubController.class
})
@TestPropertySource(properties = {
        "jwt.secret=test-only-signing-key-at-least-32-bytes-long!",
        "cors.origins=http://localhost:5173,http://127.0.0.1:5173"
})
class CourseSecurityControllerTest {

    private static final String TEST_SECRET = "test-only-signing-key-at-least-32-bytes-long!";
    private static final String OTHER_SECRET = "different-signing-key-at-least-32-bytes-long!";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CourseService courseService;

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
        mockMvc.perform(options("/api/courses")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mockMvc.perform(options("/api/courses")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization, Content-Type"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void getCoursesWithoutOrInvalidExpiredRefreshNoExpOrTamperedTokenReturns401Json() throws Exception {
        mockMvc.perform(get("/api/courses"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"));

        String expired = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", -60_000);
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        String wrongSig = token(OTHER_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + wrongSig))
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
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + refreshLike))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Signed token without exp claim
        String noExp = Jwts.builder()
                .subject("student@example.test")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + noExp))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        // Tampered payload
        String valid = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        String[] parts = valid.split("\\.");
        String tamperedPayload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replace("ROLE_STUDENT", "ROLE_ADMIN");
        String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(tamperedPayload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void getCoursesAllowsAuthenticatedStudentAndTeacher() throws Exception {
        Course course = new Course("Spring Boot", "API dev", "Backend", "4w", "Intermediate", "EduPath");
        course.setId(1L);
        when(courseService.getAllCourses()).thenReturn(List.of(course));

        String studentToken = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Spring Boot"));

        String teacherToken = token(TEST_SECRET, "teacher@example.test", "ROLE_TEACHER", 60_000);
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + teacherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Spring Boot"));
    }

    @Test
    void studentAndTeacherCannotMutateOrBypassViaAlternateMethods() throws Exception {
        String studentToken = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        String teacherToken = token(TEST_SECRET, "teacher@example.test", "ROLE_TEACHER", 60_000);
        String body = "{\"name\":\"Java\",\"description\":\"Basics\"}";

        for (String jwt : List.of(studentToken, teacherToken)) {
            mockMvc.perform(post("/api/courses")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.status").value(403))
                    .andExpect(jsonPath("$.error").value("Forbidden"));

            mockMvc.perform(put("/api/courses/1")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());

            mockMvc.perform(patch("/api/courses/1")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());

            mockMvc.perform(delete("/api/courses/1")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());

            // Alternate HTTP method/path shapes cannot bypass authorization
            mockMvc.perform(post("/api/courses/1")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isForbidden());

            mockMvc.perform(delete("/api/courses")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
        }

        // Anonymous PATCH also rejected with 401
        mockMvc.perform(patch("/api/courses/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(courseService);
    }

    @Test
    void adminCreateIgnoresClientSuppliedIdAndTrimsName() throws Exception {
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        Course saved = new Course("Java", "Basics", "Tech", "4w", "Beginner", "EduPath");
        saved.setId(10L);
        when(courseService.createCourse(any(Course.class))).thenReturn(saved);

        String body = "{\"id\":999,\"name\":\"  Java  \",\"description\":\"Basics\",\"category\":\"Tech\",\"duration\":\"4w\",\"level\":\"Beginner\",\"provider\":\"EduPath\"}";

        mockMvc.perform(post("/api/courses")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(10));

        ArgumentCaptor<Course> captor = ArgumentCaptor.forClass(Course.class);
        verify(courseService).createCourse(captor.capture());
        assertNull(captor.getValue().getId());
        assertEquals("Java", captor.getValue().getName());
    }

    @Test
    void adminUpdateIgnoresSpoofedIdInBodyAndTargetsPathId() throws Exception {
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        Course updated = new Course("Java 21", "Updated", "Tech", "6w", "Intermediate", "EduPath");
        updated.setId(10L);
        when(courseService.updateCourse(eq(10L), any(Course.class))).thenReturn(updated);

        mockMvc.perform(put("/api/courses/10")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":999,\"name\":\"Java 21\",\"description\":\"Updated\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(10))
                .andExpect(jsonPath("$.name").value("Java 21"));

        ArgumentCaptor<Course> captor = ArgumentCaptor.forClass(Course.class);
        verify(courseService).updateCourse(eq(10L), captor.capture());
        assertNull(captor.getValue().getId());

        mockMvc.perform(delete("/api/courses/10")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        verify(courseService).deleteCourse(10L);
    }

    @Test
    void validationErrorsReturn400WithFieldErrors() throws Exception {
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);

        mockMvc.perform(post("/api/courses")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.fieldErrors.name").exists());

        verifyNoInteractions(courseService);
    }

    @Test
    void missingRecordConflictBadFormatAndUnexpectedErrorsMapCorrectly() throws Exception {
        String studentToken = token(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        String adminToken = token(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);

        when(courseService.getCourseById(404L)).thenThrow(new ResourceNotFoundException("Course not found with id: 404"));
        mockMvc.perform(get("/api/courses/404").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        mockMvc.perform(get("/api/courses/not-a-number").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        when(courseService.createCourse(any(Course.class))).thenThrow(new DataIntegrityViolationException("duplicate"));
        mockMvc.perform(post("/api/courses")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Dup\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));

        when(courseService.getAllCourses()).thenThrow(new RuntimeException("internal-db-secret-stacktrace"));
        mockMvc.perform(get("/api/courses").header("Authorization", "Bearer " + studentToken))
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
