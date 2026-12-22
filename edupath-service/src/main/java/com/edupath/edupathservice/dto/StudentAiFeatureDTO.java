package com.edupath.edupathservice.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class StudentAiFeatureDTO {

    @NotNull(message = "Age is required")
    @Min(value = 5, message = "Age must be at least 5")
    @Max(value = 100, message = "Age must not exceed 100")
    private Integer age;

    @NotBlank(message = "Gender is required")
    @Size(max = 50, message = "Gender must not exceed 50 characters")
    private String gender;

    @NotNull(message = "Grade is required")
    @Min(value = 1, message = "Grade must be at least 1")
    @Max(value = 20, message = "Grade must not exceed 20")
    private Integer grade;

    @JsonProperty("attendance_percentage")
    @NotNull(message = "Attendance percentage is required")
    @DecimalMin(value = "0.0", message = "Attendance percentage must be at least 0")
    @DecimalMax(value = "100.0", message = "Attendance percentage must not exceed 100")
    private Double attendancePercentage;

    @JsonProperty("previous_percentage")
    @NotNull(message = "Previous percentage is required")
    @DecimalMin(value = "0.0", message = "Previous percentage must be at least 0")
    @DecimalMax(value = "100.0", message = "Previous percentage must not exceed 100")
    private Double previousPercentage;

    @JsonProperty("current_percentage")
    @NotNull(message = "Current percentage is required")
    @DecimalMin(value = "0.0", message = "Current percentage must be at least 0")
    @DecimalMax(value = "100.0", message = "Current percentage must not exceed 100")
    private Double currentPercentage;

    @JsonProperty("mathematics_score")
    @NotNull(message = "Mathematics score is required")
    @DecimalMin(value = "0.0", message = "Mathematics score must be at least 0")
    @DecimalMax(value = "100.0", message = "Mathematics score must not exceed 100")
    private Double mathematicsScore;

    @JsonProperty("science_score")
    @NotNull(message = "Science score is required")
    @DecimalMin(value = "0.0", message = "Science score must be at least 0")
    @DecimalMax(value = "100.0", message = "Science score must not exceed 100")
    private Double scienceScore;

    @JsonProperty("english_score")
    @NotNull(message = "English score is required")
    @DecimalMin(value = "0.0", message = "English score must be at least 0")
    @DecimalMax(value = "100.0", message = "English score must not exceed 100")
    private Double englishScore;

    @JsonProperty("computer_score")
    @NotNull(message = "Computer score is required")
    @DecimalMin(value = "0.0", message = "Computer score must be at least 0")
    @DecimalMax(value = "100.0", message = "Computer score must not exceed 100")
    private Double computerScore;

    @JsonProperty("assignment_completion_rate")
    @NotNull(message = "Assignment completion rate is required")
    @DecimalMin(value = "0.0", message = "Assignment completion rate must be at least 0")
    @DecimalMax(value = "100.0", message = "Assignment completion rate must not exceed 100")
    private Double assignmentCompletionRate;

    @JsonProperty("study_hours_per_day")
    @NotNull(message = "Study hours per day is required")
    @DecimalMin(value = "0.0", message = "Study hours per day must be at least 0")
    @DecimalMax(value = "24.0", message = "Study hours per day must not exceed 24")
    private Double studyHoursPerDay;

    @JsonProperty("behavior_score")
    @NotNull(message = "Behavior score is required")
    @DecimalMin(value = "0.0", message = "Behavior score must be at least 0")
    @DecimalMax(value = "100.0", message = "Behavior score must not exceed 100")
    private Double behaviorScore;

    @JsonProperty("parental_support")
    @NotBlank(message = "Parental support is required")
    @Size(max = 50, message = "Parental support must not exceed 50 characters")
    private String parentalSupport;

    @JsonProperty("previous_failures")
    @NotNull(message = "Previous failures is required")
    @Min(value = 0, message = "Previous failures must be at least 0")
    @Max(value = 50, message = "Previous failures must not exceed 50")
    private Integer previousFailures;

    @JsonProperty("academic_trend")
    @NotBlank(message = "Academic trend is required")
    @Size(max = 50, message = "Academic trend must not exceed 50 characters")
    private String academicTrend;
}
