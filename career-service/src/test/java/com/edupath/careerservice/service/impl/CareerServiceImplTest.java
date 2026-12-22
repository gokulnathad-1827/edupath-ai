package com.edupath.careerservice.service.impl;

import com.edupath.careerservice.entity.Career;
import com.edupath.careerservice.exception.ResourceNotFoundException;
import com.edupath.careerservice.repository.CareerRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CareerServiceImplTest {

    @Test
    void createCareerClearsClientSuppliedIdBeforeSaving() {
        CareerRepository repository = mock(CareerRepository.class);
        CareerServiceImpl service = new CareerServiceImpl(repository);

        Career incoming = new Career("Engineer", "Desc", "Tech", "Java", "BSc", "60k-90k", "High");
        incoming.setId(999L);

        when(repository.save(any(Career.class))).thenAnswer(inv -> {
            Career arg = inv.getArgument(0);
            assertNull(arg.getId());
            Career saved = new Career(arg.getTitle(), arg.getDescription(), arg.getCategory(),
                    arg.getRequiredSkills(), arg.getEducation(), arg.getSalaryRange(), arg.getDemandLevel());
            saved.setId(1L);
            return saved;
        });

        Career result = service.createCareer(incoming);

        ArgumentCaptor<Career> captor = ArgumentCaptor.forClass(Career.class);
        verify(repository).save(captor.capture());
        assertNull(captor.getValue().getId());
        assertEquals(1L, result.getId());
    }

    @Test
    void getCareerByIdThrowsResourceNotFoundExceptionWhenMissing() {
        CareerRepository repository = mock(CareerRepository.class);
        CareerServiceImpl service = new CareerServiceImpl(repository);

        when(repository.findById(404L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.getCareerById(404L));
    }
}
