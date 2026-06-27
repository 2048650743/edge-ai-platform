package com.fhg.business.dto;

import java.util.List;

public record ExplainResponse(
        String requestId,
        List<ExplainWindow> windows
) {
}
