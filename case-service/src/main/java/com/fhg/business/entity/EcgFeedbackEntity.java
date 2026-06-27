package com.fhg.business.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("ecg_feedback")
public class EcgFeedbackEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("feedback_id")
    private String feedbackId;

    @TableField("biz_request_id")
    private String requestId;

    @TableField("patient_id")
    private String patientId;

    @TableField("tenant_id")
    private String tenantId;

    @TableField("advice_id")
    private String adviceId;

    @TableField("case_id")
    private String caseId;

    @TableField("status")
    private String status;

    @TableField("reason")
    private String reason;

    @TableField("created_at")
    private OffsetDateTime createdAt;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;

    @TableField("deleted")
    private Boolean deleted;
}
