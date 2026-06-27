package com.fhg.business.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.OffsetDateTime;

@Data
@TableName("ecg_case_signal")
public class EcgCaseSignalEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("biz_request_id")
    private String requestId;

    @TableField("tenant_id")
    private String tenantId;

    @TableField("sampling_rate")
    private Integer samplingRate;

    @TableField("lead_names")
    private String leadNames;

    @TableField("signal_data")
    private String signalData;

    @TableField("mongo_id")
    private String mongoId;

    @TableField("created_at")
    private OffsetDateTime createdAt;
}
