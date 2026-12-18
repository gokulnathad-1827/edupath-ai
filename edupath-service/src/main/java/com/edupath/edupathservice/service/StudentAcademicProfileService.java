package com.edupath.edupathservice.service;

import com.edupath.edupathservice.dto.StudentAcademicProfileDTO;

public interface StudentAcademicProfileService {

    StudentAcademicProfileDTO getProfile(Long studentId);

    StudentAcademicProfileDTO saveProfile(
            Long studentId,
            StudentAcademicProfileDTO dto
    );
}
