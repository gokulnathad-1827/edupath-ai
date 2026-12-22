package com.edupath.edupathservice.dto.ai;

import com.edupath.edupathservice.dto.StudentAiFeatureDTO;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DropoutExplanationRequestDTO {

    @JsonProperty("dropout_risk")
    @NotBlank(message = "Dropout risk is required")
    @Size(max = 50, message = "Dropout risk must not exceed 50 characters")
    private String dropoutRisk;

    @NotNull(message = "Confidence is required")
    @DecimalMin(value = "0.0", message = "Confidence must be at least 0")
    @DecimalMax(value = "100.0", message = "Confidence must not exceed 100")
    private Double confidence;

    @NotNull(message = "Student feature data is required")
    @Valid
    private StudentAiFeatureDTO student;
}
