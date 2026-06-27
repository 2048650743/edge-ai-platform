package com.fhg.business.service;

import com.fhg.business.dto.DiagnosisRecordDTO;

import java.util.List;

public interface DiagnosisRecordService {
    DiagnosisRecordDTO createDiagnosisRecord(DiagnosisRecordDTO dto);

    List<DiagnosisRecordDTO> getPatientDiagnosisHistory(String patientId);

    List<DiagnosisRecordDTO> getDiagnosisRecordsByRequestId(String requestId);

    DiagnosisRecordDTO getLatestDiagnosisRecord(String requestId);

    DiagnosisRecordDTO getDiagnosisRecord(String requestId);

    DiagnosisRecordDTO updateDoctorComment(String requestId, String comment, String recommendedAction);
    
    DiagnosisRecordDTO updateDoctorComment(String requestId, String comment, String recommendedAction, String doctorName, String stage);
}
