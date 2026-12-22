package com.edupath.edupathservice.controller;

import com.edupath.edupathservice.dto.StudentAcademicProfileDTO;
import com.edupath.edupathservice.service.StudentAcademicProfileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/student-academic-profiles")
@RequiredArgsConstructor
public class StudentAcademicProfileController {

    private final StudentAcademicProfileService profileService;

    @GetMapping("/{studentId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'TEACHER', 'COUNSELOR', 'PARENT', 'STUDENT')")
    public ResponseEntity<StudentAcademicProfileDTO> getProfile(
            @PathVariable Long studentId
    ) {
        return ResponseEntity.ok(profileService.getProfile(studentId));
    }

    @PostMapping("/{studentId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'TEACHER', 'COUNSELOR')")
    public ResponseEntity<StudentAcademicProfileDTO> saveProfile(
            @PathVariable Long studentId,
            @Valid @RequestBody StudentAcademicProfileDTO dto
    ) {
        return ResponseEntity.ok(profileService.saveProfile(studentId, dto));
    }
}
