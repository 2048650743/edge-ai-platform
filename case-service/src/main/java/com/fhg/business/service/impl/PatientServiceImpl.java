package com.fhg.business.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fhg.business.client.AuthServiceClient;
import com.fhg.business.dto.PatientInfoDTO;
import com.fhg.business.dto.UserInfoResponse;
import com.fhg.business.entity.SysPatientEntity;
import com.fhg.business.mapper.SysPatientMapper;
import com.fhg.business.service.PatientService;
import feign.RetryableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
public class PatientServiceImpl extends ServiceImpl<SysPatientMapper, SysPatientEntity> implements PatientService {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AuthServiceClient authServiceClient;

    public PatientServiceImpl(AuthServiceClient authServiceClient) {
        this.authServiceClient = authServiceClient;
    }

    @Override
    public PatientInfoDTO getOrCreatePatient(String patientId) {
        LambdaQueryWrapper<SysPatientEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysPatientEntity::getPatientId, patientId)
               .eq(SysPatientEntity::isDeleted, false);

        Optional<SysPatientEntity> patient = Optional.ofNullable(getOne(wrapper));

        if (patient.isPresent()) {
            log.debug("Found existing patient: {}", patientId);
            PatientInfoDTO dto = entityToDTO(patient.get());
            // 修正：如果 name == patientId（说明创建时没同步到真实姓名），尝试补齐
            if (patientId.equals(dto.getName())) {
                String realName = fetchPatientNameFromAuth(patientId);
                if (realName != null && !realName.equals(patientId)) {
                    patient.get().setName(realName);
                    updateById(patient.get());
                    dto.setName(realName);
                    log.info("Back-filled real name '{}' for patient: {}", realName, patientId);
                }
            }
            return dto;
        }

        log.info("Patient not found, creating default patient: {}", patientId);
        return createDefaultPatient(patientId);
    }

    /** 从 auth-service 查询患者的真实姓名 */
    private String fetchPatientNameFromAuth(String patientId) {
        try {
            UserInfoResponse user = authServiceClient.getUserByPatientId(patientId);
            if (user != null && user.realName() != null && !user.realName().isBlank()) {
                return user.realName();
            }
        } catch (Exception e) {
            log.warn("Failed to fetch patient name from auth for patientId={}: {}", patientId, e.getMessage());
        }
        return patientId;
    }

    private PatientInfoDTO createDefaultPatient(String patientId) {
        SysPatientEntity entity = new SysPatientEntity();
        entity.setPatientId(patientId);
        // 尝试从 auth-service 获取真实姓名
        String realName = fetchPatientNameFromAuth(patientId);
        entity.setName(realName);
        entity.setAge(0);
        entity.setGender("O");
        entity.setDepartment("心内科");
        entity.setAdmitDate(LocalDate.now());
        entity.setMedicalHistory("[]");
        entity.setCurrentCondition("");
        entity.setAllergies("[]");
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        entity.setDeleted(false);

        save(entity);
        log.info("Created patient: patientId={}, name={}", patientId, realName);

        return entityToDTO(entity);
    }

    @Override
    public PatientInfoDTO updatePatient(String patientId, PatientInfoDTO dto) {
        LambdaQueryWrapper<SysPatientEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysPatientEntity::getPatientId, patientId)
               .eq(SysPatientEntity::isDeleted, false);
        
        SysPatientEntity entity = getOne(wrapper);
        if (entity == null) {
            throw new RuntimeException("Patient not found: " + patientId);
        }
        
        if (dto.getName() != null) entity.setName(dto.getName());
        if (dto.getAge() != null) {
            if (dto.getAge() < 0 || dto.getAge() > 150) {
                log.warn("Invalid age provided for patient {}: {}, rejecting", patientId, dto.getAge());
                throw new IllegalArgumentException("Patient age must be between 0 and 150, got: " + dto.getAge());
            }
            entity.setAge(dto.getAge());
        }
        if (dto.getGender() != null) entity.setGender(dto.getGender());
        if (dto.getDepartment() != null) {
            entity.setDepartment(dto.getDepartment());
        } else if (entity.getDepartment() == null || entity.getDepartment().isBlank()) {
            entity.setDepartment("心内科");
        }
        if (dto.getAdmitDate() != null) entity.setAdmitDate(dto.getAdmitDate());
        if (dto.getMedicalHistory() != null) {
            entity.setMedicalHistory(toJson(dto.getMedicalHistory()));
        }
        if (dto.getCurrentCondition() != null) {
            entity.setCurrentCondition(dto.getCurrentCondition());
        }
        if (dto.getAllergies() != null) {
            entity.setAllergies(toJson(dto.getAllergies()));
        }
        
        entity.setUpdatedAt(LocalDateTime.now());
        updateById(entity);
        
        log.info("Updated patient: patientId={}", patientId);
        return entityToDTO(entity);
    }

    @Override
    public PatientInfoDTO getPatient(String patientId) {
        LambdaQueryWrapper<SysPatientEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysPatientEntity::getPatientId, patientId)
               .eq(SysPatientEntity::isDeleted, false);
        
        SysPatientEntity entity = getOne(wrapper);
        if (entity == null) {
            throw new RuntimeException("Patient not found: " + patientId);
        }

        return entityToDTO(entity);
    }

    @Override
    public String getPatientName(String patientId) {
        LambdaQueryWrapper<SysPatientEntity> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(SysPatientEntity::getPatientId, patientId)
               .eq(SysPatientEntity::isDeleted, false);
        SysPatientEntity entity = getOne(wrapper);
        if (entity != null && entity.getName() != null && !entity.getName().isBlank()
                && !entity.getName().equals(patientId)) {
            return entity.getName();
        }
        // 兜底：从 auth-service 查
        return fetchPatientNameFromAuth(patientId);
    }

    private PatientInfoDTO entityToDTO(SysPatientEntity entity) {
        PatientInfoDTO dto = new PatientInfoDTO();
        dto.setPatientId(entity.getPatientId());
        dto.setName(entity.getName());
        dto.setAge(entity.getAge());
        dto.setGender(entity.getGender());
        dto.setDepartment(entity.getDepartment());
        dto.setAdmitDate(entity.getAdmitDate());
        dto.setCurrentCondition(entity.getCurrentCondition());
        
        dto.setMedicalHistory(fromJson(entity.getMedicalHistory(), new TypeReference<List<String>>() {}));
        dto.setAllergies(fromJson(entity.getAllergies(), new TypeReference<List<String>>() {}));
        
        return dto;
    }
    
    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            log.error("JSON serialization error", e);
            return "[]";
        }
    }
    
    private <T> T fromJson(String json, TypeReference<T> typeReference) {
        if (json == null || json.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, typeReference);
        } catch (Exception e) {
            log.error("JSON deserialization error", e);
            return null;
        }
    }
}
