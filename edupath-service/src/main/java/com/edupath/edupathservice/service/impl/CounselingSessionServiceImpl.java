package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.CounselingSessionDTO;
import com.edupath.edupathservice.entity.CounselingSession;
import com.edupath.edupathservice.entity.Counselor;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.exception.DuplicateResourceException;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.repository.CounselingSessionRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.CounselingSessionService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class CounselingSessionServiceImpl implements CounselingSessionService {

    private final CounselingSessionRepository sessionRepository;
    private final StudentRepository studentRepository;
    private final CurrentUserAccessService accessService;

    private String getBadgeType(String status) {
        if ("Completed".equalsIgnoreCase(status)) return "success";
        if ("In Progress".equalsIgnoreCase(status)) return "warning";
        return "primary";
    }

    private CounselingSessionDTO toDTO(CounselingSession entity) {
        if (entity == null) return null;

        String statusStr = entity.getStatus() != null ? entity.getStatus() : "Scheduled";

        return CounselingSessionDTO.builder()
                .id(entity.getId())
                .student(entity.getStudentName())
                .studentName(entity.getStudentName())
                .classSection(entity.getClassSection() != null ? entity.getClassSection() : "Class 10-A")
                .date(entity.getSessionDate())
                .sessionDate(entity.getSessionDate())
                .time(entity.getSessionTime())
                .sessionTime(entity.getSessionTime())
                .issue(entity.getIssue() != null ? entity.getIssue() : "General Consultation")
                .status(statusStr)
                .notes(entity.getNotes())
                .counselorName(entity.getCounselorName())
                .badgeType(getBadgeType(statusStr))
                .build();
    }

    @Override
    @Transactional
    public CounselingSessionDTO createSession(CounselingSessionDTO dto) {
        String studentName = dto.getStudent() != null && !dto.getStudent().trim().isEmpty()
                ? dto.getStudent().trim()
                : (dto.getStudentName() != null && !dto.getStudentName().trim().isEmpty() ? dto.getStudentName().trim() : null);

        if (studentName == null) {
            throw new IllegalArgumentException("Student name is required.");
        }

        String sDate = dto.getDate() != null && !dto.getDate().trim().isEmpty()
                ? dto.getDate().trim()
                : (dto.getSessionDate() != null && !dto.getSessionDate().trim().isEmpty() ? dto.getSessionDate().trim() : null);

        String sTime = dto.getTime() != null && !dto.getTime().trim().isEmpty()
                ? dto.getTime().trim()
                : (dto.getSessionTime() != null && !dto.getSessionTime().trim().isEmpty() ? dto.getSessionTime().trim() : null);

        Counselor ownerCounselor = null;
        if (accessService.isCounselor()) {
            ownerCounselor = accessService.findCurrentCounselor()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
        }

        Student matchedStudent = resolveUniqueStudentByName(studentName);

        if (!accessService.isAdmin()) {
            if (matchedStudent == null) {
                throw new IllegalArgumentException("Matching student record not found.");
            }
            accessService.requireStudentStaffWriteAccess(matchedStudent);
        }

        String resolvedStudentName = matchedStudent != null ? matchedStudent.getFullName() : studentName;
        String counselorDisplayName = ownerCounselor != null && ownerCounselor.getFullName() != null
                ? ownerCounselor.getFullName()
                : (dto.getCounselorName() != null && !dto.getCounselorName().trim().isEmpty() ? dto.getCounselorName().trim() : null);

        CounselingSession session = CounselingSession.builder()
                .studentName(resolvedStudentName)
                .classSection(dto.getClassSection() != null && !dto.getClassSection().trim().isEmpty() ? dto.getClassSection().trim() : "Class 10-A")
                .sessionDate(sDate)
                .sessionTime(sTime)
                .issue(dto.getIssue() != null && !dto.getIssue().trim().isEmpty() ? dto.getIssue().trim() : "Academic Counseling")
                .status(dto.getStatus() != null && !dto.getStatus().trim().isEmpty() ? dto.getStatus().trim() : "Scheduled")
                .notes(dto.getNotes() != null && !dto.getNotes().trim().isEmpty() ? dto.getNotes().trim() : "Scheduled session.")
                .counselorName(counselorDisplayName)
                .counselor(ownerCounselor)
                .student(matchedStudent)
                .createdAt(LocalDateTime.now())
                .build();

        return toDTO(sessionRepository.save(session));
    }

    @Override
    @Transactional
    public CounselingSessionDTO updateSession(Long id, CounselingSessionDTO dto) {
        CounselingSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CounselingSession", "id", id));

        verifySessionOwnership(session);

        String requestedName = dto.getStudent() != null && !dto.getStudent().trim().isEmpty()
                ? dto.getStudent().trim()
                : (dto.getStudentName() != null && !dto.getStudentName().trim().isEmpty() ? dto.getStudentName().trim() : null);

        if (requestedName != null) {
            String existingName = session.getStudentName() == null ? "" : session.getStudentName().trim();
            if (!requestedName.equalsIgnoreCase(existingName)) {
                Student target = resolveUniqueStudentByName(requestedName);
                if (target == null) {
                    throw new IllegalArgumentException("Matching student record not found.");
                }
                if (!accessService.isAdmin()) {
                    accessService.requireStudentStaffWriteAccess(target);
                    if (session.getStudent() != null && !session.getStudent().getId().equals(target.getId())) {
                        throw new AccessDeniedException("Access denied");
                    }
                }
                session.setStudent(target);
                session.setStudentName(target.getFullName());
            }
        }
        if (dto.getClassSection() != null && !dto.getClassSection().trim().isEmpty()) {
            session.setClassSection(dto.getClassSection().trim());
        }
        if (dto.getDate() != null || dto.getSessionDate() != null) {
            String d = dto.getDate() != null && !dto.getDate().trim().isEmpty() ? dto.getDate().trim() : dto.getSessionDate();
            if (d != null && !d.trim().isEmpty()) {
                session.setSessionDate(d.trim());
            }
        }
        if (dto.getTime() != null || dto.getSessionTime() != null) {
            String t = dto.getTime() != null && !dto.getTime().trim().isEmpty() ? dto.getTime().trim() : dto.getSessionTime();
            if (t != null && !t.trim().isEmpty()) {
                session.setSessionTime(t.trim());
            }
        }
        if (dto.getIssue() != null && !dto.getIssue().trim().isEmpty()) {
            session.setIssue(dto.getIssue().trim());
        }
        if (dto.getStatus() != null && !dto.getStatus().trim().isEmpty()) {
            session.setStatus(dto.getStatus().trim());
        }
        if (dto.getNotes() != null && !dto.getNotes().trim().isEmpty()) {
            session.setNotes(dto.getNotes().trim());
        }
        if (accessService.isAdmin() && dto.getCounselorName() != null && !dto.getCounselorName().trim().isEmpty()) {
            session.setCounselorName(dto.getCounselorName().trim());
        }

        return toDTO(sessionRepository.save(session));
    }

    @Override
    @Transactional(readOnly = true)
    public CounselingSessionDTO getSessionById(Long id) {
        CounselingSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CounselingSession", "id", id));
        verifySessionOwnership(session);
        return toDTO(session);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CounselingSessionDTO> getAllSessions() {
        if (accessService.isAdmin()) {
            return sessionRepository.findAll().stream().map(this::toDTO).collect(Collectors.toList());
        }
        if (accessService.isCounselor()) {
            Counselor counselor = accessService.findCurrentCounselor()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            return sessionRepository.findByCounselor(counselor).stream()
                    .map(this::toDTO)
                    .collect(Collectors.toList());
        }
        throw new AccessDeniedException("Access denied");
    }

    @Override
    @Transactional
    public void deleteSession(Long id) {
        CounselingSession session = sessionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("CounselingSession", "id", id));
        verifySessionOwnership(session);
        sessionRepository.delete(session);
        sessionRepository.flush();
    }

    private Student resolveUniqueStudentByName(String nameStr) {
        String norm = nameStr.trim().toLowerCase(Locale.ROOT);
        List<Student> matches = studentRepository.findAll().stream()
                .filter(s -> s.getFullName() != null && s.getFullName().trim().toLowerCase(Locale.ROOT).equals(norm))
                .toList();
        if (matches.size() > 1) {
            throw new DuplicateResourceException("Ambiguous student name: multiple students match.");
        }
        return matches.isEmpty() ? null : matches.get(0);
    }

    private void verifySessionOwnership(CounselingSession session) {
        if (accessService.isAdmin()) {
            return;
        }
        if (accessService.isCounselor()) {
            Counselor counselor = accessService.findCurrentCounselor()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            if (session.getCounselor() != null && counselor.getId().equals(session.getCounselor().getId())) {
                return;
            }
        }
        throw new AccessDeniedException("Access denied");
    }
}
