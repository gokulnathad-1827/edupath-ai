package com.edupath.authservice.config;

import com.edupath.authservice.entity.Role;
import com.edupath.authservice.entity.User;
import com.edupath.authservice.repository.RoleRepository;
import com.edupath.authservice.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Slf4j
@Component
@Order(2)
@Profile("dev")
@ConditionalOnProperty(name = "app.seed.demo-users.enabled", havingValue = "true", matchIfMissing = false)
public class DemoUserInitializer implements CommandLineRunner {

    private record DemoAccountSpec(
            String fullName,
            String emailEnvVar,
            String passwordEnvVar,
            String phoneNumber,
            String roleName
    ) {}

    private static final List<DemoAccountSpec> DEMO_ACCOUNTS = List.of(
            new DemoAccountSpec("Admin", "DEMO_ADMIN_EMAIL", "DEMO_ADMIN_PASSWORD", "9999999999", "ROLE_ADMIN"),
            new DemoAccountSpec("Teacher", "DEMO_TEACHER_EMAIL", "DEMO_TEACHER_PASSWORD", "8888888888", "ROLE_TEACHER"),
            new DemoAccountSpec("Student", "DEMO_STUDENT_EMAIL", "DEMO_STUDENT_PASSWORD", "7777777777", "ROLE_STUDENT"),
            new DemoAccountSpec("Parent", "DEMO_PARENT_EMAIL", "DEMO_PARENT_PASSWORD", "6666666666", "ROLE_PARENT"),
            new DemoAccountSpec("Counselor", "DEMO_COUNSELOR_EMAIL", "DEMO_COUNSELOR_PASSWORD", "5555555555", "ROLE_COUNSELOR")
    );

    private final RoleRepository roleRepository;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Environment environment;

    public DemoUserInitializer(
            RoleRepository roleRepository,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            Environment environment
    ) {
        this.roleRepository = roleRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.environment = environment;
    }

    @Override
    public void run(String... args) {
        int created = 0;
        int skipped = 0;

        for (DemoAccountSpec spec : DEMO_ACCOUNTS) {
            if (createUserIfConfigured(spec)) {
                created++;
            } else {
                skipped++;
            }
        }

        log.info("Demo user initialization completed (created={}, skipped={}).", created, skipped);
    }

    private boolean createUserIfConfigured(DemoAccountSpec spec) {
        String email = environment.getProperty(spec.emailEnvVar());
        String password = environment.getProperty(spec.passwordEnvVar());

        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            log.info("Skipping demo account initialization for role {} (required environment configuration not provided).", spec.roleName());
            return false;
        }

        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            log.info("Demo account already exists for role {}; skipping.", spec.roleName());
            return false;
        }

        Role role = roleRepository.findByName(spec.roleName())
                .orElseThrow(() -> new IllegalStateException("Required role not found: " + spec.roleName()));

        LocalDateTime now = LocalDateTime.now();
        User user = User.builder()
                .fullName(spec.fullName())
                .email(normalizedEmail)
                .password(passwordEncoder.encode(password))
                .phoneNumber(spec.phoneNumber())
                .role(role)
                .enabled(true)
                .createdAt(now)
                .updatedAt(now)
                .build();

        userRepository.save(user);
        log.info("Initialized demo account for role {}.", spec.roleName());
        return true;
    }
}
