package com.fhg.business.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableField;
import lombok.Data;
import java.time.LocalDateTime;
import java.time.LocalDate;

@Data
@TableName("sys_patient")
public class SysPatientEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    
    @TableField("patient_id")
    private String patientId;
    
    @TableField("name")
    private String name;
    
    @TableField("age")
    private Integer age;
    
    @TableField("gender")
    private String gender;
    
    @TableField("department")
    private String department;
    
    @TableField("admit_date")
    private LocalDate admitDate;
    
    @TableField("medical_history")
    private String medicalHistory;
    
    @TableField("current_condition")
    private String currentCondition;
    
    @TableField("allergies")
    private String allergies;
    
    @TableField("remark")
    private String remark;
    
    @TableField("tenant_id")
    private String tenantId;
    
    @TableField("created_at")
    private LocalDateTime createdAt;
    
    @TableField("updated_at")
    private LocalDateTime updatedAt;
    
    @TableField("deleted")
    private boolean deleted;
}
