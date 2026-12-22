package com.edupath.edupathservice.service;

import com.edupath.edupathservice.dto.ai.CareerAssessmentRequestDTO;
import com.edupath.edupathservice.dto.ai.CareerRecommendationResponseDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationRequestDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationResponseDTO;

public interface AiProxyService {

    CareerRecommendationResponseDTO getCareerRecommendation(CareerAssessmentRequestDTO request);

    DropoutExplanationResponseDTO getDropoutExplanation(DropoutExplanationRequestDTO request);
}
