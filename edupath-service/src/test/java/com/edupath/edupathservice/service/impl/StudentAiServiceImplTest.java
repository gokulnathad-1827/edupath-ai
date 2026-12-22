package com.edupath.edupathservice.service.impl;

import com.edupath.edupathservice.dto.DropoutRiskResponseDTO;
import com.edupath.edupathservice.entity.Marks;
import com.edupath.edupathservice.entity.Student;
import com.edupath.edupathservice.entity.StudentAcademicProfile;
import com.edupath.edupathservice.exception.AiServiceException;
import com.edupath.edupathservice.exception.DuplicateResourceException;
import com.edupath.edupathservice.exception.InsufficientDataException;
import com.edupath.edupathservice.repository.AttendanceRepository;
import com.edupath.edupathservice.repository.CounselorRepository;
import com.edupath.edupathservice.repository.MarksRepository;
import com.edupath.edupathservice.repository.StudentAcademicProfileRepository;
import com.edupath.edupathservice.repository.StudentRepository;
import com.edupath.edupathservice.repository.TeacherRepository;
import com.edupath.edupathservice.security.CurrentUserAccessService;
import com.edupath.edupathservice.service.ParentService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StudentAiServiceImplTest {

    @Mock
    private StudentRepository studentRepository;
    @Mock
    private TeacherRepository teacherRepository;
    @Mock
    private CounselorRepository counselorRepository;
    @Mock
    private AttendanceRepository attendanceRepository;
    @Mock
    private MarksRepository marksRepository;
    @Mock
    private StudentAcademicProfileRepository studentAcademicProfileRepository;
    @Mock
    private ParentService parentService;
    @Mock
    private RestTemplate restTemplate;
    @Mock
    private CurrentUserAccessService accessService;

    private StudentAiServiceImpl studentAiService;

    @BeforeEach
    void setUp() {
        studentAiService = new StudentAiServiceImpl(
                studentRepository,
                teacherRepository,
                counselorRepository,
                attendanceRepository,
                marksRepository,
                studentAcademicProfileRepository,
                parentService,
                restTemplate,
                accessService
        );
        ReflectionTestUtils.setField(
                studentAiService,
                "aiServiceUrl",
                "http://localhost:8084/api/ai/dropout-risk"
        );
        ReflectionTestUtils.setField(
                studentAiService,
                "aiServiceInternalApiKey",
                "test-only-internal-api-key"
        );
    }

    private Student createStudent(Long id, String fullName) {
        return Student.builder()
                .id(id)
                .fullName(fullName)
                .gender("Male")
                .className("Class 10")
                .dateOfBirth(LocalDate.of(2010, 5, 1))
                .build();
    }

    private StudentAcademicProfile createCompleteProfile(Student student) {
        return StudentAcademicProfile.builder()
                .id(student.getId() + 1000)
                .student(student)
                .assignmentCompletionRate(88.0)
                .studyHoursPerDay(3.0)
                .behaviorScore(8.5)
                .build();
    }

    @Test
    void predictStudentDropoutRisk_withCompleteProfile_returnsPrediction() {
        Student student = createStudent(1L, "Student One");
        StudentAcademicProfile profile = createCompleteProfile(student);

        when(studentRepository.findById(1L)).thenReturn(Optional.of(student));
        when(attendanceRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(marksRepository.findAllByOrderByIdDesc()).thenReturn(List.of(
                Marks.builder().studentName("Student One").subject("Mathematics").marks("85").build()
        ));
        when(studentAcademicProfileRepository.findByStudentId(1L)).thenReturn(Optional.of(profile));
        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("dropout_risk", "Low", "confidence", 91.25)));

        DropoutRiskResponseDTO result = studentAiService.predictStudentDropoutRisk(1L);

        assertEquals(1L, result.getStudentId());
        assertEquals("Student One", result.getStudentName());
        assertEquals("SUCCESS", result.getStatus());
        assertEquals("Low", result.getDropoutRisk());
        assertEquals(91.25, result.getConfidence());
        assertNull(result.getMessage());
        assertNotNull(result.getFeatureSummary());
        assertEquals(88.0, result.getFeatureSummary().getAssignmentCompletionRate());

        ArgumentCaptor<HttpEntity<?>> entityCaptor = ArgumentCaptor.forClass(HttpEntity.class);
        verify(restTemplate).postForEntity(
                eq("http://localhost:8084/api/ai/dropout-risk"),
                entityCaptor.capture(),
                eq(Map.class)
        );
        assertEquals("test-only-internal-api-key", entityCaptor.getValue().getHeaders().getFirst("X-Internal-API-Key"));
    }

    @Test
    void predictStudentDropoutRisk_withMissingInternalKey_failsClosedWith503() {
        Student student = createStudent(1L, "Student One");
        StudentAcademicProfile profile = createCompleteProfile(student);

        when(studentRepository.findById(1L)).thenReturn(Optional.of(student));
        when(attendanceRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(marksRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(studentAcademicProfileRepository.findByStudentId(1L)).thenReturn(Optional.of(profile));

        ReflectionTestUtils.setField(studentAiService, "aiServiceInternalApiKey", "   ");

        AiServiceException ex = assertThrows(
                AiServiceException.class,
                () -> studentAiService.predictStudentDropoutRisk(1L)
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
        verifyNoInteractions(restTemplate);
    }

    @Test
    void predictStudentDropoutRisk_withMissingProfile_throwsInsufficientDataException() {
        Student student = createStudent(115L, "Student 115");

        when(studentRepository.findById(115L)).thenReturn(Optional.of(student));
        when(attendanceRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(marksRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(studentAcademicProfileRepository.findByStudentId(115L)).thenReturn(Optional.empty());
        when(studentAcademicProfileRepository.findByStudent(student)).thenReturn(Optional.empty());

        InsufficientDataException ex = assertThrows(
                InsufficientDataException.class,
                () -> studentAiService.predictStudentDropoutRisk(115L)
        );
        assertTrue(ex.getMessage().contains("115"));
        verifyNoInteractions(restTemplate);
    }

    @Test
    void predictAdminAllStudentsDropoutRisk_skipsIncompleteProfilesWithoutAbortingBatch() {
        Student validFirst = createStudent(1L, "Valid First");
        Student missingProfile = createStudent(115L, "Missing Profile");
        Student nullFieldsProfile = createStudent(116L, "Null Fields");
        Student validLast = createStudent(2L, "Valid Last");

        when(studentRepository.findAll()).thenReturn(List.of(validFirst, missingProfile, nullFieldsProfile, validLast));
        when(studentRepository.findById(1L)).thenReturn(Optional.of(validFirst));
        when(studentRepository.findById(115L)).thenReturn(Optional.of(missingProfile));
        when(studentRepository.findById(116L)).thenReturn(Optional.of(nullFieldsProfile));
        when(studentRepository.findById(2L)).thenReturn(Optional.of(validLast));

        when(attendanceRepository.findAllByOrderByIdDesc()).thenReturn(List.of());
        when(marksRepository.findAllByOrderByIdDesc()).thenReturn(List.of());

        when(studentAcademicProfileRepository.findByStudentId(1L))
                .thenReturn(Optional.of(createCompleteProfile(validFirst)));
        when(studentAcademicProfileRepository.findByStudentId(115L)).thenReturn(Optional.empty());
        when(studentAcademicProfileRepository.findByStudent(missingProfile)).thenReturn(Optional.empty());
        when(studentAcademicProfileRepository.findByStudentId(116L))
                .thenReturn(Optional.of(StudentAcademicProfile.builder()
                        .student(nullFieldsProfile)
                        .assignmentCompletionRate(80.0)
                        .studyHoursPerDay(null)
                        .behaviorScore(7.0)
                        .build()));
        when(studentAcademicProfileRepository.findByStudentId(2L))
                .thenReturn(Optional.of(createCompleteProfile(validLast)));

        when(restTemplate.postForEntity(anyString(), any(HttpEntity.class), eq(Map.class)))
                .thenReturn(ResponseEntity.ok(Map.of("dropout_risk", "Low", "confidence", 90.0)))
                .thenReturn(ResponseEntity.ok(Map.of("dropout_risk", "High", "confidence", 84.5)));

        List<DropoutRiskResponseDTO> results = studentAiService.predictAdminAllStudentsDropoutRisk();

        assertEquals(4, results.size());

        // Complete student #1
        assertEquals(1L, results.get(0).getStudentId());
        assertEquals("SUCCESS", results.get(0).getStatus());
        assertEquals("Low", results.get(0).getDropoutRisk());
        assertEquals(90.0, results.get(0).getConfidence());
        assertNotNull(results.get(0).getFeatureSummary());

        // Missing academic profile row (115)
        assertEquals(115L, results.get(1).getStudentId());
        assertEquals("INSUFFICIENT_DATA", results.get(1).getStatus());
        assertEquals("INSUFFICIENT_DATA", results.get(1).getDropoutRisk());
        assertNull(results.get(1).getConfidence());
        assertNull(results.get(1).getFeatureSummary());
        assertNotNull(results.get(1).getMessage());
        assertTrue(results.get(1).getMessage().contains("assignment_completion_rate"));

        // Profile row with null field (116)
        assertEquals(116L, results.get(2).getStudentId());
        assertEquals("INSUFFICIENT_DATA", results.get(2).getStatus());
        assertEquals("INSUFFICIENT_DATA", results.get(2).getDropoutRisk());
        assertNull(results.get(2).getConfidence());
        assertNull(results.get(2).getFeatureSummary());
        assertNotNull(results.get(2).getMessage());

        // Subsequent complete student #2 still processed
        assertEquals(2L, results.get(3).getStudentId());
        assertEquals("SUCCESS", results.get(3).getStatus());
        assertEquals("High", results.get(3).getDropoutRisk());
        assertEquals(84.5, results.get(3).getConfidence());
        assertNotNull(results.get(3).getFeatureSummary());

        verify(restTemplate, times(2)).postForEntity(anyString(), any(HttpEntity.class), eq(Map.class));
    }

    @Test
    void predictStudentDropoutRisk_withDuplicateStudentNames_rejectsWithConflict() {
        Student s1 = createStudent(1L, "Duplicate Name");
        Student s2 = createStudent(2L, "Duplicate Name");

        when(studentRepository.findById(1L)).thenReturn(Optional.of(s1));
        when(studentRepository.findAll()).thenReturn(List.of(s1, s2));

        assertThrows(DuplicateResourceException.class, () -> studentAiService.predictStudentDropoutRisk(1L));
        verifyNoInteractions(restTemplate);
    }
}
