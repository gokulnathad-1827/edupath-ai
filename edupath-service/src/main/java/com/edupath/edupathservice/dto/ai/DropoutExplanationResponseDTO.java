package com.edupath.edupathservice.dto.ai;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DropoutExplanationResponseDTO {

    @JsonProperty("dropout_risk")
    private String dropoutRisk;

    private Double confidence;

    private String explanation;

    @JsonProperty("key_factors")
    private List<String> keyFactors;

    private RoleRecommendationsDTO recommendations;

    @JsonProperty("ai_provider")
    private String aiProvider;

    private String model;

    @JsonProperty("ollama_available")
    private Boolean ollamaAvailable;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class RoleRecommendationsDTO {
        private List<String> student;
        private List<String> teacher;
        private List<String> parent;
        private List<String> counselor;
    }
}
