package com.edupath.edupathservice.security;

import com.edupath.edupathservice.dto.AttendanceDTO;
import com.edupath.edupathservice.dto.CounselingSessionDTO;
import com.edupath.edupathservice.dto.MarksDTO;
import com.edupath.edupathservice.dto.NotificationDTO;
import com.edupath.edupathservice.dto.ParentDTO;
import com.edupath.edupathservice.dto.StudentDTO;
import com.edupath.edupathservice.dto.TeacherDTO;
import com.edupath.edupathservice.entity.*;
import com.edupath.edupathservice.exception.DuplicateResourceException;
import com.edupath.edupathservice.exception.ResourceNotFoundException;
import com.edupath.edupathservice.mapper.StudentMapper;
import com.edupath.edupathservice.repository.*;
import com.edupath.edupathservice.service.impl.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OwnershipAndIdorSecurityTest {

    @Mock private UserRepository userRepository;
    @Mock private StudentRepository studentRepository;
    @Mock private TeacherRepository teacherRepository;
    @Mock private CounselorRepository counselorRepository;
    @Mock private ParentRepository parentRepository;
    @Mock private CounselingSessionRepository counselingSessionRepository;
    @Mock private AttendanceRepository attendanceRepository;
    @Mock private MarksRepository marksRepository;
    @Mock private NotificationRepository notificationRepository;
    @Mock private StudentAcademicProfileRepository profileRepository;
    @Mock private StudentMapper studentMapper;

    private CurrentUserAccessService accessService;
    private StudentServiceImpl studentService;
    private ParentServiceImpl parentService;
    private TeacherServiceImpl teacherService;
    private CounselorServiceImpl counselorService;
    private CounselingSessionServiceImpl counselingSessionService;
    private AttendanceServiceImpl attendanceService;
    private MarksServiceImpl marksService;
    private NotificationServiceImpl notificationService;
    private StudentAcademicProfileServiceImpl profileService;

    private Teacher teacherA;
    private Teacher teacherB;
    private Counselor counselorA;
    private Counselor counselorB;
    private Parent parentA;
    private Parent parentB;
    private Student studentA;
    private Student studentB;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();

        accessService = new CurrentUserAccessService(
                userRepository, studentRepository, teacherRepository, counselorRepository, parentRepository
        );

        studentService = new StudentServiceImpl(
                studentRepository, teacherRepository, counselorRepository, parentRepository,
                userRepository, counselingSessionRepository, attendanceRepository, marksRepository,
                studentMapper, accessService
        );

        parentService = new ParentServiceImpl();
        ReflectionTestUtils.setField(parentService, "parentRepository", parentRepository);
        ReflectionTestUtils.setField(parentService, "userRepository", userRepository);
        ReflectionTestUtils.setField(parentService, "studentRepository", studentRepository);
        ReflectionTestUtils.setField(parentService, "studentMapper", studentMapper);
        ReflectionTestUtils.setField(parentService, "accessService", accessService);

        teacherService = new TeacherServiceImpl();
        ReflectionTestUtils.setField(teacherService, "teacherRepository", teacherRepository);
        ReflectionTestUtils.setField(teacherService, "userRepository", userRepository);
        ReflectionTestUtils.setField(teacherService, "studentRepository", studentRepository);
        ReflectionTestUtils.setField(teacherService, "attendanceRepository", attendanceRepository);
        ReflectionTestUtils.setField(teacherService, "marksRepository", marksRepository);
        ReflectionTestUtils.setField(teacherService, "studentMapper", studentMapper);
        ReflectionTestUtils.setField(teacherService, "accessService", accessService);

        counselorService = new CounselorServiceImpl();
        ReflectionTestUtils.setField(counselorService, "counselorRepository", counselorRepository);
        ReflectionTestUtils.setField(counselorService, "userRepository", userRepository);
        ReflectionTestUtils.setField(counselorService, "studentRepository", studentRepository);
        ReflectionTestUtils.setField(counselorService, "counselingSessionRepository", counselingSessionRepository);
        ReflectionTestUtils.setField(counselorService, "attendanceRepository", attendanceRepository);
        ReflectionTestUtils.setField(counselorService, "marksRepository", marksRepository);
        ReflectionTestUtils.setField(counselorService, "accessService", accessService);

        counselingSessionService = new CounselingSessionServiceImpl(
                counselingSessionRepository, studentRepository, accessService
        );
        attendanceService = new AttendanceServiceImpl(attendanceRepository, studentRepository, accessService);
        marksService = new MarksServiceImpl(marksRepository, studentRepository, accessService);
        notificationService = new NotificationServiceImpl(notificationRepository, userRepository, accessService);
        profileService = new StudentAcademicProfileServiceImpl(profileRepository, studentRepository, accessService);

        teacherA = Teacher.builder().id(10L).email("teachera@test.local").fullName("Teacher A").status("ACTIVE").build();
        teacherB = Teacher.builder().id(11L).email("teacherb@test.local").fullName("Teacher B").status("ACTIVE").build();
        counselorA = Counselor.builder().id(20L).email("counselora@test.local").fullName("Counselor A").status("ACTIVE").build();
        counselorB = Counselor.builder().id(21L).email("counselorb@test.local").fullName("Counselor B").status("ACTIVE").build();
        parentA = Parent.builder().id(30L).email("parenta@test.local").fullName("Parent A").childName("Student B").status("ACTIVE").build();
        parentB = Parent.builder().id(31L).email("parentb@test.local").fullName("Parent B").status("ACTIVE").build();
        studentA = Student.builder()
                .id(100L).studentId("STU-100").email("studenta@test.local").fullName("Student A")
                .className("10").section("A").status("ACTIVE")
                .classTeacher(teacherA).counselor(counselorA).parent(parentA)
                .build();
        studentB = Student.builder()
                .id(101L).studentId("STU-101").email("studentb@test.local").fullName("Student B")
                .className("10").section("B").status("ACTIVE")
                .classTeacher(teacherB).counselor(counselorB).parent(parentB)
                .build();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(String email, String role) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        email, null, List.of(new SimpleGrantedAuthority("ROLE_" + role))
                )
        );
    }

    // ── Student ownership ────────────────────────────────────────────────

    @Test
    void studentA_cannotAccessStudentB_recordOrMarksOrProfile() {
        authenticateAs("studenta@test.local", "STUDENT");
        when(studentRepository.findByEmail("studenta@test.local")).thenReturn(Optional.of(studentA));
        when(studentRepository.findById(101L)).thenReturn(Optional.of(studentB));

        assertThrows(AccessDeniedException.class, () -> studentService.getStudentById(101L));
        assertThrows(AccessDeniedException.class, () -> studentService.getStudentMarks(101L));
        assertThrows(AccessDeniedException.class, () -> studentService.getStudentAttendanceSummary(101L));
        assertThrows(AccessDeniedException.class, () -> profileService.getProfile(101L));
    }

    @Test
    void studentA_canAccessAndUpdateOwnContactFields_butNotAdminFields() {
        authenticateAs("studenta@test.local", "STUDENT");
        when(studentRepository.findByEmail("studenta@test.local")).thenReturn(Optional.of(studentA));
        when(studentRepository.findById(100L)).thenReturn(Optional.of(studentA));
        when(studentRepository.save(any(Student.class))).thenAnswer(inv -> inv.getArgument(0));
        when(studentMapper.toDTO(any(Student.class))).thenReturn(StudentDTO.builder().id(100L).fullName("Student A").build());

        StudentDTO allowed = StudentDTO.builder()
                .fullName("Student A")
                .phoneNumber("9999990000")
                .address("New Address")
                .className("10")
                .section("A")
                .status("ACTIVE")
                .email("studenta@test.local")
                .build();
        assertNotNull(studentService.updateStudent(100L, allowed));

        // Attempt to tamper with admin/assignment fields
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().classTeacherId(11L).build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().counselorId(21L).build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().parentId(31L).build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().status("SUSPENDED").build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().className("12").build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().email("studentb@test.local").build()));
    }

    @Test
    void findStudentByIdentifier_unknownValue_throwsNotFoundWithoutFirstStudentFallback() {
        authenticateAs("admin@test.local", "ADMIN");
        when(studentRepository.findByEmail("missing@test.local")).thenReturn(Optional.empty());
        when(studentRepository.findByStudentId("missing@test.local")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> studentService.findStudentByIdentifier("missing@test.local"));
        verify(studentRepository, never()).findAll();
    }

    @Test
    void createStudent_doesNotAutoCreateUserWithPlaceholderPasswordOrArbitraryRole() {
        authenticateAs("admin@test.local", "ADMIN");
        when(studentMapper.toEntity(any(StudentDTO.class))).thenReturn(Student.builder().fullName("New Stu").build());
        when(studentRepository.save(any(Student.class))).thenAnswer(inv -> inv.getArgument(0));
        when(studentMapper.toDTO(any(Student.class))).thenReturn(new StudentDTO());

        studentService.createStudent(StudentDTO.builder().fullName("New Stu").build());

        verify(userRepository, never()).save(any(User.class));
        verify(userRepository, never()).findAll();
    }

    // ── Parent-child ownership ───────────────────────────────────────────

    @Test
    void parentA_cannotAccessParentBChild_evenWhenChildNameMatches() {
        authenticateAs("parenta@test.local", "PARENT");
        when(parentRepository.findByEmail("parenta@test.local")).thenReturn(Optional.of(parentA));
        when(parentRepository.findById(30L)).thenReturn(Optional.of(parentA));
        when(parentRepository.findById(31L)).thenReturn(Optional.of(parentB));
        when(studentRepository.findById(101L)).thenReturn(Optional.of(studentB));

        // Spoofed parentId -> 403
        assertThrows(AccessDeniedException.class, () -> parentService.validateParentChildRelationship(31L, 101L));
        assertThrows(AccessDeniedException.class, () -> parentService.getParentById(31L));

        // Own parentId, but studentB is NOT FK-linked (only parentA.childName matches "Student B"!) -> 403
        AccessDeniedException ex = assertThrows(
                AccessDeniedException.class,
                () -> parentService.validateParentChildRelationship(30L, 101L)
        );
        assertEquals("Access denied", ex.getMessage());
    }

    @Test
    void parentA_canAccessLinkedChild_andCannotChangeChildName() {
        authenticateAs("parenta@test.local", "PARENT");
        when(parentRepository.findByEmail("parenta@test.local")).thenReturn(Optional.of(parentA));
        when(parentRepository.findById(30L)).thenReturn(Optional.of(parentA));
        when(studentRepository.findById(100L)).thenReturn(Optional.of(studentA));

        assertDoesNotThrow(() -> parentService.validateParentChildRelationship(30L, 100L));
        when(parentRepository.save(any(Parent.class))).thenAnswer(inv -> inv.getArgument(0));
        // Echoing unchanged childName/status is allowed for profile saves
        assertDoesNotThrow(
                () -> parentService.updateParent(30L, ParentDTO.builder().childName("Student B ").status("ACTIVE").build()));
        // Modifying childName or status is forbidden for non-admin parents
        assertThrows(AccessDeniedException.class,
                () -> parentService.updateParent(30L, ParentDTO.builder().childName("Someone Else").build()));
        assertThrows(AccessDeniedException.class,
                () -> parentService.updateParent(30L, ParentDTO.builder().status("INACTIVE").build()));
    }

    @Test
    void findParentByIdentifier_doesNotAutoCreateRecordOnGet() {
        authenticateAs("parenta@test.local", "PARENT");
        when(parentRepository.findByEmail("ghost@test.local")).thenReturn(Optional.empty());
        when(parentRepository.findByParentId("ghost@test.local")).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> parentService.findParentByIdentifier("ghost@test.local"));
        verify(parentRepository, never()).save(any(Parent.class));
    }

    // ── Teacher & counselor ownership ────────────────────────────────────

    @Test
    void teacherA_cannotAccessTeacherB_orUnassignedStudent() {
        authenticateAs("teachera@test.local", "TEACHER");
        when(teacherRepository.findByEmail("teachera@test.local")).thenReturn(Optional.of(teacherA));
        when(teacherRepository.findById(11L)).thenReturn(Optional.of(teacherB));
        when(studentRepository.findById(101L)).thenReturn(Optional.of(studentB));

        assertThrows(AccessDeniedException.class, () -> teacherService.getTeacherById(11L));
        assertThrows(AccessDeniedException.class, () -> teacherService.getTeacherReport(11L));
        assertThrows(AccessDeniedException.class, () -> studentService.getStudentById(101L));
        assertThrows(AccessDeniedException.class, () -> studentService.updateStudent(101L, StudentDTO.builder().phoneNumber("1").build()));
        assertThrows(AccessDeniedException.class, () -> profileService.saveProfile(101L, new com.edupath.edupathservice.dto.StudentAcademicProfileDTO()));
    }

    @Test
    void createTeacher_doesNotAutoCreateUserWithPlaceholderPasswordOrArbitraryRole() {
        authenticateAs("admin@test.local", "ADMIN");
        when(teacherRepository.save(any(Teacher.class))).thenAnswer(inv -> inv.getArgument(0));

        teacherService.createTeacher(TeacherDTO.builder().fullName("New T").email("newt@test.local").build());

        verify(userRepository, never()).save(any(User.class));
        verify(userRepository, never()).findAll();
    }

    @Test
    void counselorA_cannotAccessCounselorB_orCounselorBSession_orUnassignedStudent() {
        authenticateAs("counselora@test.local", "COUNSELOR");
        when(counselorRepository.findByEmail("counselora@test.local")).thenReturn(Optional.of(counselorA));
        when(counselorRepository.findById(21L)).thenReturn(Optional.of(counselorB));
        when(studentRepository.findById(101L)).thenReturn(Optional.of(studentB));

        CounselingSession sessionB = CounselingSession.builder().id(500L).counselor(counselorB).student(studentB).build();
        when(counselingSessionRepository.findById(500L)).thenReturn(Optional.of(sessionB));

        assertThrows(AccessDeniedException.class, () -> counselorService.getCounselorById(21L));
        assertThrows(AccessDeniedException.class, () -> counselorService.getCounselorReport(21L));
        assertThrows(AccessDeniedException.class, () -> studentService.getStudentById(101L));
        assertThrows(AccessDeniedException.class, () -> counselingSessionService.getSessionById(500L));
        assertThrows(AccessDeniedException.class, () -> counselingSessionService.updateSession(500L, new CounselingSessionDTO()));
        assertThrows(AccessDeniedException.class, () -> counselingSessionService.deleteSession(500L));
    }

    // ── Notifications ────────────────────────────────────────────────────

    @Test
    void notifications_preventCrossUserAccess_ignoreSpoofedRole_andResolveCurrentUserFromJwt() {
        User userA = User.builder().id(5L).email("studenta@test.local").build();
        Notification privateA = Notification.builder().id(1L).userId(5L).targetRole("STUDENT").title("Mine").build();
        Notification privateB = Notification.builder().id(2L).userId(6L).targetRole("STUDENT").title("Other").build();
        Notification adminOnly = Notification.builder().id(3L).userId(null).targetRole("ADMIN").title("Audit").build();
        Notification studentBroadcast = Notification.builder().id(4L).userId(null).targetRole("STUDENT").title("Notice").build();

        authenticateAs("studenta@test.local", "STUDENT");
        when(userRepository.findByEmail("studenta@test.local")).thenReturn(Optional.of(userA));
        when(notificationRepository.findAll()).thenReturn(List.of(privateA, privateB, adminOnly, studentBroadcast));

        // Cannot read user 6's notifications
        assertThrows(AccessDeniedException.class, () -> notificationService.getNotificationsForUser(6L, "STUDENT"));

        // Passing spoofed role=ADMIN for own userId is ignored (cannot see adminOnly!)
        List<NotificationDTO> ownWithSpoof = notificationService.getNotificationsForUser(5L, "ADMIN");
        assertEquals(List.of(1L, 4L), ownWithSpoof.stream().map(NotificationDTO::getId).toList());

        // /me resolves strictly from JWT email -> MySQL userId + JWT role
        List<NotificationDTO> mine = notificationService.getNotificationsForCurrentUser();
        assertEquals(List.of(1L, 4L), mine.stream().map(NotificationDTO::getId).toList());

        // Never auto-seeds
        verify(notificationRepository, never()).save(any(Notification.class));
    }

    @Test
    void notifications_meWithoutMatchingMySqlUser_returnsOnlyRoleBroadcastsNotPrivateNotices() {
        Notification privateA = Notification.builder().id(1L).userId(5L).targetRole("STUDENT").title("Private").build();
        Notification studentBroadcast = Notification.builder().id(4L).userId(null).targetRole("STUDENT").title("Public").build();

        authenticateAs("unlinked@test.local", "STUDENT");
        when(userRepository.findByEmail("unlinked@test.local")).thenReturn(Optional.empty());
        when(notificationRepository.findAll()).thenReturn(List.of(privateA, studentBroadcast));

        List<NotificationDTO> mine = notificationService.getNotificationsForCurrentUser();
        assertEquals(List.of(4L), mine.stream().map(NotificationDTO::getId).toList());
    }

    // ── Auto-seeding & findFirst() removal ───────────────────────────────

    @Test
    void getEndpoints_neverAutoSeedAttendanceMarksOrSessions() {
        authenticateAs("admin@test.local", "ADMIN");
        when(attendanceRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(marksRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(counselingSessionRepository.findAll()).thenReturn(List.of());
        when(notificationRepository.findAll()).thenReturn(List.of());

        assertTrue(attendanceService.getAllAttendance().isEmpty());
        assertTrue(marksService.getAllMarks().isEmpty());
        assertTrue(counselingSessionService.getAllSessions().isEmpty());
        assertTrue(notificationService.getAllNotifications().isEmpty());

        verify(attendanceRepository, never()).saveAll(any());
        verify(marksRepository, never()).saveAll(any());
        verify(counselingSessionRepository, never()).save(any());
        verify(notificationRepository, never()).save(any());
    }

    @Test
    void attendanceMark_requiresNameAndDoesNotBindToFirstStudent() {
        authenticateAs("admin@test.local", "ADMIN");
        assertThrows(IllegalArgumentException.class, () -> attendanceService.markAttendance(new AttendanceDTO()));

        when(studentRepository.findAll()).thenReturn(List.of(studentA, studentB));
        when(attendanceRepository.save(any(Attendance.class))).thenAnswer(inv -> inv.getArgument(0));

        attendanceService.markAttendance(AttendanceDTO.builder().studentName("Student B").status("Present").build());

        ArgumentCaptor<Attendance> captor = ArgumentCaptor.forClass(Attendance.class);
        verify(attendanceRepository).save(captor.capture());
        assertEquals(101L, captor.getValue().getStudentId());
    }

    @Test
    void admin_retainsAuthorizedAccessToStudentsParentsTeachersAndCounselors() {
        authenticateAs("admin@test.local", "ADMIN");
        when(studentRepository.findById(101L)).thenReturn(Optional.of(studentB));
        when(parentRepository.findById(31L)).thenReturn(Optional.of(parentB));
        when(teacherRepository.findById(11L)).thenReturn(Optional.of(teacherB));
        when(counselorRepository.findById(21L)).thenReturn(Optional.of(counselorB));
        when(studentMapper.toDTO(studentB)).thenReturn(StudentDTO.builder().id(101L).build());

        assertEquals(101L, studentService.getStudentById(101L).getId());
        assertEquals(31L, parentService.getParentById(31L).getId());
        assertEquals(11L, teacherService.getTeacherById(11L).getId());
        assertEquals(21L, counselorService.getCounselorById(21L).getId());
    }

    // ── Step 3C.1 regression tests ───────────────────────────────────────

    @Test
    void teacher_cannotModifyAssignedStudentProtectedIdentityOrAcademicFields() {
        authenticateAs("teachera@test.local", "TEACHER");
        when(teacherRepository.findByEmail("teachera@test.local")).thenReturn(Optional.of(teacherA));
        when(studentRepository.findById(100L)).thenReturn(Optional.of(studentA));

        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().email("hijack@test.local").build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().fullName("Renamed Student").build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().className("12").build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().section("Z").build()));
        assertThrows(AccessDeniedException.class,
                () -> studentService.updateStudent(100L, StudentDTO.builder().academicYear("2030").build()));

        // Echoing unchanged values while updating allowed contact info succeeds
        when(studentRepository.save(any(Student.class))).thenAnswer(inv -> inv.getArgument(0));
        when(studentMapper.toDTO(any(Student.class))).thenReturn(StudentDTO.builder().id(100L).build());
        assertDoesNotThrow(() -> studentService.updateStudent(100L, StudentDTO.builder()
                .fullName("Student A")
                .email("studenta@test.local")
                .className("10")
                .section("A")
                .status("ACTIVE")
                .phoneNumber("9000000001")
                .build()));

        // Admin retains permission to update identity & academic fields
        authenticateAs("admin@test.local", "ADMIN");
        assertDoesNotThrow(() -> studentService.updateStudent(100L, StudentDTO.builder()
                .email("updated@test.local")
                .fullName("Student A Updated")
                .className("11")
                .section("B")
                .academicYear("2026-2027")
                .build()));
    }

    @Test
    void teacherA_cannotRetargetOwnAttendanceRecordToStudentB_andAdminCanRetargetConsistently() {
        Attendance existing = Attendance.builder()
                .id(700L).studentId(100L).teacherId(10L).studentName("Student A").status("Present").build();
        when(attendanceRepository.findById(700L)).thenReturn(Optional.of(existing));
        when(studentRepository.findAll()).thenReturn(List.of(studentA, studentB));

        // Teacher A attempting to retarget Student A's row to Student B -> 403
        authenticateAs("teachera@test.local", "TEACHER");
        when(teacherRepository.findByEmail("teachera@test.local")).thenReturn(Optional.of(teacherA));
        assertThrows(AccessDeniedException.class,
                () -> attendanceService.updateAttendance(700L, AttendanceDTO.builder().studentName("Student B").status("Absent").build()));
        assertEquals(100L, existing.getStudentId());
        assertEquals("Student A", existing.getStudentName());

        // Admin retargeting to Student B updates both studentId and studentName together
        authenticateAs("admin@test.local", "ADMIN");
        when(attendanceRepository.save(any(Attendance.class))).thenAnswer(inv -> inv.getArgument(0));
        attendanceService.updateAttendance(700L, AttendanceDTO.builder().studentName("Student B").status("Absent").build());
        assertEquals(101L, existing.getStudentId());
        assertEquals("Student B", existing.getStudentName());
    }

    @Test
    void counselorA_cannotCreateUnmatchedSession_orRetargetExistingSessionToStudentB() {
        authenticateAs("counselora@test.local", "COUNSELOR");
        when(counselorRepository.findByEmail("counselora@test.local")).thenReturn(Optional.of(counselorA));
        when(studentRepository.findAll()).thenReturn(List.of(studentA, studentB));

        // Unmatched student name -> 400
        assertThrows(IllegalArgumentException.class,
                () -> counselingSessionService.createSession(CounselingSessionDTO.builder().studentName("Ghost Student").build()));

        // Existing session owned by Counselor A for Student A cannot be retargeted to Student B -> 403
        CounselingSession sessionA = CounselingSession.builder()
                .id(800L).counselor(counselorA).student(studentA).studentName("Student A").build();
        when(counselingSessionRepository.findById(800L)).thenReturn(Optional.of(sessionA));

        assertThrows(AccessDeniedException.class,
                () -> counselingSessionService.updateSession(800L, CounselingSessionDTO.builder().studentName("Student B").build()));
        assertEquals(100L, sessionA.getStudent().getId());
        assertEquals("Student A", sessionA.getStudentName());
    }

    @Test
    void duplicateStudentNames_areRejectedSafelyAcrossWritesAndReads() {
        Student dup1 = Student.builder().id(200L).fullName("Same Name").classTeacher(teacherA).counselor(counselorA).build();
        Student dup2 = Student.builder().id(201L).fullName("Same Name").classTeacher(teacherB).counselor(counselorB).build();
        when(studentRepository.findAll()).thenReturn(List.of(dup1, dup2));

        // Admin writes still reject ambiguous duplicate names with 409
        authenticateAs("admin@test.local", "ADMIN");
        assertThrows(DuplicateResourceException.class,
                () -> attendanceService.markAttendance(AttendanceDTO.builder().studentName("Same Name").status("Present").build()));
        assertThrows(DuplicateResourceException.class,
                () -> counselingSessionService.createSession(CounselingSessionDTO.builder().studentName("Same Name").build()));
        assertThrows(DuplicateResourceException.class,
                () -> marksService.addMarks(MarksDTO.builder().studentName("Same Name").subject("Math").marks("80").build()));

        // Teacher reads exclude ambiguous duplicate student names so Student B's data never leaks
        authenticateAs("teachera@test.local", "TEACHER");
        when(teacherRepository.findByEmail("teachera@test.local")).thenReturn(Optional.of(teacherA));
        when(studentRepository.findByClassTeacher(teacherA)).thenReturn(List.of(dup1));
        when(marksRepository.findAllByOrderByIdDesc()).thenReturn(List.of(
                Marks.builder().id(1L).studentName("Same Name").subject("Math").marks("50").build()
        ));
        when(attendanceRepository.findAllByOrderByIdDesc()).thenReturn(List.of(
                Attendance.builder().id(1L).studentId(null).teacherId(11L).studentName("Same Name").status("Absent").build()
        ));

        assertTrue(marksService.getAllMarks().isEmpty());
        assertTrue(attendanceService.getAllAttendance().isEmpty());
    }

    @Test
    void counselorReport_neverFallsBackToCounselorNameSessionMatching() {
        authenticateAs("counselora@test.local", "COUNSELOR");
        when(counselorRepository.findByEmail("counselora@test.local")).thenReturn(Optional.of(counselorA));
        when(counselorRepository.findById(20L)).thenReturn(Optional.of(counselorA));
        when(studentRepository.findByCounselor(counselorA)).thenReturn(List.of());
        when(counselingSessionRepository.findByCounselor(counselorA)).thenReturn(List.of());

        var report = counselorService.getCounselorReport(20L);
        assertEquals(0, report.getTotalSessions());
        verify(counselingSessionRepository, never()).findAll();
    }
}
