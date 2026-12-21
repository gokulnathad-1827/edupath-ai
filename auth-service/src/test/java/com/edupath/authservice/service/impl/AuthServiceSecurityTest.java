package com.edupath.authservice.service.impl;

import com.edupath.authservice.dto.RegisterRequest;
import com.edupath.authservice.dto.UserResponse;
import com.edupath.authservice.entity.Role;
import com.edupath.authservice.entity.User;
import com.edupath.authservice.repository.PasswordResetTokenRepository;
import com.edupath.authservice.repository.RoleRepository;
import com.edupath.authservice.repository.UserRepository;
import com.edupath.authservice.security.CustomUserDetailsService;
import com.edupath.authservice.security.JwtService;
import com.edupath.authservice.service.EmailService;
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
}
