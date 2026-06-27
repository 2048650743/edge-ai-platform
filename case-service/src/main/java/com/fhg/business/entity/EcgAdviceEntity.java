package com.fhg.business.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("ecg_advice")
public class EcgAdviceEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("advice_id")
    private String adviceId;

    @TableField("biz_request_id")
    private String requestId;

    @TableField("patient_id")
    private String patientId;

    @TableField("tenant_id")
    private String tenantId;

    @TableField("case_id")
    private String caseId;

    @TableField("advice_type")
    private String adviceType;

    @TableField("priority")
    private String priority;

    @TableField("content")
    private String content;

    @TableField("valid_until")
    private OffsetDateTime validUntil;

    @TableField("status")
    private String status;

    @TableField("acknowledged_at")
    private OffsetDateTime acknowledgedAt;

    @TableField("completed_at")
    private OffsetDateTime completedAt;

    @TableField("created_at")
    private OffsetDateTime createdAt;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;

    @TableField("deleted")
    private Boolean deleted;
}
