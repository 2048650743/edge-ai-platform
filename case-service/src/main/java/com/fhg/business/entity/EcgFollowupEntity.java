package com.fhg.business.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("ecg_follow_up")
public class EcgFollowupEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("followup_id")
    private String followupId;

    @TableField("biz_request_id")
    private String requestId;

    @TableField("patient_id")
    private String patientId;

    @TableField("tenant_id")
    private String tenantId;

    @TableField("title")
    private String title;

    @TableField("description")
    private String description;

    @TableField("scheduled_at")
    private OffsetDateTime scheduledAt;

    @TableField("status")
    private String status;

    @TableField("completed_at")
    private OffsetDateTime completedAt;

    @TableField("cancelled_at")
    private OffsetDateTime cancelledAt;

    @TableField("created_at")
    private OffsetDateTime createdAt;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;

    @TableField("deleted")
    private Boolean deleted;
}
