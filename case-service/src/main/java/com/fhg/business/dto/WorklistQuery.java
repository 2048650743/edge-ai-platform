package com.fhg.business.dto;

import java.io.Serializable;

/**
 * 任务看板查询参数 DTO
 */
public record WorklistQuery(
        String status,
        String riskLevel,
        int page,
        int size
) implements Serializable {
    
    public WorklistQuery {
        if (page < 0) page = 0;
        if (size < 1 || size > 100) size = 20;
    }
}