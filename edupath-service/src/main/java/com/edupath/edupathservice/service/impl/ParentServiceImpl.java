package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.ParentDTO;
import com.edupath.edupathservice.dto.StudentDTO;
import com.edupath.edupathservice.entity.Parent;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.entity.User;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.mapper.StudentMapper;
import com.edupath.edupathservice.repository.ParentRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.repository.UserRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.ParentService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@Transactional
public class ParentServiceImpl implements ParentService {

    @Autowired
    private ParentRepository parentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StudentRepository studentRepository;

    @Autowired
    private StudentMapper studentMapper;

    @Autowired
    private CurrentUserAccessService accessService;

    private static boolean stringsDiffer(String requested, String existing) {
        if (requested == null) {
            return false;
        }
        String reqTrim = requested.trim();
        String exTrim = existing == null ? "" : existing.trim();
        return !reqTrim.equalsIgnoreCase(exTrim);
    }


    private ParentDTO toDTO(Parent parent) {
        if (parent == null) return null;
        return ParentDTO.builder()
                .id(parent.getId())
                .parentId(parent.getParentId())
                .fullName(parent.getFullName())
                .fatherName(parent.getFatherName())
                .motherName(parent.getMotherName())
                .guardianName(parent.getGuardianName())
                .relationship(parent.getRelationship())
                .email(parent.getEmail())
                .phoneNumber(parent.getPhoneNumber())
                .address(parent.getAddress())
                .occupation(parent.getOccupation())
                .childName(parent.getChildName())
                .status(parent.getStatus())
                .userId(parent.getUser() != null ? parent.getUser().getId() : null)
                .build();
    }

    private Parent toEntity(ParentDTO dto) {
        if (dto == null) return null;
        return Parent.builder()
                .parentId(dto.getParentId())
                .fullName(dto.getFullName() != null ? dto.getFullName() : dto.getFatherName())
                .fatherName(dto.getFatherName())
                .motherName(dto.getMotherName())
                .guardianName(dto.getGuardianName())
                .relationship(dto.getRelationship())
                .email(dto.getEmail())
                .phoneNumber(dto.getPhoneNumber())
                .address(dto.getAddress())
                .occupation(dto.getOccupation())
                .childName(dto.getChildName())
                .status(dto.getStatus() != null ? dto.getStatus() : "ACTIVE")
                .build();
    }

    @Override
    public ParentDTO createParent(ParentDTO parentDTO) {
        Parent parent = toEntity(parentDTO);

        Long numericUserId = parentDTO.getNumericUserId();
        User user = null;
        if (numericUserId != null) {
            user = userRepository.findById(numericUserId).orElse(null);
        }
        if (user == null && parentDTO.getEmail() != null) {
            user = userRepository.findByEmail(parentDTO.getEmail().trim()).orElse(null);
        }
        if (user != null) {
            parent.setUser(user);
        }

        Parent saved = parentRepository.save(parent);
        return toDTO(saved);
    }

    @Override
    public ParentDTO updateParent(Long id, ParentDTO dto) {
        Parent parent = parentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Parent", "id", id));

        accessService.requireParentAccess(parent);
        boolean admin = accessService.isAdmin();

        if (!admin) {
            if (stringsDiffer(dto.getChildName(), parent.getChildName())
                    || stringsDiffer(dto.getStatus(), parent.getStatus())
                    || stringsDiffer(dto.getEmail(), parent.getEmail())) {
                throw new AccessDeniedException("Access denied");
            }
        }

        if (dto.getFullName() != null) parent.setFullName(dto.getFullName().trim());
        if (dto.getFatherName() != null) parent.setFatherName(dto.getFatherName().trim());
        if (dto.getMotherName() != null) parent.setMotherName(dto.getMotherName().trim());
        if (dto.getGuardianName() != null) parent.setGuardianName(dto.getGuardianName().trim());
        if (dto.getRelationship() != null) parent.setRelationship(dto.getRelationship().trim());
        if (dto.getPhoneNumber() != null) parent.setPhoneNumber(dto.getPhoneNumber().trim());
        if (dto.getAddress() != null) parent.setAddress(dto.getAddress().trim());
        if (dto.getOccupation() != null) parent.setOccupation(dto.getOccupation().trim());

        if (admin) {
            if (dto.getEmail() != null) parent.setEmail(dto.getEmail().trim());
            if (dto.getChildName() != null) parent.setChildName(dto.getChildName().trim());
            if (dto.getStatus() != null) parent.setStatus(dto.getStatus().trim());
        }

        // Only admins may alter user linkage
        if (admin && parent.getUser() == null) {
            Long numericUserId = dto.getNumericUserId();
            User user = null;
            if (numericUserId != null) {
                user = userRepository.findById(numericUserId).orElse(null);
            }
            if (user == null && parent.getEmail() != null) {
                user = userRepository.findByEmail(parent.getEmail().trim()).orElse(null);
            }
            if (user != null) {
                parent.setUser(user);
            }
        }

        // Synchronize with User entity if linked
        try {
            if (parent.getUser() != null) {
                User user = parent.getUser();
                if (parent.getFullName() != null) user.setFullName(parent.getFullName());
                if (admin && parent.getEmail() != null) user.setEmail(parent.getEmail());
                if (parent.getPhoneNumber() != null) user.setPhoneNumber(parent.getPhoneNumber());
                userRepository.save(user);
            }
        } catch (Exception ignored) {}

        Parent updated = parentRepository.save(parent);
        return toDTO(updated);
    }

    @Override
    @Transactional(readOnly = true)
    public ParentDTO getParentById(Long id) {
        Parent parent = parentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Parent", "id", id));
        accessService.requireParentAccess(parent);
        return toDTO(parent);
    }

    @Override
    @Transactional(readOnly = true)
    public ParentDTO findParentByIdentifier(String identifier) {
        if (identifier == null || identifier.trim().isEmpty()) {
            throw new ResourceNotFoundException("Parent", "identifier", identifier);
        }
        String cleanId = identifier.trim();

        Parent resolved = parentRepository.findByEmail(cleanId)
                .or(() -> parentRepository.findByParentId(cleanId))
                .orElse(null);

        if (resolved == null) {
            try {
                Long numericId = Long.parseLong(cleanId);
                resolved = parentRepository.findByUserId(numericId)
                        .or(() -> parentRepository.findById(numericId))
                        .orElse(null);
            } catch (NumberFormatException ignored) {}
        }

        if (resolved == null) {
            throw new ResourceNotFoundException("Parent", "identifier", identifier);
        }

        accessService.requireParentAccess(resolved);
        return toDTO(resolved);
    }

    @Override
    public ParentDTO getParentByEmail(String email) {
        return findParentByIdentifier(email);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ParentDTO> getAllParents() {
        return parentRepository.findAll()
                .stream()
                .map(this::toDTO)
                .collect(Collectors.toList());
    }

    @Override
    public void deleteParent(Long id) {
        Parent parent = parentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Parent", "id", id));

        List<Student> students = studentRepository.findByParent(parent);
        for (Student student : students) {
            student.setParent(null);
        }
        studentRepository.saveAllAndFlush(students);

        parent.setUser(null);
        parentRepository.saveAndFlush(parent);

        parentRepository.delete(parent);
        parentRepository.flush();
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO getLinkedStudentForParent(Long parentId) {
        Parent parent = parentRepository.findById(parentId)
                .orElseThrow(() -> new ResourceNotFoundException("Parent", "id", parentId));

        accessService.requireParentAccess(parent);

        List<Student> studentsByParent = studentRepository.findByParent(parent);
        if (!studentsByParent.isEmpty()) {
            return studentMapper.toDTO(studentsByParent.get(0));
        }

        throw new ResourceNotFoundException("Student", "parentId", parentId);
    }

    @Override
    @Transactional(readOnly = true)
    public void validateParentChildRelationship(Long parentId, Long studentId) {
        Parent parent = parentRepository.findById(parentId)
                .orElseThrow(() -> new ResourceNotFoundException("Parent", "id", parentId));

        accessService.requireParentAccess(parent);

        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", studentId));

        boolean isLinked = student.getParent() != null && student.getParent().getId().equals(parent.getId());
        if (!isLinked) {
            throw new AccessDeniedException("Access denied");
        }
    }
}

