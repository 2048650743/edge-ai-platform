package com.fhg.business.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Data
@TableName("tenant_quota")
public class TenantQuotaEntity {

    @TableId
    private String tenantId;

    @TableField("daily_limit")
    private Integer dailyLimit;

    @TableField("used_today")
    private Integer usedToday;

    @TableField("usage_date")
    private LocalDate usageDate;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;
}
