package com.edupath.authservice.config;

import com.edupath.authservice.entity.Role;
import com.edupath.authservice.repository.RoleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Component
public class DataInitializer implements CommandLineRunner {

    static final List<String> REQUIRED_ROLES = List.of(
            "ROLE_ADMIN",
            "ROLE_TEACHER",
            "ROLE_STUDENT",
            "ROLE_PARENT",
            "ROLE_COUNSELOR"
    );

    private final RoleRepository roleRepository;

    public DataInitializer(RoleRepository roleRepository) {
        this.roleRepository = roleRepository;
    }

    @Override
    public void run(String... args) {
        int createdCount = 0;
        for (String roleName : REQUIRED_ROLES) {
            if (!roleRepository.existsByName(roleName)) {
                Role role = Role.builder()
                        .name(roleName)
                        .build();
                roleRepository.save(role);
                createdCount++;
                log.info("Initialized missing role: {}", roleName);
            }
        }
        log.info("Role initialization completed (created={}).", createdCount);
    }
}
