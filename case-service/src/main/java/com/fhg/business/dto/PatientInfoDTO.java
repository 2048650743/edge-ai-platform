package com.fhg.business.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.time.LocalDate;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PatientInfoDTO {
    private String patientId;
    private String name;
    private Integer age;
    private String gender;
    private String department;
    
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate admitDate;
    
    private List<String> medicalHistory;
    private String currentCondition;
    private List<String> allergies;
}
