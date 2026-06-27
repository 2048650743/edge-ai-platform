package com.fhg.analytics.dto;

import java.util.List;

public record ModelCompareResponse(
        List<ModelStat> models,
        ModelStat best
) {
}
