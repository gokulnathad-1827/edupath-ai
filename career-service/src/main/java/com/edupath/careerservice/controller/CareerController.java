package com.edupath.careerservice.controller;

import com.edupath.careerservice.dto.CareerRequest;
import com.edupath.careerservice.entity.Career;
import com.edupath.careerservice.service.CareerService;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/careers")
public class CareerController {

    private final CareerService careerService;

    public CareerController(CareerService careerService) {
        this.careerService = careerService;
    }

    // Create a new career
    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Career> createCareer(
            @Valid @RequestBody CareerRequest request) {

        Career createdCareer = careerService.createCareer(toEntity(request));

        return new ResponseEntity<>(
                createdCareer,
                HttpStatus.CREATED
        );
    }

    // Get all careers
    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<List<Career>> getAllCareers() {

        return ResponseEntity.ok(
                careerService.getAllCareers()
        );
    }

    // Get career by ID
    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<Career> getCareerById(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                careerService.getCareerById(id)
        );
    }

    // Update career
    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Career> updateCareer(
            @PathVariable Long id,
            @Valid @RequestBody CareerRequest request) {

        return ResponseEntity.ok(
                careerService.updateCareer(id, toEntity(request))
        );
    }

    // Delete career
    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<String> deleteCareer(
            @PathVariable Long id) {

        careerService.deleteCareer(id);

        return ResponseEntity.ok(
                "Career deleted successfully"
        );
    }

    private Career toEntity(CareerRequest request) {
        return new Career(
                request.getTitle().trim(),
                request.getDescription(),
                request.getCategory(),
                request.getRequiredSkills(),
                request.getEducation(),
                request.getSalaryRange(),
                request.getDemandLevel()
        );
    }
}