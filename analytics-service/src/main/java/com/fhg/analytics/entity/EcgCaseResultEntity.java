package com.fhg.analytics.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("ecg_case_result")
public class EcgCaseResultEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("biz_request_id")
    private String requestId;

    @TableField("patient_id")
    private String patientId;

    @TableField("device_id")
    private String deviceId;

    @TableField("tenant_id")
    private String tenantId;

    @TableField("sampling_rate")
    private Integer samplingRate;

    @TableField("lead_names")
    private String leadNames;

    @TableField("signal_hash")
    private String signalHash;

    @TableField("predicted_class")
    private String predictedClass;

    @TableField("predicted_label")
    private String predictedLabel;

    @TableField("confidence")
    private Double confidence;

    @TableField("rejected")
    private Boolean rejected;

    @TableField("risk_level")
    private String riskLevel;

    @TableField("final_class")
    private String finalClass;

    @TableField("final_label")
    private String finalLabel;

    @TableField("final_risk_level")
    private String finalRiskLevel;

    @TableField("doctor_comment")
    private String doctorComment;

    @TableField("latency_ms")
    private Integer latencyMs;

    @TableField("model_version")
    private String modelVersion;

    @TableField("source_type")
    private String sourceType;

    @TableField("created_by")
    private String createdBy;

    @TableField("status")
    private String status;

    @TableField("error_message")
    private String errorMessage;

    @Version
    @TableField("version")
    private Integer version;

    @TableField("created_at")
    private OffsetDateTime createdAt;

    @TableField("updated_at")
    private OffsetDateTime updatedAt;
}
