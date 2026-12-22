package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.StudentAcademicProfileDTO;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.entity.StudentAcademicProfile;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.repository.StudentAcademicProfileRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.StudentAcademicProfileService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class StudentAcademicProfileServiceImpl
        implements StudentAcademicProfileService {

    private final StudentAcademicProfileRepository profileRepository;
    private final StudentRepository studentRepository;
    private final CurrentUserAccessService accessService;

    @Override
    @Transactional(readOnly = true)
    public StudentAcademicProfileDTO getProfile(Long studentId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", studentId));
        accessService.requireStudentReadAccess(student);

        StudentAcademicProfile profile = profileRepository
                .findByStudentId(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("StudentAcademicProfile", "studentId", studentId));

        return toDTO(profile);
    }

    @Override
    public StudentAcademicProfileDTO saveProfile(
            Long studentId,
            StudentAcademicProfileDTO dto
    ) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", studentId));
        accessService.requireStudentStaffWriteAccess(student);

        StudentAcademicProfile profile = profileRepository
                .findByStudentId(studentId)
                .orElseGet(() -> StudentAcademicProfile.builder()
                        .student(student)
                        .build());

        profile.setAssignmentCompletionRate(dto.getAssignmentCompletionRate());
        profile.setStudyHoursPerDay(dto.getStudyHoursPerDay());
        profile.setBehaviorScore(dto.getBehaviorScore());

        return toDTO(profileRepository.save(profile));
    }

    private StudentAcademicProfileDTO toDTO(StudentAcademicProfile profile) {
        return StudentAcademicProfileDTO.builder()
                .id(profile.getId())
                .studentId(profile.getStudent().getId())
                .assignmentCompletionRate(profile.getAssignmentCompletionRate())
                .studyHoursPerDay(profile.getStudyHoursPerDay())
                .behaviorScore(profile.getBehaviorScore())
                .build();
    }
}
