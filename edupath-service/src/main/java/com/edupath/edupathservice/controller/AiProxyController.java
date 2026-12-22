package com.edupath.edupathservice.controller;

import com.edupath.edupathservice.dto.ai.CareerAssessmentRequestDTO;
import com.edupath.edupathservice.dto.ai.CareerRecommendationResponseDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationRequestDTO;
import com.edupath.edupathservice.dto.ai.DropoutExplanationResponseDTO;
import com.edupath.edupathservice.service.AiProxyService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiProxyController {

    private final AiProxyService aiProxyService;

    @PostMapping("/career-recommendation")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<CareerRecommendationResponseDTO> getCareerRecommendation(
            @Valid @RequestBody CareerAssessmentRequestDTO request
    ) {
        return ResponseEntity.ok(aiProxyService.getCareerRecommendation(request));
    }

    @PostMapping("/dropout-explanation")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<DropoutExplanationResponseDTO> getDropoutExplanation(
            @Valid @RequestBody DropoutExplanationRequestDTO request
    ) {
        return ResponseEntity.ok(aiProxyService.getDropoutExplanation(request));
    }
}
