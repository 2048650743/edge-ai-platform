package com.fhg.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * API 权限映射实体
 * 定义每个 API 端点所需的权限
 */
@Data
@TableName("sys_api_permission")
public class ApiPermissionEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    
    private String apiPath;      // API 路径，如 /api/cases/history
    private String httpMethod;   // HTTP 方法，如 GET、POST
    private Long permissionId;   // 权限 ID，外键指向 sys_permission
    private String description;  // 描述
    private LocalDateTime createdAt;
}
