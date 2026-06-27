package com.fhg.review.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("ecg_case_review")
public class EcgCaseReviewEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("biz_request_id")
    private String requestId;

    @TableField("tenant_id")
    private String tenantId;

    @TableField("reviewer")
    private String reviewer;

    @TableField("decision")
    private String decision;

    @TableField("notes")
    private String notes;

    @TableField("created_at")
    private OffsetDateTime createdAt;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;

    @Version
    @TableField("version")
    private Long version;
}
