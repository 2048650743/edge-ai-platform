package com.fhg.report.controller;

import com.fhg.report.dto.ExplainResponse;
import com.fhg.report.dto.ReportFile;
import com.fhg.report.dto.SignalResponse;
import com.fhg.report.service.CaseReportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;


@RestController
@RequestMapping("/api/cases")
public class CaseReportController {

    private final CaseReportService caseReportService;

    public CaseReportController(CaseReportService caseReportService) {
        this.caseReportService = caseReportService;
    }

    @GetMapping("/{requestId}/signal")
    public ResponseEntity<SignalResponse> getSignal(@PathVariable String requestId) {
        return caseReportService.getSignal(requestId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{requestId}/explain")
    public ResponseEntity<ExplainResponse> getExplain(@PathVariable String requestId) {
        return caseReportService.getExplain(requestId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{requestId}/report")
    public ResponseEntity<byte[]> getReport(
            @PathVariable String requestId,
            @RequestParam(required = false, defaultValue = "pdf") String format
    ) {
        return caseReportService.generateReport(requestId, format)
                .map(reportFile -> ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_TYPE, reportFile.contentType())
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + reportFile.fileName() + "\"")
                        .body(reportFile.data()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
