package com.fhg.business.controller;

import com.fhg.business.dto.DiagnosisRecordDTO;
import com.fhg.business.dto.PatientInfoDTO;
import com.fhg.business.service.DiagnosisRecordService;
import com.fhg.business.service.PatientService;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/patients")
public class PatientController {
    
    private final PatientService patientService;
    private final DiagnosisRecordService diagnosisRecordService;
    
    public PatientController(PatientService patientService, DiagnosisRecordService diagnosisRecordService) {
        this.patientService = patientService;
        this.diagnosisRecordService = diagnosisRecordService;
    }
    
    /**
     * 获取患者信息（如果不存在则创建默认患者）
     */
    @GetMapping("/{patientId}")
    public ResponseEntity<PatientInfoDTO> getPatient(@PathVariable String patientId) {
        log.info("Get patient: {}", patientId);
        PatientInfoDTO patient = patientService.getOrCreatePatient(patientId);
        return ResponseEntity.ok(patient);
    }
    
    /**
     * 更新患者信息
     */
    @PutMapping("/{patientId}")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN')")
    public ResponseEntity<PatientInfoDTO> updatePatient(@PathVariable String patientId, @Valid @RequestBody PatientInfoDTO dto) {
        log.info("Update patient: {}", patientId);
        PatientInfoDTO patient = patientService.updatePatient(patientId, dto);
        return ResponseEntity.ok(patient);
    }
    
    /**
     * 获取患者诊断历史
     */
    @GetMapping("/{patientId}/diagnosis-history")
    public ResponseEntity<List<DiagnosisRecordDTO>> getDiagnosisHistory(@PathVariable String patientId) {
        log.info("Get diagnosis history for patient: {}", patientId);
        List<DiagnosisRecordDTO> history = diagnosisRecordService.getPatientDiagnosisHistory(patientId);
        return ResponseEntity.ok(history);
    }
    
    /**
     * 创建诊断记录
     */
    @PostMapping("/{patientId}/diagnosis")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN')")
    public ResponseEntity<DiagnosisRecordDTO> createDiagnosisRecord(
            @PathVariable String patientId,
            @Valid @RequestBody DiagnosisRecordDTO dto) {
        log.info("Create diagnosis record for patient: {}", patientId);
        DiagnosisRecordDTO record = diagnosisRecordService.createDiagnosisRecord(dto);
        return ResponseEntity.ok(record);
    }
    
    /**
     * 获取单条诊断记录
     */
    @GetMapping("/{patientId}/diagnosis/{requestId}")
    public ResponseEntity<DiagnosisRecordDTO> getDiagnosisRecord(
            @PathVariable String patientId,
            @PathVariable String requestId) {
        log.info("Get diagnosis record: requestId={}, patientId={}", requestId, patientId);
        DiagnosisRecordDTO record = diagnosisRecordService.getDiagnosisRecord(requestId);
        return ResponseEntity.ok(record);
    }
    
    /**
     * 更新医生备注
     */
    @PutMapping("/{patientId}/diagnosis/{requestId}/comment")
    @PreAuthorize("hasAnyRole('DOCTOR','ADMIN')")
    public ResponseEntity<DiagnosisRecordDTO> updateDoctorComment(
            @PathVariable String patientId,
            @PathVariable String requestId,
            @RequestBody Map<String, String> body) {
        log.info("Update doctor comment for requestId: {}, patientId: {}", requestId, patientId);
        String comment = body.get("doctorComment");
        String recommendedAction = body.get("recommendedAction");
        DiagnosisRecordDTO record = diagnosisRecordService.updateDoctorComment(requestId, comment, recommendedAction);
        return ResponseEntity.ok(record);
    }
    
    /**
     * 健康检查
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        Map<String, String> response = new HashMap<>();
        response.put("status", "ok");
        response.put("service", "patient-service");
        return ResponseEntity.ok(response);
    }
}
