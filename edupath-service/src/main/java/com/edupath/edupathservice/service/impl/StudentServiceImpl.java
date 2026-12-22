package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.StudentAttendanceSummaryDTO;
import com.edupath.edupathservice.dto.StudentClassRankDTO;
import com.edupath.edupathservice.dto.StudentDTO;
import com.edupath.edupathservice.dto.StudentOverallPercentageDTO;
import com.edupath.edupathservice.entity.Attendance;
import com.edupath.edupathservice.entity.CounselingSession;
import com.edupath.edupathservice.entity.Counselor;
import com.edupath.edupathservice.entity.Marks;
import com.edupath.edupathservice.entity.Parent;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.entity.Teacher;
import com.edupath.edupathservice.entity.User;
import com.edupath.edupathservice.exception.DuplicateResourceException;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.mapper.StudentMapper;
import com.edupath.edupathservice.repository.AttendanceRepository;
import com.edupath.edupathservice.repository.CounselingSessionRepository;
import com.edupath.edupathservice.repository.CounselorRepository;
import com.edupath.edupathservice.repository.MarksRepository;
import com.edupath.edupathservice.repository.ParentRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.repository.TeacherRepository;
import com.edupath.edupathservice.repository.UserRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.StudentService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional
public class StudentServiceImpl implements StudentService {

    private final StudentRepository studentRepository;
    private final TeacherRepository teacherRepository;
    private final CounselorRepository counselorRepository;
    private final ParentRepository parentRepository;
    private final UserRepository userRepository;
    private final CounselingSessionRepository counselingSessionRepository;
    private final AttendanceRepository attendanceRepository;
    private final MarksRepository marksRepository;
    private final StudentMapper studentMapper;
    private final CurrentUserAccessService accessService;

    private static boolean stringsDiffer(String requested, String existing) {
        if (requested == null) {
            return false;
        }
        String reqTrim = requested.trim();
        String exTrim = existing == null ? "" : existing.trim();
        return !reqTrim.equalsIgnoreCase(exTrim);
    }

    @Override
    public StudentDTO createStudent(StudentDTO dto) {

        if (dto.getStudentId() != null &&
                studentRepository.existsByStudentId(dto.getStudentId())) {
            throw new DuplicateResourceException(
                    "Student", "studentId", dto.getStudentId());
        }

        if (dto.getAdmissionNumber() != null &&
                studentRepository.existsByAdmissionNumber(dto.getAdmissionNumber())) {
            throw new DuplicateResourceException(
                    "Student", "admissionNumber", dto.getAdmissionNumber());
        }

        Student student = studentMapper.toEntity(dto);

        if (student.getStudentId() == null || student.getStudentId().trim().isEmpty()) {
            student.setStudentId("STU-" + System.currentTimeMillis());
        }

        if (student.getAdmissionNumber() == null || student.getAdmissionNumber().trim().isEmpty()) {
            student.setAdmissionNumber("ADM-" + System.currentTimeMillis());
        }

        // Link only an existing User account; never fabricate placeholder passwords or pick an arbitrary role
        User existingUser = null;
        Long numericUserId = dto.getNumericUserId();
        if (numericUserId != null) {
            existingUser = userRepository.findById(numericUserId).orElse(null);
        }
        if (existingUser == null && dto.getEmail() != null && !dto.getEmail().trim().isEmpty()) {
            existingUser = userRepository.findByEmail(dto.getEmail().trim()).orElse(null);
        }

        if (existingUser != null) {
            Optional<Student> studentWithUser = studentRepository.findByUserId(existingUser.getId());
            if (studentWithUser.isEmpty()) {
                student.setUser(existingUser);
            }
        }

        // Optional Parent
        if (dto.getParentId() != null) {
            Parent parent = parentRepository.findById(dto.getParentId())
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Parent", "id", dto.getParentId()));
            student.setParent(parent);
        }

        // Optional Counselor
        if (dto.getCounselorId() != null) {
            Counselor counselor = counselorRepository.findById(dto.getCounselorId())
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Counselor", "id", dto.getCounselorId()));
            student.setCounselor(counselor);
        }

        // Optional Class Teacher
        if (dto.getClassTeacherId() != null) {
            Teacher teacher = teacherRepository.findById(dto.getClassTeacherId())
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Teacher", "id", dto.getClassTeacherId()));
            student.setClassTeacher(teacher);
        }

        Student savedStudent = studentRepository.save(student);
        return studentMapper.toDTO(savedStudent);
    }

    @Override
    public StudentDTO updateStudent(Long id, StudentDTO dto) {

        Student student = studentRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "id", id));

        accessService.requireStudentUpdateAccess(student);
        boolean admin = accessService.isAdmin();

        if (!admin) {
            Long currentParentId = student.getParent() != null ? student.getParent().getId() : null;
            Long currentCounselorId = student.getCounselor() != null ? student.getCounselor().getId() : null;
            Long currentTeacherId = student.getClassTeacher() != null ? student.getClassTeacher().getId() : null;

            if (dto.getParentId() != null && !dto.getParentId().equals(currentParentId)) {
                throw new AccessDeniedException("Access denied");
            }
            if (dto.getCounselorId() != null && !dto.getCounselorId().equals(currentCounselorId)) {
                throw new AccessDeniedException("Access denied");
            }
            if (dto.getClassTeacherId() != null && !dto.getClassTeacherId().equals(currentTeacherId)) {
                throw new AccessDeniedException("Access denied");
            }
            if (stringsDiffer(dto.getStatus(), student.getStatus())
                    || stringsDiffer(dto.getEmail(), student.getEmail())
                    || stringsDiffer(dto.getFullName(), student.getFullName())
                    || stringsDiffer(dto.getClassName(), student.getClassName())
                    || stringsDiffer(dto.getSection(), student.getSection())
                    || stringsDiffer(dto.getAcademicYear(), student.getAcademicYear())) {
                throw new AccessDeniedException("Access denied");
            }
        }

        if (dto.getGender() != null) student.setGender(dto.getGender());
        if (dto.getDateOfBirth() != null) student.setDateOfBirth(dto.getDateOfBirth());
        if (dto.getBloodGroup() != null) student.setBloodGroup(dto.getBloodGroup());
        if (dto.getAddress() != null) student.setAddress(dto.getAddress().trim());
        if (dto.getPhoneNumber() != null) student.setPhoneNumber(dto.getPhoneNumber().trim());
        if (dto.getParentPhone() != null) student.setParentPhone(dto.getParentPhone().trim());

        if (admin) {
            if (dto.getFullName() != null) student.setFullName(dto.getFullName().trim());
            if (dto.getClassName() != null) student.setClassName(dto.getClassName().trim());
            if (dto.getSection() != null) student.setSection(dto.getSection().trim());
            if (dto.getAcademicYear() != null) student.setAcademicYear(dto.getAcademicYear());
            if (dto.getEmail() != null) student.setEmail(dto.getEmail().trim());
            if (dto.getStatus() != null) student.setStatus(dto.getStatus());
        }

        // Only admins may alter user linkage or assignments
        if (admin && student.getUser() == null) {
            Long numericUserId = dto.getNumericUserId();
            User user = null;
            if (numericUserId != null) {
                user = userRepository.findById(numericUserId).orElse(null);
            }
            if (user == null && student.getEmail() != null) {
                user = userRepository.findByEmail(student.getEmail().trim()).orElse(null);
            }
            if (user != null) {
                Optional<Student> studentWithUser = studentRepository.findByUserId(user.getId());
                if (studentWithUser.isEmpty() || studentWithUser.get().getId().equals(student.getId())) {
                    student.setUser(user);
                }
            }
        }

        // Synchronize with User entity if linked
        try {
            if (student.getUser() != null) {
                User user = student.getUser();
                if (admin && dto.getFullName() != null) user.setFullName(dto.getFullName().trim());
                if (admin && dto.getEmail() != null) user.setEmail(dto.getEmail().trim());
                if (dto.getPhoneNumber() != null) user.setPhoneNumber(dto.getPhoneNumber().trim());
                userRepository.save(user);
            }
        } catch (Exception ignored) {}

        if (admin && dto.getParentId() != null) {
            Parent parent = parentRepository.findById(dto.getParentId())
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Parent", "id", dto.getParentId()));
            student.setParent(parent);
        }

        if (admin && dto.getCounselorId() != null) {
            Counselor counselor = counselorRepository.findById(dto.getCounselorId())
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Counselor", "id", dto.getCounselorId()));
            student.setCounselor(counselor);
        }

        if (admin && dto.getClassTeacherId() != null) {
            Teacher teacher = teacherRepository.findById(dto.getClassTeacherId())
                    .orElseThrow(() ->
                            new ResourceNotFoundException("Teacher", "id", dto.getClassTeacherId()));
            student.setClassTeacher(teacher);
        }

        return studentMapper.toDTO(studentRepository.save(student));
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO getStudentById(Long id) {

        Student student = studentRepository.findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "id", id));
        accessService.requireStudentReadAccess(student);
        return studentMapper.toDTO(student);
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO getStudentByStudentId(String studentId) {

        Student student = studentRepository.findByStudentId(studentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "studentId", studentId));
        accessService.requireStudentReadAccess(student);
        return studentMapper.toDTO(student);
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO getStudentByAdmissionNumber(String admissionNumber) {

        Student student = studentRepository.findByAdmissionNumber(admissionNumber)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "admissionNumber", admissionNumber));
        accessService.requireStudentReadAccess(student);
        return studentMapper.toDTO(student);
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO getStudentByUserId(Long userId) {

        Student student = studentRepository.findByUserId(userId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "userId", userId));
        accessService.requireStudentReadAccess(student);
        return studentMapper.toDTO(student);
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO getStudentByEmail(String email) {
        Student student = studentRepository.findByEmail(email)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "email", email));
        accessService.requireStudentReadAccess(student);
        return studentMapper.toDTO(student);
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO findStudentByIdentifier(String identifier) {
        if (identifier == null || identifier.trim().isEmpty()) {
            throw new ResourceNotFoundException("Student", "identifier", identifier);
        }
        String clean = identifier.trim();

        Student resolved = null;
        try {
            Long numericId = Long.parseLong(clean);
            resolved = studentRepository.findByUserId(numericId)
                    .or(() -> studentRepository.findById(numericId))
                    .orElse(null);
        } catch (NumberFormatException ignored) {}

        if (resolved == null) {
            resolved = studentRepository.findByEmail(clean)
                    .or(() -> studentRepository.findByStudentId(clean))
                    .orElseThrow(() -> new ResourceNotFoundException("Student", "identifier", clean));
        }

        accessService.requireStudentReadAccess(resolved);
        return studentMapper.toDTO(resolved);
    }

    @Override
    @Transactional(readOnly = true)
    public StudentDTO findByRollNumber(String rollNumber) {

        Student student = studentRepository.findByRollNumber(rollNumber)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "rollNumber", rollNumber));
        accessService.requireStudentReadAccess(student);
        return studentMapper.toDTO(student);
    }

    @Override
    @Transactional(readOnly = true)
    public List<StudentDTO> getStudentsByClass(String className, String section) {
        List<Student> students = studentRepository.findByClassNameAndSection(className, section);
        return studentMapper.toDTOList(filterStudentsForCaller(students));
    }

    @Override
    @Transactional(readOnly = true)
    public List<StudentDTO> getAllStudents() {
        if (accessService.isAdmin()) {
            return studentMapper.toDTOList(studentRepository.findAll());
        }
        if (accessService.isTeacher()) {
            Teacher teacher = accessService.findCurrentTeacher()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            return studentMapper.toDTOList(studentRepository.findByClassTeacher(teacher));
        }
        if (accessService.isCounselor()) {
            Counselor counselor = accessService.findCurrentCounselor()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            return studentMapper.toDTOList(studentRepository.findByCounselor(counselor));
        }
        throw new AccessDeniedException("Access denied");
    }

    private List<Student> filterStudentsForCaller(List<Student> students) {
        if (accessService.isAdmin()) {
            return students;
        }
        if (accessService.isTeacher()) {
            Teacher teacher = accessService.findCurrentTeacher()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            return students.stream()
                    .filter(s -> s.getClassTeacher() != null && teacher.getId().equals(s.getClassTeacher().getId()))
                    .toList();
        }
        if (accessService.isCounselor()) {
            Counselor counselor = accessService.findCurrentCounselor()
                    .orElseThrow(() -> new AccessDeniedException("Access denied"));
            return students.stream()
                    .filter(s -> s.getCounselor() != null && counselor.getId().equals(s.getCounselor().getId()))
                    .toList();
        }
        throw new AccessDeniedException("Access denied");
    }

    @Override
    public StudentDTO assignTeacher(Long studentId, Long teacherId) {

        Student student = studentRepository.findById(studentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "id", studentId));

        Teacher teacher = teacherRepository.findById(teacherId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Teacher", "id", teacherId));

        student.setClassTeacher(teacher);

        return studentMapper.toDTO(studentRepository.save(student));
    }

    @Override
    public StudentDTO assignCounselor(Long studentId, Long counselorId) {

        Student student = studentRepository.findById(studentId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Student", "id", studentId));

        Counselor counselor = counselorRepository.findById(counselorId)
                .orElseThrow(() ->
                        new ResourceNotFoundException("Counselor", "id", counselorId));

        student.setCounselor(counselor);

        return studentMapper.toDTO(studentRepository.save(student));
    }

    @Override
    @Transactional
    public void deleteStudent(Long id) {
        Student student = studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", id));

        // 1. Delete student-owned dependent records
        studentRepository.deleteCounselingSessionsByStudentId(id);
        studentRepository.deleteAttendanceByStudentId(id);
        studentRepository.deleteAttendancesByStudentId(id);
        studentRepository.deleteMarksByStudentId(id);
        studentRepository.deleteCareerRecCoursesByStudentId(id);
        studentRepository.deleteCareerRecSkillsByStudentId(id);
        studentRepository.deleteCareerRecommendationsByStudentId(id);
        studentRepository.deleteCareerAssessmentsByStudentId(id);
        studentRepository.deleteStudentAcademicProfileByStudentId(id);

        // 2. Clear entity relationships
        student.setClassTeacher(null);
        student.setParent(null);
        student.setCounselor(null);
        studentRepository.saveAndFlush(student);

        // 3. Delete student entity
        studentRepository.delete(student);
        studentRepository.flush();
    }

    @Override
    @Transactional(readOnly = true)
    public StudentOverallPercentageDTO getStudentOverallPercentage(Long id) {
        Student student = studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", id));
        accessService.requireStudentReadAccess(student);

        String fullName = student.getFullName();
        List<Marks> allMarks = marksRepository.findAllByOrderByIdDesc();
        List<Marks> studentMarks = allMarks.stream()
                .filter(m -> fullName != null && fullName.equalsIgnoreCase(m.getStudentName()))
                .toList();

        if (studentMarks.isEmpty()) {
            return StudentOverallPercentageDTO.builder()
                    .studentId(student.getId())
                    .studentName(fullName)
                    .overallPercentage(0.0)
                    .totalSubjects(0)
                    .hasMarksData(false)
                    .grade("N/A")
                    .build();
        }

        double totalMarks = 0.0;
        int validSubjectCount = 0;

        for (Marks m : studentMarks) {
            if (m.getMarks() != null) {
                try {
                    double val = Double.parseDouble(m.getMarks().trim());
                    totalMarks += val;
                    validSubjectCount++;
                } catch (Exception ignored) {}
            }
        }

        if (validSubjectCount == 0) {
            return StudentOverallPercentageDTO.builder()
                    .studentId(student.getId())
                    .studentName(fullName)
                    .overallPercentage(0.0)
                    .totalSubjects(0)
                    .hasMarksData(false)
                    .grade("N/A")
                    .build();
        }

        double avgPercentage = Math.round((totalMarks / validSubjectCount) * 10.0) / 10.0;
        String grade = "B";
        if (avgPercentage >= 90.0) grade = "A+";
        else if (avgPercentage >= 80.0) grade = "A";
        else if (avgPercentage >= 70.0) grade = "B+";
        else if (avgPercentage >= 60.0) grade = "B";
        else if (avgPercentage >= 50.0) grade = "C";
        else grade = "D";

        return StudentOverallPercentageDTO.builder()
                .studentId(student.getId())
                .studentName(fullName)
                .overallPercentage(avgPercentage)
                .totalSubjects(validSubjectCount)
                .hasMarksData(true)
                .grade(grade)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public StudentClassRankDTO getStudentClassRank(Long id) {
        Student student = studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", id));
        accessService.requireStudentReadAccess(student);

        String className = student.getClassName() != null ? student.getClassName().trim() : "";
        String section = student.getSection() != null ? student.getSection().trim() : "";

        List<Student> allStudents = studentRepository.findAll();

        String normClass = className.replaceAll("(?i)^class\\s*", "").replaceAll("(?i)^grade\\s*", "").toUpperCase();
        String normSec = section.toUpperCase();

        List<Student> peers = allStudents.stream().filter(s -> {
            String sClass = s.getClassName() != null ? s.getClassName().trim() : "";
            String sSec = s.getSection() != null ? s.getSection().trim() : "";

            String sNormClass = sClass.replaceAll("(?i)^class\\s*", "").replaceAll("(?i)^grade\\s*", "").toUpperCase();
            String sNormSec = sSec.toUpperCase();

            boolean classMatches = normClass.isEmpty() || sNormClass.equalsIgnoreCase(normClass);
            boolean secMatches = normSec.isEmpty() || sNormSec.equalsIgnoreCase(normSec);

            return classMatches && secMatches;
        }).toList();

        if (peers.isEmpty()) {
            peers = List.of(student);
        }

        List<Marks> allMarks = marksRepository.findAllByOrderByIdDesc();

        class StudentScore {
            Student s;
            double pct;
            boolean hasMarks;

            StudentScore(Student s, double pct, boolean hasMarks) {
                this.s = s;
                this.pct = pct;
                this.hasMarks = hasMarks;
            }
        }

        List<StudentScore> scores = new ArrayList<>();
        for (Student peer : peers) {
            String name = peer.getFullName();
            List<Marks> pMarks = allMarks.stream()
                    .filter(m -> name != null && name.equalsIgnoreCase(m.getStudentName()))
                    .toList();

            double total = 0.0;
            int count = 0;
            for (Marks m : pMarks) {
                if (m.getMarks() != null) {
                    try {
                        total += Double.parseDouble(m.getMarks().trim());
                        count++;
                    } catch (Exception ignored) {}
                }
            }

            if (count > 0) {
                double avg = Math.round((total / count) * 10.0) / 10.0;
                scores.add(new StudentScore(peer, avg, true));
            } else {
                scores.add(new StudentScore(peer, 0.0, false));
            }
        }

        StudentScore targetScore = scores.stream()
                .filter(sc -> sc.s.getId().equals(student.getId()))
                .findFirst()
                .orElse(new StudentScore(student, 0.0, false));

        if (!targetScore.hasMarks) {
            return StudentClassRankDTO.builder()
                    .studentId(student.getId())
                    .studentName(student.getFullName())
                    .className(className)
                    .section(section)
                    .overallPercentage(0.0)
                    .classRank(null)
                    .totalStudents(peers.size())
                    .hasRankData(false)
                    .build();
        }

        List<StudentScore> rankedList = scores.stream()
                .filter(sc -> sc.hasMarks)
                .sorted((a, b) -> Double.compare(b.pct, a.pct))
                .toList();

        int currentRank = 1;
        Integer calculatedRank = null;

        for (int i = 0; i < rankedList.size(); i++) {
            if (i > 0 && Double.compare(rankedList.get(i).pct, rankedList.get(i - 1).pct) != 0) {
                currentRank = i + 1;
            }
            if (rankedList.get(i).s.getId().equals(student.getId())) {
                calculatedRank = currentRank;
                break;
            }
        }

        return StudentClassRankDTO.builder()
                .studentId(student.getId())
                .studentName(student.getFullName())
                .className(className)
                .section(section)
                .overallPercentage(targetScore.pct)
                .classRank(calculatedRank != null ? calculatedRank : 1)
                .totalStudents(peers.size())
                .hasRankData(true)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public StudentAttendanceSummaryDTO getStudentAttendanceSummary(Long id) {
        Student student = studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", id));
        accessService.requireStudentReadAccess(student);

        String fullName = student.getFullName();
        List<Attendance> allAttendance = attendanceRepository.findAllByOrderByIdDesc();
        List<Attendance> studentRecords = allAttendance.stream()
                .filter(a -> (a.getStudentId() != null && a.getStudentId().equals(student.getId()))
                        || (fullName != null && a.getStudentName() != null && fullName.equalsIgnoreCase(a.getStudentName().trim())))
                .toList();

        if (studentRecords.isEmpty()) {
            return StudentAttendanceSummaryDTO.builder()
                    .studentId(student.getId())
                    .studentName(fullName)
                    .presentDays(0)
                    .totalDays(0)
                    .attendancePercentage(0.0)
                    .hasAttendanceData(false)
                    .status("No Records Logged")
                    .build();
        }

        int totalDays = studentRecords.size();
        int presentDays = 0;
        for (Attendance a : studentRecords) {
            String st = a.getStatus();
            if (st != null && (st.equalsIgnoreCase("Present") || st.equalsIgnoreCase("P") || st.equalsIgnoreCase("PRESENT"))) {
                presentDays++;
            }
        }

        double pct = Math.round((presentDays * 100.0 / totalDays) * 10.0) / 10.0;
        String statusStr = "Good";
        if (pct >= 90.0) statusStr = "Excellent";
        else if (pct >= 75.0) statusStr = "Good";
        else if (pct >= 60.0) statusStr = "Average";
        else statusStr = "Needs Attention";

        return StudentAttendanceSummaryDTO.builder()
                .studentId(student.getId())
                .studentName(fullName)
                .presentDays(presentDays)
                .totalDays(totalDays)
                .attendancePercentage(pct)
                .hasAttendanceData(true)
                .status(statusStr)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public List<com.edupath.edupathservice.dto.StudentSubjectAttendanceDTO> getStudentSubjectAttendance(Long id) {
        Student student = studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", id));
        accessService.requireStudentReadAccess(student);

        String fullName = student.getFullName();
        List<Attendance> allAttendance = attendanceRepository.findAllByOrderByIdDesc();
        List<Attendance> studentRecords = allAttendance.stream()
                .filter(a -> (a.getStudentId() != null && a.getStudentId().equals(student.getId()))
                        || (fullName != null && a.getStudentName() != null && fullName.equalsIgnoreCase(a.getStudentName().trim())))
                .toList();

        if (studentRecords.isEmpty()) {
            return java.util.Collections.emptyList();
        }

        java.util.Map<String, List<Attendance>> subjectGroups = new java.util.LinkedHashMap<>();
        for (Attendance a : studentRecords) {
            String sub = a.getSubject();
            if (sub == null || sub.trim().isEmpty()) {
                sub = "Overall Attendance";
            } else {
                sub = sub.trim();
            }
            subjectGroups.computeIfAbsent(sub, k -> new ArrayList<>()).add(a);
        }

        List<com.edupath.edupathservice.dto.StudentSubjectAttendanceDTO> result = new ArrayList<>();
        for (java.util.Map.Entry<String, List<Attendance>> entry : subjectGroups.entrySet()) {
            List<Attendance> list = entry.getValue();
            int total = list.size();
            int present = 0;
            for (Attendance a : list) {
                String st = a.getStatus();
                if (st != null && (st.equalsIgnoreCase("Present") || st.equalsIgnoreCase("P") || st.equalsIgnoreCase("PRESENT"))) {
                    present++;
                }
            }
            double pct = Math.round((present * 100.0 / (total > 0 ? total : 1)) * 10.0) / 10.0;
            result.add(com.edupath.edupathservice.dto.StudentSubjectAttendanceDTO.builder()
                    .subject(entry.getKey())
                    .present(present)
                    .total(total)
                    .percentage(pct)
                    .hasData(true)
                    .build());
        }

        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public List<com.edupath.edupathservice.dto.MarksDTO> getStudentMarks(Long id) {
        Student student = studentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Student", "id", id));
        accessService.requireStudentReadAccess(student);

        String fullName = student.getFullName();
        List<Marks> allMarks = marksRepository.findAllByOrderByIdDesc();
        List<Marks> studentMarks = allMarks.stream()
                .filter(m -> fullName != null && m.getStudentName() != null && fullName.equalsIgnoreCase(m.getStudentName().trim()))
                .toList();

        List<com.edupath.edupathservice.dto.MarksDTO> dtos = new ArrayList<>();
        for (Marks m : studentMarks) {
            dtos.add(com.edupath.edupathservice.dto.MarksDTO.builder()
                    .id(m.getId())
                    .studentName(m.getStudentName())
                    .name(m.getStudentName())
                    .subject(m.getSubject())
                    .marks(m.getMarks())
                    .date(m.getDate())
                    .createdAt(m.getCreatedAt())
                    .build());
        }

        return dtos;
    }
}
