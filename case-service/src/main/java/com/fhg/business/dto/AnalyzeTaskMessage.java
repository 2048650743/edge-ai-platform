package com.fhg.business.dto;

import java.io.Serializable;

public record AnalyzeTaskMessage(
        AnalyzeRequest request
) implements Serializable {
}
