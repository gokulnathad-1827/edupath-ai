package com.edupath.edupathservice.dto.ai;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CareerAssessmentRequestDTO {

    @NotNull(message = "Interests list is required")
    @Size(max = 25, message = "Interests must not exceed 25 items")
    private List<@Size(max = 100, message = "Each interest must not exceed 100 characters") String> interests;

    @Size(max = 100, message = "Computer skills must not exceed 100 characters")
    private String computerSkills;

    @Size(max = 100, message = "Mathematics skills must not exceed 100 characters")
    private String mathematicsSkills;

    @Size(max = 100, message = "Communication skills must not exceed 100 characters")
    private String communicationSkills;

    @Size(max = 100, message = "Preferred work style must not exceed 100 characters")
    private String preferredWorkStyle;

    @DecimalMin(value = "0.0", message = "Overall percentage must be at least 0")
    @DecimalMax(value = "100.0", message = "Overall percentage must not exceed 100")
    private Double overallPercentage;

    @Size(max = 200, message = "Career goal must not exceed 200 characters")
    private String careerGoal;

    @Size(max = 500, message = "Extracurricular activities must not exceed 500 characters")
    private String extraCurricularActivities;
}
