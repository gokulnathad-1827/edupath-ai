package com.edupath.authservice.service.impl;

import com.edupath.authservice.dto.ForgotPasswordRequest;
import com.edupath.authservice.dto.LoginRequest;
import com.edupath.authservice.dto.LoginResponse;
import com.edupath.authservice.dto.RefreshTokenResponse;
import com.edupath.authservice.dto.RegisterRequest;
import com.edupath.authservice.dto.ResetPasswordRequest;
import com.edupath.authservice.dto.UserResponse;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import com.edupath.authservice.entity.Role;
import com.edupath.authservice.entity.User;
import com.edupath.authservice.repository.PasswordResetTokenRepository;
import com.edupath.authservice.repository.RoleRepository;
import com.edupath.authservice.repository.UserRepository;
import com.edupath.authservice.security.CustomUserDetailsService;
import com.edupath.authservice.security.JwtService;
import com.edupath.authservice.service.EmailService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceSecurityTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private PasswordResetTokenRepository passwordResetTokenRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthenticationManager authenticationManager;
    @Mock
    private JwtService jwtService;
    @Mock
    private CustomUserDetailsService userDetailsService;
    @Mock
    private EmailService emailService;

    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        authService = new AuthServiceImpl(
                userRepository,
                roleRepository,
                passwordResetTokenRepository,
                passwordEncoder,
                authenticationManager,
                jwtService,
                userDetailsService,
                emailService
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_STUDENT", "STUDENT", " student "})
    void register_allowsStudentRoleOnly(String roleInput) {
        Role studentRole = Role.builder().id("r1").name("ROLE_STUDENT").build();
        when(userRepository.existsByEmail("newstudent@example.com")).thenReturn(false);
        when(roleRepository.findByName("ROLE_STUDENT")).thenReturn(Optional.of(studentRole));
        when(passwordEncoder.encode("secret123")).thenReturn("hashed");
        when(userRepository.save(any(User.class))).thenAnswer(inv -> {
            User u = inv.getArgument(0);
            u.setId("u1");
            return u;
        });

        RegisterRequest req = RegisterRequest.builder()
                .fullName("New Student")
                .email("newstudent@example.com")
                .password("secret123")
                .phoneNumber("9876543210")
                .roleName(roleInput)
                .build();

        UserResponse res = authService.register(req);

        assertEquals("u1", res.getId());
        assertEquals("ROLE_STUDENT", res.getRole());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ROLE_ADMIN", "ADMIN", "ROLE_TEACHER", "TEACHER", "ROLE_PARENT", "ROLE_COUNSELOR"})
    void register_rejectsNonStudentRolesWithForbidden(String disallowedRole) {
        RegisterRequest req = RegisterRequest.builder()
                .fullName("Attempt User")
                .email("attempt@example.com")
                .password("secret123")
                .phoneNumber("9876543210")
                .roleName(disallowedRole)
                .build();

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> authService.register(req));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(userRepository, never()).existsByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void register_rejectsAdminBeforeCheckingExistingEmail() {
        lenient().when(userRepository.existsByEmail("existing-admin@example.com")).thenReturn(true);

        RegisterRequest req = RegisterRequest.builder()
                .fullName("Admin Attempt")
                .email("existing-admin@example.com")
                .password("secret123")
                .phoneNumber("9876543210")
                .roleName("ROLE_ADMIN")
                .build();

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> authService.register(req));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode());
        verify(userRepository, never()).existsByEmail(anyString());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void changePassword_unauthenticated_throwsUnauthorized() {
        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> authService.changePassword("oldPass", "newPass123")
        );
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
    }

    @Test
    void changePassword_wrongOldPassword_throwsBadRequest() {
        User user = User.builder().id("u1").email("student@example.com").password("storedHash").build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("student@example.com", null, List.of())
        );
        when(userRepository.findByEmail("student@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrongOld", "storedHash")).thenReturn(false);

        ResponseStatusException ex = assertThrows(
                ResponseStatusException.class,
                () -> authService.changePassword("wrongOld", "newPass123")
        );
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void changePassword_validAuthenticatedUser_updatesOnlyCurrentUser() {
        User user = User.builder().id("u1").email("student@example.com").password("storedHash").build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("student@example.com", null, List.of())
        );
        when(userRepository.findByEmail("student@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("oldPass", "storedHash")).thenReturn(true);
        when(passwordEncoder.encode("newPass123")).thenReturn("newHash");

        authService.changePassword("oldPass", "newPass123");

        assertEquals("newHash", user.getPassword());
        verify(userRepository, times(1)).save(user);
    }

    @Test
    void getCurrentUser_unauthenticated_throwsUnauthorized() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, authService::getCurrentUser);
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
    }

    @Test
    void login_returnsAccessAndRefreshTokensWithExistingFields() {
        Role studentRole = Role.builder().id("r1").name("ROLE_STUDENT").build();
        User user = User.builder()
                .id("u1")
                .fullName("Test Student")
                .email("student@example.test")
                .password("hashed")
                .role(studentRole)
                .enabled(true)
                .build();
        when(userRepository.findByEmail("student@example.test")).thenReturn(Optional.of(user));
        when(jwtService.generateAccessToken(any(UserDetails.class))).thenReturn("access-jwt");
        when(jwtService.generateRefreshToken(any(UserDetails.class))).thenReturn("refresh-jwt");

        LoginResponse response = authService.login(new LoginRequest("student@example.test", "pass123"));

        assertEquals("access-jwt", response.getToken());
        assertEquals("refresh-jwt", response.getRefreshToken());
        assertEquals("Bearer", response.getType());
        assertEquals("u1", response.getId());
        assertEquals("Test Student", response.getFullName());
        assertEquals("student@example.test", response.getEmail());
        assertEquals("ROLE_STUDENT", response.getRole());
    }

    @Test
    void refreshToken_withValidRefreshToken_returnsTwoNewTokens() {
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("student@example.test");
        UserDetails userDetails = new org.springframework.security.core.userdetails.User(
                "student@example.test", "hashed", List.of()
        );
        when(jwtService.parseAndValidateRefreshToken("valid-refresh")).thenReturn(claims);
        when(userDetailsService.loadUserByUsername("student@example.test")).thenReturn(userDetails);
        when(jwtService.generateAccessToken(userDetails)).thenReturn("new-access");
        when(jwtService.generateRefreshToken(userDetails)).thenReturn("new-refresh");

        RefreshTokenResponse response = authService.refreshToken("valid-refresh");

        assertEquals("new-access", response.getToken());
        assertEquals("new-refresh", response.getRefreshToken());
        assertEquals("Bearer", response.getType());
    }

    @Test
    void refreshToken_rejectsBlankAccessInvalidMissingOrDisabledUsers() {
        ResponseStatusException blankEx = assertThrows(
                ResponseStatusException.class,
                () -> authService.refreshToken("   ")
        );
        assertEquals(HttpStatus.BAD_REQUEST, blankEx.getStatusCode());

        String secretLikeToken = "raw-jwt-content-should-not-appear";
        when(jwtService.parseAndValidateRefreshToken(secretLikeToken))
                .thenThrow(new JwtException("Invalid token type"));
        ResponseStatusException invalidEx = assertThrows(
                ResponseStatusException.class,
                () -> authService.refreshToken(secretLikeToken)
        );
        assertEquals(HttpStatus.UNAUTHORIZED, invalidEx.getStatusCode());
        assertFalse(invalidEx.getReason().contains(secretLikeToken));

        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("missing@example.test");
        when(jwtService.parseAndValidateRefreshToken("missing-user-refresh")).thenReturn(claims);
        when(userDetailsService.loadUserByUsername("missing@example.test"))
                .thenThrow(new UsernameNotFoundException("Not found"));
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(
                ResponseStatusException.class,
                () -> authService.refreshToken("missing-user-refresh")
        ).getStatusCode());

        Claims disabledClaims = mock(Claims.class);
        when(disabledClaims.getSubject()).thenReturn("disabled@example.test");
        UserDetails disabledUser = new org.springframework.security.core.userdetails.User(
                "disabled@example.test", "hashed", false, true, true, true, List.of()
        );
        when(jwtService.parseAndValidateRefreshToken("disabled-refresh")).thenReturn(disabledClaims);
        when(userDetailsService.loadUserByUsername("disabled@example.test")).thenReturn(disabledUser);
        assertEquals(HttpStatus.UNAUTHORIZED, assertThrows(
                ResponseStatusException.class,
                () -> authService.refreshToken("disabled-refresh")
        ).getStatusCode());
    }

    @Test
    void resetPassword_invalidTokenReturns400_andForgotPasswordNeverLogsEmail() {
        when(passwordResetTokenRepository.findByToken("bad-token")).thenReturn(Optional.empty());
        ResetPasswordRequest resetReq = new ResetPasswordRequest();
        resetReq.setToken("bad-token");
        resetReq.setNewPassword("NewSecure123!");
        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> authService.resetPassword(resetReq));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());

        Logger authLogger = (Logger) LoggerFactory.getLogger(AuthServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        authLogger.addAppender(appender);
        try {
            when(userRepository.findByEmail("private.user@example.test")).thenReturn(Optional.empty());
            ForgotPasswordRequest forgotReq = new ForgotPasswordRequest();
            forgotReq.setEmail("private.user@example.test");
            authService.forgotPassword(forgotReq);

            for (ILoggingEvent event : appender.list) {
                assertFalse(event.getFormattedMessage().contains("@"), "Auth logs must not contain email addresses");
            }
        } finally {
            authLogger.detachAppender(appender);
        }
    }
}
