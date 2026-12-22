package com.edupath.courseservice.service.impl;

import com.edupath.courseservice.entity.Course;
import com.edupath.courseservice.exception.ResourceNotFoundException;
import com.edupath.courseservice.repository.CourseRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CourseServiceImplTest {

    @Test
    void createCourseClearsClientSuppliedIdBeforeSaving() {
        CourseRepository repository = mock(CourseRepository.class);
        CourseServiceImpl service = new CourseServiceImpl(repository);

        Course incoming = new Course("Java", "Desc", "Tech", "6w", "Beginner", "EduPath");
        incoming.setId(999L);

        when(repository.save(any(Course.class))).thenAnswer(inv -> {
            Course arg = inv.getArgument(0);
            assertNull(arg.getId());
            Course saved = new Course(arg.getName(), arg.getDescription(), arg.getCategory(),
                    arg.getDuration(), arg.getLevel(), arg.getProvider());
            saved.setId(1L);
            return saved;
        });

        Course result = service.createCourse(incoming);

        ArgumentCaptor<Course> captor = ArgumentCaptor.forClass(Course.class);
        verify(repository).save(captor.capture());
        assertNull(captor.getValue().getId());
        assertEquals(1L, result.getId());
    }

    @Test
    void getCourseByIdThrowsResourceNotFoundExceptionWhenMissing() {
        CourseRepository repository = mock(CourseRepository.class);
        CourseServiceImpl service = new CourseServiceImpl(repository);

        when(repository.findById(404L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.getCourseById(404L));
    }
}
