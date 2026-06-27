package com.fhg.report.service;

import com.fhg.report.dto.ExplainResponse;
import com.fhg.report.dto.ReportFile;
import com.fhg.report.dto.SignalResponse;

import java.util.Optional;

public interface CaseReportService {
    Optional<SignalResponse> getSignal(String requestId);

    Optional<ExplainResponse> getExplain(String requestId);

    void generateReportAsync(String requestId, String format);

    Optional<ReportFile> generateReport(String requestId, String format);
}
