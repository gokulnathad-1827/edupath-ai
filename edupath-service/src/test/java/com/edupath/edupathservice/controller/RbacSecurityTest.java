package com.edupath.edupathservice.controller;

import com.edupath.edupathservice.config.CorsConfig;
import com.edupath.edupathservice.config.JwtProperties;
import com.edupath.edupathservice.config.SecurityConfig;
import com.edupath.edupathservice.dto.*;
import com.edupath.edupathservice.exception.GlobalExceptionHandler;
import com.edupath.edupathservice.repository.UserRepository;
import com.edupath.edupathservice.security.JwtAuthFilter;
import com.edupath.edupathservice.security.JwtUtil;
import com.edupath.edupathservice.service.*;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {
        AdminDashboardController.class,
        AttendanceController.class,
        CounselingSessionController.class,
        CounselorController.class,
        MarksController.class,
        NotificationController.class,
        ParentController.class,
        StudentAcademicProfileController.class,
        StudentAiController.class,
        StudentController.class,
        TeacherController.class,
        UserController.class
})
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
class RbacSecurityTest {

    private static final String TEST_SECRET = "test-only-signing-key-at-least-32-bytes-long!";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean private AdminDashboardService adminDashboardService;
    @MockitoBean private AttendanceService attendanceService;
    @MockitoBean private CounselingSessionService counselingSessionService;
    @MockitoBean private CounselorService counselorService;
    @MockitoBean private MarksService marksService;
    @MockitoBean private NotificationService notificationService;
    @MockitoBean private ParentService parentService;
    @MockitoBean private StudentAcademicProfileService profileService;
    @MockitoBean private StudentAiService studentAiService;
    @MockitoBean private StudentService studentService;
    @MockitoBean private TeacherService teacherService;
    @MockitoBean private UserRepository userRepository;

    private SecretKey signingKey() {
        return Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
    }

    private String accessToken(String role) {
        return Jwts.builder()
                .subject("user@example.test")
                .issuer("EduPath-Auth-Service")
                .claim(JwtUtil.TOKEN_TYPE_CLAIM, JwtUtil.ACCESS_TOKEN_TYPE)
                .claim("role", role)
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(signingKey(), Jwts.SIG.HS256)
                .compact();
    }

    private String legacyAccessToken(String role) {
        return Jwts.builder()
                .subject("legacy@example.test")
                .issuer("EduPath-Auth-Service")
                .claim("role", role)
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(signingKey(), Jwts.SIG.HS256)
                .compact();
    }

    private String refreshToken(boolean forgeRole) {
        var builder = Jwts.builder()
                .subject("user@example.test")
                .claim(JwtUtil.TOKEN_TYPE_CLAIM, JwtUtil.REFRESH_TOKEN_TYPE)
                .id(UUID.randomUUID().toString())
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + 60_000));
        if (forgeRole) {
            builder.claim("role", "ROLE_ADMIN");
        }
        return builder.signWith(signingKey(), Jwts.SIG.HS256).compact();
    }

    @Test
    void anonymousRequestsReceive401AcrossAllCoreEndpoints() throws Exception {
        List<String> getEndpoints = List.of(
                "/api/admin/dashboard/student-growth",
                "/api/admin/dashboard/reports/students",
                "/api/users",
                "/api/users/1",
                "/api/students",
                "/api/students/1",
                "/api/teachers",
                "/api/teachers/1",
                "/api/counselors",
                "/api/counselors/1",
                "/api/parents",
                "/api/parents/1",
                "/api/attendance",
                "/api/marks",
                "/api/counseling/sessions",
                "/api/student-academic-profiles/1",
                "/api/ai/students/admin/dropout-risk",
                "/api/ai/students/1/dropout-risk",
                "/api/notifications",
                "/api/notifications/me",
                "/api/notifications/user/1"
        );

        for (String path : getEndpoints) {
            mockMvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401));
        }

        mockMvc.perform(get("/actuator/env"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(options("/api/students"))
                .andExpect(result -> org.junit.jupiter.api.Assertions.assertNotEquals(401, result.getResponse().getStatus()));

        verifyNoInteractions(
                adminDashboardService, attendanceService, counselingSessionService,
                counselorService, marksService, notificationService, parentService,
                profileService, studentAiService, studentService, teacherService, userRepository
        );
    }

    @Test
    void refreshTokensAreRejectedWith401EvenWithForgedAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/dashboard/student-growth")
                        .header("Authorization", "Bearer " + refreshToken(false)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/users")
                        .header("Authorization", "Bearer " + refreshToken(true)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mockMvc.perform(get("/api/students")
                        .header("Authorization", "Bearer " + refreshToken(true)))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(adminDashboardService, userRepository, studentService);
    }

    @Test
    void adminOnlyEndpointsRejectAllNonAdminRolesWith403() throws Exception {
        List<String> nonAdminRoles = List.of("ROLE_STUDENT", "ROLE_TEACHER", "ROLE_PARENT", "ROLE_COUNSELOR");

        for (String role : nonAdminRoles) {
            String jwt = accessToken(role);

            mockMvc.perform(get("/api/admin/dashboard/classes").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/admin/dashboard/reports/students").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/users").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/notifications").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/notifications")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"title\":\"x\"}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/notifications/1").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/ai/students/admin/dropout-risk").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/parents").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/students")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/students/1").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/students/assign-teacher?studentId=1&teacherId=2")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/students/assign-counselor?studentId=1&counselorId=2")
                            .header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/teachers")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/teachers/1").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/counselors")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/counselors/1").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/parents")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(delete("/api/parents/1").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void roleScopedEndpointsRejectUnauthorizedRolesWith403() throws Exception {
        String studentJwt = accessToken("ROLE_STUDENT");
        String parentJwt = accessToken("ROLE_PARENT");
        String teacherJwt = accessToken("ROLE_TEACHER");
        String counselorJwt = accessToken("ROLE_COUNSELOR");

        // Roster & directory restrictions
        mockMvc.perform(get("/api/students").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/students").header("Authorization", "Bearer " + parentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/students/class?className=10&section=A").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teachers").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teachers").header("Authorization", "Bearer " + teacherJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/counselors").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());

        // Attendance & Marks: ADMIN/TEACHER only
        for (String jwt : List.of(studentJwt, parentJwt, counselorJwt)) {
            mockMvc.perform(get("/api/attendance").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/attendance")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/marks").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/marks")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
        }

        // Counseling sessions: ADMIN/COUNSELOR only
        for (String jwt : List.of(studentJwt, parentJwt, teacherJwt)) {
            mockMvc.perform(get("/api/counseling/sessions").header("Authorization", "Bearer " + jwt))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/counseling/sessions")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{}"))
                    .andExpect(status().isForbidden());
        }

        // Academic profile mutations: ADMIN/TEACHER/COUNSELOR only
        for (String jwt : List.of(studentJwt, parentJwt)) {
            mockMvc.perform(post("/api/student-academic-profiles/1")
                            .header("Authorization", "Bearer " + jwt)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"assignmentCompletionRate\":80,\"studyHoursPerDay\":3,\"behaviorScore\":8}"))
                    .andExpect(status().isForbidden());
        }

        // Student AI role-specific endpoints
        mockMvc.perform(get("/api/ai/students/parent/1/dropout-risk").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/ai/students/teacher/1/dropout-risk").header("Authorization", "Bearer " + parentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/ai/students/counselor/1/dropout-risk").header("Authorization", "Bearer " + teacherJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/ai/students/dropout-risk/summary").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/ai/students/dropout-risk/summary").header("Authorization", "Bearer " + parentJwt))
                .andExpect(status().isForbidden());

        // Parent-child endpoints reject non-parent/non-admin
        mockMvc.perform(get("/api/parents/1/student/2/marks").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/parents/1/student/2/marks").header("Authorization", "Bearer " + teacherJwt))
                .andExpect(status().isForbidden());

        // Update restrictions
        mockMvc.perform(put("/api/students/1")
                        .header("Authorization", "Bearer " + parentJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/teachers/1")
                        .header("Authorization", "Bearer " + studentJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/counselors/1")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/parents/1")
                        .header("Authorization", "Bearer " + studentJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void authorizedRolesSucceedAndPreserveExistingContracts() throws Exception {
        when(adminDashboardService.getClassSummaries()).thenReturn(List.of());
        when(userRepository.findAll()).thenReturn(List.of());
        when(attendanceService.getAllAttendance()).thenReturn(List.of());
        when(attendanceService.markAttendance(any())).thenReturn(new AttendanceDTO());
        when(marksService.getAllMarks()).thenReturn(List.of());
        when(counselingSessionService.getAllSessions()).thenReturn(List.of());
        when(counselorService.getAllCounselors()).thenReturn(List.of());
        when(teacherService.getAllTeachers()).thenReturn(List.of());
        when(teacherService.getTeacherReport(1L)).thenReturn(new TeacherReportDTO());
        when(parentService.getAllParents()).thenReturn(List.of());
        when(studentService.getAllStudents()).thenReturn(List.of());
        when(studentService.getStudentById(1L)).thenReturn(new StudentDTO());
        when(studentService.getStudentMarks(2L)).thenReturn(List.of());
        when(studentAiService.predictAdminAllStudentsDropoutRisk()).thenReturn(List.of());
        when(studentAiService.getDropoutRiskSummary(any(), any(), any())).thenReturn(Map.of("total_students", 0));
        when(notificationService.getAllNotifications()).thenReturn(List.of());
        when(notificationService.getNotificationsForCurrentUser()).thenReturn(List.of());
        when(notificationService.getNotificationsForUser(anyLong(), any())).thenReturn(List.of());

        String adminJwt = accessToken("ROLE_ADMIN");
        String teacherJwt = accessToken("ROLE_TEACHER");
        String counselorJwt = accessToken("ROLE_COUNSELOR");
        String parentJwt = accessToken("ROLE_PARENT");
        String studentJwt = legacyAccessToken("ROLE_STUDENT");

        // Admin
        mockMvc.perform(get("/api/admin/dashboard/classes").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/users").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/notifications").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/parents").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/ai/students/admin/dropout-risk").header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isOk());

        // Teacher
        mockMvc.perform(get("/api/attendance").header("Authorization", "Bearer " + teacherJwt))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/attendance")
                        .header("Authorization", "Bearer " + teacherJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentName\":\"A\",\"status\":\"Present\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/marks").header("Authorization", "Bearer " + teacherJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/students").header("Authorization", "Bearer " + teacherJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/teachers/1/report").header("Authorization", "Bearer " + teacherJwt))
                .andExpect(status().isOk());

        // Counselor
        mockMvc.perform(get("/api/counseling/sessions").header("Authorization", "Bearer " + counselorJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/counselors").header("Authorization", "Bearer " + counselorJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/teachers").header("Authorization", "Bearer " + counselorJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/ai/students/dropout-risk/summary").header("Authorization", "Bearer " + counselorJwt))
                .andExpect(status().isOk());

        // Parent (preserves existing parent-child validation invocation)
        mockMvc.perform(get("/api/parents/1/student/2/marks").header("Authorization", "Bearer " + parentJwt))
                .andExpect(status().isOk());
        verify(parentService, times(1)).validateParentChildRelationship(1L, 2L);

        // Student (including legacy access token without token_type)
        mockMvc.perform(get("/api/students/1").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/notifications/me").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/notifications/user/5").header("Authorization", "Bearer " + studentJwt))
                .andExpect(status().isOk());
    }
}
