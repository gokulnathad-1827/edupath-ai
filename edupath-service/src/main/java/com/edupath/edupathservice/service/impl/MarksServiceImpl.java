package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.MarksDTO;
import com.edupath.edupathservice.entity.Marks;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.entity.Teacher;
import com.edupath.edupathservice.exception.DuplicateResourceException;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.repository.MarksRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.MarksService;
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
public class MarksServiceImpl implements MarksService {

    private final MarksRepository marksRepository;
    private final StudentRepository studentRepository;
    private final CurrentUserAccessService accessService;

    private MarksDTO toDTO(Marks entity) {
        if (entity == null) return null;
        return MarksDTO.builder()
                .id(entity.getId())
                .studentName(entity.getStudentName())
                .name(entity.getStudentName())
                .subject(entity.getSubject())
                .marks(entity.getMarks())
                .date(entity.getDate())
                .createdAt(entity.getCreatedAt())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<MarksDTO> getAllMarks() {
        List<Marks> list = marksRepository.findAllByOrderByIdDesc();
        if (accessService.isAdmin()) {
            return list.stream().map(this::toDTO).collect(Collectors.toList());
        }
        if (accessService.isTeacher()) {
            Teacher teacher = accessService.findCurrentTeacher()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            Map<String, Long> nameCounts = studentRepository.findAll().stream()
                    .map(Student::getFullName)
                    .filter(n -> n != null && !n.isBlank())
                    .collect(Collectors.groupingBy(n -> n.trim().toLowerCase(Locale.ROOT), Collectors.counting()));
            Set<String> uniqueAssignedNames = studentRepository.findByClassTeacher(teacher).stream()
                    .map(Student::getFullName)
                    .filter(n -> n != null && !n.isBlank())
                    .map(n -> n.trim().toLowerCase(Locale.ROOT))
                    .filter(n -> nameCounts.getOrDefault(n, 0L) == 1L)
                    .collect(Collectors.toSet());
            return list.stream()
                    .filter(m -> m.getStudentName() != null && uniqueAssignedNames.contains(m.getStudentName().trim().toLowerCase(Locale.ROOT)))
                    .map(this::toDTO)
                    .collect(Collectors.toList());
        }
        throw new AccessDeniedException("Access denied");
    }

    @Override
    public MarksDTO addMarks(MarksDTO dto) {
        String nameStr = dto.getStudentName() != null && !dto.getStudentName().trim().isEmpty()
                ? dto.getStudentName().trim()
                : (dto.getName() != null && !dto.getName().trim().isEmpty() ? dto.getName().trim() : null);

        if (nameStr == null) {
            throw new IllegalArgumentException("Student name is required.");
        }

        Student target = resolveUniqueStudentByName(nameStr);
        if (!accessService.isAdmin()) {
            if (target == null) {
                throw new IllegalArgumentException("Matching student record not found.");
            }
            accessService.requireStudentStaffWriteAccess(target);
        }
        String resolvedName = target != null ? target.getFullName() : nameStr;

        String subjectStr = dto.getSubject() != null && !dto.getSubject().trim().isEmpty()
                ? dto.getSubject().trim()
                : "General";

        String marksStr = dto.getMarks() != null && !dto.getMarks().trim().isEmpty()
                ? dto.getMarks().trim()
                : "0";

        LocalDate dateVal = dto.getDate() != null ? dto.getDate() : LocalDate.now();

        Marks marks = Marks.builder()
                .studentName(resolvedName)
                .subject(subjectStr)
                .marks(marksStr)
                .date(dateVal)
                .createdAt(LocalDateTime.now())
                .build();

        Marks saved = marksRepository.save(marks);
        return toDTO(saved);
    }

    @Override
    public MarksDTO updateMarks(Long id, MarksDTO dto) {
        Marks marks = marksRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Marks", "id", id));

        if (!accessService.isAdmin()) {
            verifyTeacherOwnsStudentName(marks.getStudentName());
        }

        String requestedName = dto.getStudentName() != null && !dto.getStudentName().trim().isEmpty()
                ? dto.getStudentName().trim()
                : (dto.getName() != null && !dto.getName().trim().isEmpty() ? dto.getName().trim() : null);

        if (requestedName != null) {
            String existingName = marks.getStudentName() == null ? "" : marks.getStudentName().trim();
            if (!requestedName.equalsIgnoreCase(existingName)) {
                Student target = resolveUniqueStudentByName(requestedName);
                if (target == null) {
                    throw new IllegalArgumentException("Matching student record not found.");
                }
                if (!accessService.isAdmin()) {
                    throw new AccessDeniedException("Access denied");
                }
                marks.setStudentName(target.getFullName());
            }
        }

        if (dto.getSubject() != null && !dto.getSubject().trim().isEmpty()) {
            marks.setSubject(dto.getSubject().trim());
        }

        if (dto.getMarks() != null && !dto.getMarks().trim().isEmpty()) {
            marks.setMarks(dto.getMarks().trim());
        }

        if (dto.getDate() != null) {
            marks.setDate(dto.getDate());
        }

        Marks updated = marksRepository.save(marks);
        return toDTO(updated);
    }

    @Override
    public void deleteMarks(Long id) {
        Marks marks = marksRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Marks", "id", id));
        if (!accessService.isAdmin()) {
            verifyTeacherOwnsStudentName(marks.getStudentName());
        }
        marksRepository.delete(marks);
    }

    private Student resolveUniqueStudentByName(String studentName) {
        if (studentName == null || studentName.isBlank()) {
            return null;
        }
        String norm = studentName.trim().toLowerCase(Locale.ROOT);
        List<Student> matches = studentRepository.findAll().stream()
                .filter(s -> s.getFullName() != null && s.getFullName().trim().toLowerCase(Locale.ROOT).equals(norm))
                .toList();
        if (matches.size() > 1) {
            throw new DuplicateResourceException("Ambiguous student name: multiple students match.");
        }
        return matches.isEmpty() ? null : matches.get(0);
    }

    private void verifyTeacherOwnsStudentName(String studentName) {
        if (!accessService.isTeacher() || studentName == null || studentName.isBlank()) {
            throw new AccessDeniedException("Access denied");
        }
        Student target = resolveUniqueStudentByName(studentName);
        if (target == null) {
            throw new AccessDeniedException("Access denied");
        }
        accessService.requireStudentStaffWriteAccess(target);
    }
}
