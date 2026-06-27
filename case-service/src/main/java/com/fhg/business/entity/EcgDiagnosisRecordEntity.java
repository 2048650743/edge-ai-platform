package com.fhg.business.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("ecg_diagnosis_record")
public class EcgDiagnosisRecordEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    
    @TableField("biz_request_id")
    private String requestId;           // 诊断请求ID
    
    @TableField("patient_id")
    private String patientId;           // 患者ID
    
    @TableField("diagnosis_stage")
    private String diagnosisStage;      // 诊断阶段: AI, INITIAL, REVIEW
    
    @TableField("predicted_class")
    private String predictedClass;      // 预测类别 (N/S/V等)
    
    @TableField("predicted_label")
    private String predictedLabel;      // 预测标签中文描述
    
    @TableField("confidence")
    private Double confidence;          // 置信度分数
    
    @TableField("risk_level")
    private String riskLevel;           // 风险等级 (HIGH/MEDIUM/LOW)
    
    @TableField("rejected")
    private Boolean rejected;           // 是否被拒绝（信号质量问题）
    
    @TableField("doctor_comment")
    private String doctorComment;       // 医生备注
    
    @TableField("recommended_action")
    private String recommendedAction;   // 推荐操作
    
    @TableField("doctor_name")
    private String doctorName;          // 医生姓名
    
    @TableField("tenant_id")
    private String tenantId;            // 租户ID
    
    @TableField("created_at")
    private LocalDateTime createdAt;    // 创建时间
    
    @TableField("updated_at")
    private LocalDateTime updatedAt;    // 修改时间
    
    @TableField("deleted")
    private boolean deleted;            // 逻辑删除标记
}
