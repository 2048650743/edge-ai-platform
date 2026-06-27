package com.fhg.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fhg.business.dto.DiagnosisRecordDTO;
import com.fhg.business.entity.EcgDiagnosisRecordEntity;
import com.fhg.business.mapper.EcgDiagnosisRecordMapper;
import com.fhg.business.service.DiagnosisRecordService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DiagnosisRecordServiceImpl extends ServiceImpl<EcgDiagnosisRecordMapper, EcgDiagnosisRecordEntity> implements DiagnosisRecordService {

    @Override
    public DiagnosisRecordDTO createDiagnosisRecord(DiagnosisRecordDTO dto) {
        EcgDiagnosisRecordEntity entity = new EcgDiagnosisRecordEntity();
        entity.setRequestId(dto.getRequestId());
        entity.setPatientId(dto.getPatientId());
        entity.setDiagnosisStage(dto.getDiagnosisStage() != null ? dto.getDiagnosisStage() : "AI");
        entity.setPredictedClass(dto.getPredictedClass());
        entity.setPredictedLabel(dto.getPredictedLabel());
        entity.setConfidence(dto.getConfidence());
        entity.setRiskLevel(dto.getRiskLevel());
        entity.setRejected(dto.getRejected() != null ? dto.getRejected() : false);
        entity.setDoctorComment(dto.getDoctorComment());
        entity.setRecommendedAction(dto.getRecommendedAction());
        entity.setDoctorName(dto.getDoctorName());
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        entity.setDeleted(false);
        
        save(entity);
        log.info("Created diagnosis record: requestId={}, patientId={}, stage={}", dto.getRequestId(), dto.getPatientId(), entity.getDiagnosisStage());
        
        return entityToDTO(entity);
    }

    @Override
    public List<DiagnosisRecordDTO> getPatientDiagnosisHistory(String patientId) {
        LambdaQueryWrapper<EcgDiagnosisRecordEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(EcgDiagnosisRecordEntity::getPatientId, patientId)
               .eq(EcgDiagnosisRecordEntity::isDeleted, false)
               .orderByDesc(EcgDiagnosisRecordEntity::getCreatedAt);
        
        List<EcgDiagnosisRecordEntity> records = list(wrapper);
        return records.stream()
                .map(this::entityToDTO)
                .collect(Collectors.toList());
    }

    @Override
    public List<DiagnosisRecordDTO> getDiagnosisRecordsByRequestId(String requestId) {
        LambdaQueryWrapper<EcgDiagnosisRecordEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(EcgDiagnosisRecordEntity::getRequestId, requestId)
               .eq(EcgDiagnosisRecordEntity::isDeleted, false)
               .orderByAsc(EcgDiagnosisRecordEntity::getCreatedAt);
        
        List<EcgDiagnosisRecordEntity> records = list(wrapper);
        return records.stream()
                .map(this::entityToDTO)
                .collect(Collectors.toList());
    }

    @Override
    public DiagnosisRecordDTO getLatestDiagnosisRecord(String requestId) {
        LambdaQueryWrapper<EcgDiagnosisRecordEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(EcgDiagnosisRecordEntity::getRequestId, requestId)
               .eq(EcgDiagnosisRecordEntity::isDeleted, false)
               .orderByDesc(EcgDiagnosisRecordEntity::getCreatedAt)
               .last("LIMIT 1");
        
        EcgDiagnosisRecordEntity entity = getOne(wrapper);
        if (entity == null) {
            return null;
        }
        
        return entityToDTO(entity);
    }

    @Override
    public DiagnosisRecordDTO getDiagnosisRecord(String requestId) {
        return getLatestDiagnosisRecord(requestId);
    }

    @Override
    public DiagnosisRecordDTO updateDoctorComment(String requestId, String comment, String recommendedAction) {
        return updateDoctorComment(requestId, comment, recommendedAction, null, null);
    }

    @Override
    public DiagnosisRecordDTO updateDoctorComment(String requestId, String comment, String recommendedAction, String doctorName, String stage) {
        DiagnosisRecordDTO latest = getLatestDiagnosisRecord(requestId);
        if (latest == null) {
            throw new RuntimeException("Diagnosis record not found: " + requestId);
        }
        
        if (comment != null && comment.length() > 5000) {
            log.warn("Doctor comment exceeds 5000 character limit for requestId: {}, length: {}", 
                    requestId, comment.length());
            throw new IllegalArgumentException(
                    "Comment cannot exceed 5000 characters, got: " + comment.length());
        }
        
        DiagnosisRecordDTO newRecord = new DiagnosisRecordDTO();
        newRecord.setRequestId(requestId);
        newRecord.setPatientId(latest.getPatientId());
        newRecord.setDiagnosisStage(stage != null ? stage : "REVIEW");
        newRecord.setPredictedClass(latest.getPredictedClass());
        newRecord.setPredictedLabel(latest.getPredictedLabel());
        newRecord.setConfidence(latest.getConfidence());
        newRecord.setRiskLevel(latest.getRiskLevel());
        newRecord.setRejected(latest.getRejected());
        newRecord.setDoctorComment(comment);
        newRecord.setRecommendedAction(recommendedAction);
        newRecord.setDoctorName(doctorName);
        
        return createDiagnosisRecord(newRecord);
    }

    private DiagnosisRecordDTO entityToDTO(EcgDiagnosisRecordEntity entity) {
        DiagnosisRecordDTO dto = new DiagnosisRecordDTO();
        dto.setRequestId(entity.getRequestId());
        dto.setPatientId(entity.getPatientId());
        dto.setDiagnosisStage(entity.getDiagnosisStage());
        dto.setTimestamp(entity.getCreatedAt());
        dto.setRiskLevel(entity.getRiskLevel());
        dto.setConfidence(entity.getConfidence());
        dto.setPredictedClass(entity.getPredictedClass());
        dto.setPredictedLabel(entity.getPredictedLabel());
        dto.setRejected(entity.getRejected());
        dto.setDoctorComment(entity.getDoctorComment());
        dto.setRecommendedAction(entity.getRecommendedAction());
        dto.setDoctorName(entity.getDoctorName());
        
        return dto;
    }
}
