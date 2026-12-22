package com.edupath.careerservice.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CareerRequest {

    @NotBlank(message = "Career title is required")
    @Size(max = 255, message = "Career title must not exceed 255 characters")
    private String title;

    @Size(max = 255, message = "Description must not exceed 255 characters")
    private String description;

    @Size(max = 255, message = "Category must not exceed 255 characters")
    private String category;

    @Size(max = 255, message = "Required skills must not exceed 255 characters")
    private String requiredSkills;

    @Size(max = 255, message = "Education must not exceed 255 characters")
    private String education;

    @Size(max = 255, message = "Salary range must not exceed 255 characters")
    private String salaryRange;

    @Size(max = 255, message = "Demand level must not exceed 255 characters")
    private String demandLevel;

    public CareerRequest() {
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getRequiredSkills() {
        return requiredSkills;
    }

    public void setRequiredSkills(String requiredSkills) {
        this.requiredSkills = requiredSkills;
    }

    public String getEducation() {
        return education;
    }

    public void setEducation(String education) {
        this.education = education;
    }

    public String getSalaryRange() {
        return salaryRange;
    }

    public void setSalaryRange(String salaryRange) {
        this.salaryRange = salaryRange;
    }

    public String getDemandLevel() {
        return demandLevel;
    }

    public void setDemandLevel(String demandLevel) {
        this.demandLevel = demandLevel;
    }
}