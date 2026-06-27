package com.fhg.business.service;

import com.fhg.business.dto.PatientInfoDTO;

import java.util.List;

public interface PatientService {
    PatientInfoDTO getOrCreatePatient(String patientId);

    PatientInfoDTO updatePatient(String patientId, PatientInfoDTO dto);

    PatientInfoDTO getPatient(String patientId);

    /** 获取患者真实姓名，查不到返回 patientId 本身 */
    String getPatientName(String patientId);
}
