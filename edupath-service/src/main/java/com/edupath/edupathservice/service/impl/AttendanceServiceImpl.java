package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.AttendanceDTO;
import com.edupath.edupathservice.entity.Attendance;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.entity.Teacher;
import com.edupath.edupathservice.exception.DuplicateResourceException;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.repository.AttendanceRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.AttendanceService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional
public class AttendanceServiceImpl implements AttendanceService {

    private final AttendanceRepository attendanceRepository;
    private final StudentRepository studentRepository;
    private final CurrentUserAccessService accessService;

    private AttendanceDTO toDTO(Attendance entity) {
        if (entity == null) return null;
        LocalDate dt = entity.getDate() != null ? entity.getDate() : entity.getAttendanceDate();
        return AttendanceDTO.builder()
                .id(entity.getId())
                .studentName(entity.getStudentName())
                .name(entity.getStudentName())
                .status(entity.getStatus())
                .date(dt)
                .createdAt(entity.getCreatedAt())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<AttendanceDTO> getAllAttendance() {
        List<Attendance> list = attendanceRepository.findAllByOrderByIdDesc();
        if (accessService.isAdmin()) {
            return list.stream().map(this::toDTO).collect(Collectors.toList());
        }
        if (accessService.isTeacher()) {
            Teacher teacher = accessService.findCurrentTeacher()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            List<Student> allStudents = studentRepository.findAll();
            Map<String, Long> nameCounts = allStudents.stream()
                    .map(Student::getFullName)
                    .filter(n -> n != null && !n.isBlank())
                    .collect(Collectors.groupingBy(n -> n.trim().toLowerCase(Locale.ROOT), Collectors.counting()));

            List<Student> assigned = studentRepository.findByClassTeacher(teacher);
            Set<Long> assignedIds = assigned.stream().map(Student::getId).collect(Collectors.toSet());
            Set<String> uniqueAssignedNames = assigned.stream()
                    .map(Student::getFullName)
                    .filter(n -> n != null && !n.isBlank())
                    .map(n -> n.trim().toLowerCase(Locale.ROOT))
                    .filter(n -> nameCounts.getOrDefault(n, 0L) == 1L)
                    .collect(Collectors.toSet());

            return list.stream()
                    .filter(a -> {
                        if (a.getStudentId() != null) {
                            return assignedIds.contains(a.getStudentId());
                        }
                        if (a.getStudentName() != null) {
                            String normName = a.getStudentName().trim().toLowerCase(Locale.ROOT);
                            if (uniqueAssignedNames.contains(normName)) {
                                return true;
                            }
                        }
                        return false;
                    })
                    .map(this::toDTO)
                    .collect(Collectors.toList());
        }
        throw new AccessDeniedException("Access denied");
    }

    @Override
    public AttendanceDTO markAttendance(AttendanceDTO dto) {
        String nameStr = dto.getStudentName() != null && !dto.getStudentName().trim().isEmpty()
                ? dto.getStudentName().trim()
                : (dto.getName() != null && !dto.getName().trim().isEmpty() ? dto.getName().trim() : null);

        if (nameStr == null) {
            throw new IllegalArgumentException("Student name is required.");
        }

        String statusStr = dto.getStatus() != null && !dto.getStatus().trim().isEmpty()
                ? dto.getStatus().trim()
                : "Present";

        LocalDate dateVal = dto.getDate() != null ? dto.getDate() : LocalDate.now();

        Student target = resolveUniqueStudentByName(nameStr);
        Long resolvedStudentId = null;
        String resolvedStudentName = nameStr;
        Long resolvedTeacherId = null;

        if (target != null) {
            if (!accessService.isAdmin()) {
                accessService.requireStudentStaffWriteAccess(target);
            }
            resolvedStudentId = target.getId();
            resolvedStudentName = target.getFullName();
        } else if (!accessService.isAdmin()) {
            throw new IllegalArgumentException("Matching student record not found.");
        }

        if (accessService.isTeacher()) {
            resolvedTeacherId = accessService.findCurrentTeacher()
                    .map(Teacher::getId)
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
        }

        Attendance attendance = Attendance.builder()
                .studentName(resolvedStudentName)
                .studentId(resolvedStudentId)
                .teacherId(resolvedTeacherId)
                .status(statusStr)
                .date(dateVal)
                .attendanceDate(dateVal)
                .createdAt(LocalDateTime.now())
                .build();

        Attendance saved = attendanceRepository.save(attendance);
        return toDTO(saved);
    }

    @Override
    public AttendanceDTO updateAttendance(Long id, AttendanceDTO dto) {
        Attendance attendance = attendanceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Attendance", "id", id));

        verifyAttendanceOwnership(attendance);

        String requestedName = dto.getStudentName() != null && !dto.getStudentName().trim().isEmpty()
                ? dto.getStudentName().trim()
                : (dto.getName() != null && !dto.getName().trim().isEmpty() ? dto.getName().trim() : null);

        if (requestedName != null) {
            String existingName = attendance.getStudentName() == null ? "" : attendance.getStudentName().trim();
            if (!requestedName.equalsIgnoreCase(existingName)) {
                Student target = resolveUniqueStudentByName(requestedName);
                if (target == null) {
                    throw new IllegalArgumentException("Matching student record not found.");
                }
                if (!accessService.isAdmin()) {
                    accessService.requireStudentStaffWriteAccess(target);
                    if (attendance.getStudentId() != null && !attendance.getStudentId().equals(target.getId())) {
                        throw new AccessDeniedException("Access denied");
                    }
                }
                attendance.setStudentName(target.getFullName());
                attendance.setStudentId(target.getId());
            }
        }

        if (dto.getStatus() != null && !dto.getStatus().trim().isEmpty()) {
            attendance.setStatus(dto.getStatus().trim());
        }

        if (dto.getDate() != null) {
            attendance.setDate(dto.getDate());
            attendance.setAttendanceDate(dto.getDate());
        }

        Attendance updated = attendanceRepository.save(attendance);
        return toDTO(updated);
    }

    private Student resolveUniqueStudentByName(String nameStr) {
        String norm = nameStr.trim().toLowerCase(Locale.ROOT);
        List<Student> matchingStudents = studentRepository.findAll().stream()
                .filter(s -> s.getFullName() != null && s.getFullName().trim().toLowerCase(Locale.ROOT).equals(norm))
                .toList();
        if (matchingStudents.size() > 1) {
            throw new DuplicateResourceException("Ambiguous student name: multiple students match.");
        }
        return matchingStudents.isEmpty() ? null : matchingStudents.get(0);
    }

    @Override
    public void deleteAttendance(Long id) {
        Attendance attendance = attendanceRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Attendance", "id", id));
        verifyAttendanceOwnership(attendance);
        attendanceRepository.delete(attendance);
    }

    private void verifyAttendanceOwnership(Attendance attendance) {
        if (accessService.isAdmin()) {
            return;
        }
        if (accessService.isTeacher()) {
            Teacher teacher = accessService.findCurrentTeacher()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            if (teacher.getId().equals(attendance.getTeacherId())) {
                return;
            }
            if (attendance.getStudentId() != null) {
                Student s = studentRepository.findById(attendance.getStudentId()).orElse(null);
                if (s != null && s.getClassTeacher() != null && teacher.getId().equals(s.getClassTeacher().getId())) {
                    return;
                }
            }
        }
        throw new AccessDeniedException("Access denied");
    }
}
