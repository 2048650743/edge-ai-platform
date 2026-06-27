package com.fhg.report.dto;

public record ReportFile(
        String fileName,
        String contentType,
        byte[] data
) {
}
