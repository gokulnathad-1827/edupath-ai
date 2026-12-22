package com.edupath.edupathservice.dto.ai;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CareerRecommendationResponseDTO {

    private String summary;
    private List<CareerRecommendationItemDTO> topCareerRecommendations;
    private List<String> recommendedSkillsToLearn;
    private List<LearningRoadmapStepDTO> learningRoadmap;
    private String finalAdvice;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CareerRecommendationItemDTO {
        private String career;
        private Integer matchPercentage;
        private String reason;
        private List<String> requiredSkills;
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class LearningRoadmapStepDTO {
        private Integer step;
        private String title;
        private String description;
    }
}
