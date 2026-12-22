package com.edupath.authservice.config;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.edupath.authservice.entity.Role;
import com.edupath.authservice.entity.User;
import com.edupath.authservice.repository.RoleRepository;
import com.edupath.authservice.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DataInitializerSecurityTest {

    private ApplicationContextRunner baseRunner() {
        return new ApplicationContextRunner()
                .withBean(RoleRepository.class, () -> mock(RoleRepository.class))
                .withBean(UserRepository.class, () -> mock(UserRepository.class))
                .withBean(PasswordEncoder.class, () -> mock(PasswordEncoder.class))
                .withUserConfiguration(DataInitializer.class, DemoUserInitializer.class);
    }

    // ── Profile & property gating ────────────────────────────────────────

    @Test
    void defaultProfile_enablesRoleInitializerAndDisablesDemoUserInitializer() {
        baseRunner().run(context -> {
            assertTrue(context.containsBean("dataInitializer"));
            assertFalse(context.containsBean("demoUserInitializer"));
        });
    }

    @Test
    void productionProfile_disablesDemoUserInitializerEvenWhenPropertyEnabled() {
        baseRunner()
                .withPropertyValues(
                        "spring.profiles.active=prod",
                        "app.seed.demo-users.enabled=true"
                )
                .run(context -> {
                    assertTrue(context.containsBean("dataInitializer"));
                    assertFalse(context.containsBean("demoUserInitializer"));
                });
    }

    @Test
    void devProfileWithoutProperty_disablesDemoUserInitializer() {
        baseRunner()
                .withPropertyValues("spring.profiles.active=dev")
                .run(context -> {
                    assertTrue(context.containsBean("dataInitializer"));
                    assertFalse(context.containsBean("demoUserInitializer"));
                });
    }

    @Test
    void devProfileWithPropertyEnabled_activatesDemoUserInitializer() {
        baseRunner()
                .withPropertyValues(
                        "spring.profiles.active=dev",
                        "app.seed.demo-users.enabled=true"
                )
                .run(context -> {
                    assertTrue(context.containsBean("dataInitializer"));
                    assertTrue(context.containsBean("demoUserInitializer"));
                });
    }

    // ── Role initialization ──────────────────────────────────────────────

    @Test
    void roleInitializer_createsAllFiveRolesWhenMissing_andDoesNotDuplicateWhenPresent() {
        RoleRepository roleRepository = mock(RoleRepository.class);
        when(roleRepository.existsByName(anyString())).thenReturn(false);

        DataInitializer initializer = new DataInitializer(roleRepository);
        initializer.run();

        verify(roleRepository, times(5)).save(any(Role.class));

        reset(roleRepository);
        when(roleRepository.existsByName(anyString())).thenReturn(true);

        initializer.run();

        verify(roleRepository, never()).save(any(Role.class));
    }

    // ── Demo user initialization & log hygiene ───────────────────────────

    @Test
    void demoUserInitializer_missingOrBlankPasswords_createsNoAccounts() {
        RoleRepository roleRepository = mock(RoleRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
        MockEnvironment env = new MockEnvironment()
                .withProperty("DEMO_ADMIN_EMAIL", "admin.test@example.invalid")
                .withProperty("DEMO_ADMIN_PASSWORD", "   ")
                .withProperty("DEMO_TEACHER_EMAIL", "teacher.test@example.invalid");

        DemoUserInitializer initializer = new DemoUserInitializer(roleRepository, userRepository, passwordEncoder, env);
        initializer.run();

        verify(userRepository, never()).save(any(User.class));
        verify(passwordEncoder, never()).encode(anyString());
    }

    @Test
    void demoUserInitializer_createsOnlyMissingAccountsFromEnv_neverOverwritesExisting_andNeverLogsPiiOrSecrets() {
        RoleRepository roleRepository = mock(RoleRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

        String adminEmail = "admin.test@example.invalid";
        String adminPassword = "secret-admin-value-only-in-test";
        String studentEmail = "student.test@example.invalid";
        String studentPassword = "secret-student-value-only-in-test";

        MockEnvironment env = new MockEnvironment()
                .withProperty("DEMO_ADMIN_EMAIL", adminEmail)
                .withProperty("DEMO_ADMIN_PASSWORD", adminPassword)
                .withProperty("DEMO_STUDENT_EMAIL", studentEmail)
                .withProperty("DEMO_STUDENT_PASSWORD", studentPassword);

        when(userRepository.existsByEmail(adminEmail)).thenReturn(true);
        when(userRepository.existsByEmail(studentEmail)).thenReturn(false);
        when(roleRepository.findByName("ROLE_STUDENT"))
                .thenReturn(Optional.of(Role.builder().name("ROLE_STUDENT").build()));
        when(passwordEncoder.encode(studentPassword)).thenReturn("hashed-student-password");

        Logger demoLogger = (Logger) LoggerFactory.getLogger(DemoUserInitializer.class);
        Logger roleLogger = (Logger) LoggerFactory.getLogger(DataInitializer.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        demoLogger.addAppender(appender);
        roleLogger.addAppender(appender);

        try {
            new DataInitializer(roleRepository).run();
            new DemoUserInitializer(roleRepository, userRepository, passwordEncoder, env).run();

            // Existing admin must never be overwritten; missing student created once
            verify(userRepository, never()).save(argThat(u -> adminEmail.equals(u.getEmail())));
            verify(userRepository, times(1)).save(argThat(u ->
                    studentEmail.equals(u.getEmail()) && "hashed-student-password".equals(u.getPassword())));
            verify(passwordEncoder, times(1)).encode(studentPassword);
            verify(passwordEncoder, never()).encode(adminPassword);

            List<String> messages = appender.list.stream()
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
            assertFalse(messages.isEmpty());
            for (String msg : messages) {
                assertFalse(msg.contains("@"), "Log must not contain email addresses");
                assertFalse(msg.contains(adminPassword), "Log must not contain passwords");
                assertFalse(msg.contains(studentPassword), "Log must not contain passwords");
                assertFalse(msg.contains("hashed-student-password"), "Log must not contain password hashes");
            }
        } finally {
            demoLogger.detachAppender(appender);
            roleLogger.detachAppender(appender);
        }
    }
}
