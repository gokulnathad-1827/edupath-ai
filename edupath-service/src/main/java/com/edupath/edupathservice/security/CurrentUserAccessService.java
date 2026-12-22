package com.edupath.edupathservice.security;

import com.edupath.edupathservice.entity.Counselor;
import com.edupath.edupathservice.entity.Parent;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.entity.Teacher;
import com.edupath.edupathservice.entity.User;
import com.edupath.edupathservice.repository.CounselorRepository;
import com.edupath.edupathservice.repository.ParentRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.repository.TeacherRepository;
import com.edupath.edupathservice.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class CurrentUserAccessService {

    private static final String ACCESS_DENIED = "Access denied";

    private final UserRepository userRepository;
    private final StudentRepository studentRepository;
    private final TeacherRepository teacherRepository;
    private final CounselorRepository counselorRepository;
    private final ParentRepository parentRepository;

    public String getCurrentEmail() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getName() == null || auth.getName().isBlank()) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        return auth.getName().trim();
    }

    public String getCurrentRole() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth.getAuthorities() == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        for (GrantedAuthority authority : auth.getAuthorities()) {
            String raw = authority == null ? null : authority.getAuthority();
            if (raw != null && !raw.isBlank()) {
                String norm = raw.trim().toUpperCase(Locale.ROOT);
                if (norm.startsWith("ROLE_")) {
                    norm = norm.substring(5).trim();
                }
                if (!norm.isEmpty()) {
                    return norm;
                }
            }
        }
        throw new AccessDeniedException(ACCESS_DENIED);
    }

    public boolean isAdmin() {
        return "ADMIN".equals(getCurrentRole());
    }

    public boolean isTeacher() {
        return "TEACHER".equals(getCurrentRole());
    }

    public boolean isCounselor() {
        return "COUNSELOR".equals(getCurrentRole());
    }

    public boolean isParent() {
        return "PARENT".equals(getCurrentRole());
    }

    public boolean isStudent() {
        return "STUDENT".equals(getCurrentRole());
    }

    public Optional<User> findCurrentUser() {
        String email = getCurrentEmail();
        return userRepository.findByEmail(email);
    }

    public Optional<Student> findCurrentStudent() {
        String email = getCurrentEmail();
        Optional<Student> byEmail = studentRepository.findByEmail(email);
        if (byEmail.isPresent()) {
            return byEmail;
        }
        return findCurrentUser().flatMap(u -> studentRepository.findByUserId(u.getId()));
    }

    public Optional<Teacher> findCurrentTeacher() {
        String email = getCurrentEmail();
        Optional<Teacher> byEmail = teacherRepository.findByEmail(email);
        if (byEmail.isPresent()) {
            return byEmail;
        }
        return findCurrentUser().flatMap(u -> teacherRepository.findByUserId(u.getId()));
    }

    public Optional<Counselor> findCurrentCounselor() {
        String email = getCurrentEmail();
        Optional<Counselor> byEmail = counselorRepository.findByEmail(email);
        if (byEmail.isPresent()) {
            return byEmail;
        }
        return findCurrentUser().flatMap(u -> counselorRepository.findByUserId(u.getId()));
    }

    public Optional<Parent> findCurrentParent() {
        String email = getCurrentEmail();
        Optional<Parent> byEmail = parentRepository.findByEmail(email);
        if (byEmail.isPresent()) {
            return byEmail;
        }
        return findCurrentUser().flatMap(u -> parentRepository.findByUserId(u.getId()));
    }

    public void requireAdmin() {
        if (!isAdmin()) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
    }

    public void requireStudentReadAccess(Student student) {
        if (student == null || student.getId() == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        String role = getCurrentRole();
        switch (role) {
            case "ADMIN" -> {
                return;
            }
            case "STUDENT" -> {
                Student current = findCurrentStudent().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (!student.getId().equals(current.getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            case "TEACHER" -> {
                Teacher current = findCurrentTeacher().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (student.getClassTeacher() == null || !current.getId().equals(student.getClassTeacher().getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            case "COUNSELOR" -> {
                Counselor current = findCurrentCounselor().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (student.getCounselor() == null || !current.getId().equals(student.getCounselor().getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            case "PARENT" -> {
                Parent current = findCurrentParent().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (student.getParent() == null || !current.getId().equals(student.getParent().getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            default -> throw new AccessDeniedException(ACCESS_DENIED);
        }
    }

    public void requireStudentUpdateAccess(Student student) {
        if (student == null || student.getId() == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        String role = getCurrentRole();
        switch (role) {
            case "ADMIN" -> {
                return;
            }
            case "STUDENT" -> {
                Student current = findCurrentStudent().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (!student.getId().equals(current.getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            case "TEACHER" -> {
                Teacher current = findCurrentTeacher().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (student.getClassTeacher() == null || !current.getId().equals(student.getClassTeacher().getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            default -> throw new AccessDeniedException(ACCESS_DENIED);
        }
    }

    public void requireStudentStaffWriteAccess(Student student) {
        if (student == null || student.getId() == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        String role = getCurrentRole();
        switch (role) {
            case "ADMIN" -> {
                return;
            }
            case "TEACHER" -> {
                Teacher current = findCurrentTeacher().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (student.getClassTeacher() == null || !current.getId().equals(student.getClassTeacher().getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            case "COUNSELOR" -> {
                Counselor current = findCurrentCounselor().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
                if (student.getCounselor() == null || !current.getId().equals(student.getCounselor().getId())) {
                    throw new AccessDeniedException(ACCESS_DENIED);
                }
            }
            default -> throw new AccessDeniedException(ACCESS_DENIED);
        }
    }

    public void requireTeacherAccess(Teacher teacher) {
        if (teacher == null || teacher.getId() == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        if (isAdmin()) {
            return;
        }
        if (isTeacher()) {
            Teacher current = findCurrentTeacher().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
            if (teacher.getId().equals(current.getId())) {
                return;
            }
        }
        throw new AccessDeniedException(ACCESS_DENIED);
    }

    public void requireCounselorAccess(Counselor counselor) {
        if (counselor == null || counselor.getId() == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        if (isAdmin()) {
            return;
        }
        if (isCounselor()) {
            Counselor current = findCurrentCounselor().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
            if (counselor.getId().equals(current.getId())) {
                return;
            }
        }
        throw new AccessDeniedException(ACCESS_DENIED);
    }

    public void requireParentAccess(Parent parent) {
        if (parent == null || parent.getId() == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        if (isAdmin()) {
            return;
        }
        if (isParent()) {
            Parent current = findCurrentParent().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
            if (parent.getId().equals(current.getId())) {
                return;
            }
        }
        throw new AccessDeniedException(ACCESS_DENIED);
    }

    public void requireNotificationUserAccess(Long requestedUserId) {
        if (isAdmin()) {
            return;
        }
        if (requestedUserId == null) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
        User current = findCurrentUser().orElseThrow(() -> new AccessDeniedException(ACCESS_DENIED));
        if (!requestedUserId.equals(current.getId())) {
            throw new AccessDeniedException(ACCESS_DENIED);
        }
    }
}
