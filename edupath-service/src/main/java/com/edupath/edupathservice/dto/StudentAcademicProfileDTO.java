package com.edupath.edupathservice.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StudentAcademicProfileDTO {

    private Long id;

    private Long studentId;

    @NotNull(message = "Assignment completion rate is required")
    @DecimalMin(value = "0.0", message = "Assignment completion rate cannot be below 0")
    @DecimalMax(value = "100.0", message = "Assignment completion rate cannot exceed 100")
    private Double assignmentCompletionRate;

    @NotNull(message = "Study hours per day is required")
    @DecimalMin(value = "0.0", message = "Study hours cannot be negative")
    @DecimalMax(value = "24.0", message = "Study hours cannot exceed 24")
    private Double studyHoursPerDay;

    @NotNull(message = "Behavior score is required")
    @DecimalMin(value = "0.0", message = "Behavior score cannot be below 0")
    @DecimalMax(value = "100.0", message = "Behavior score cannot exceed 100")
    private Double behaviorScore;
}
