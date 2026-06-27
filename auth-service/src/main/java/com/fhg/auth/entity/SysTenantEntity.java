package com.fhg.auth.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_tenant")
public class SysTenantEntity {
    @TableId
    @TableField("tenant_id")
    private String tenantId;
    
    @TableField("tenant_name")
    private String tenantName;
    
    @TableField("enabled")
    private Boolean enabled;
    
    @TableField("created_at")
    private LocalDateTime createdAt;
    
    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
