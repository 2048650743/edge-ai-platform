package com.fhg.auth.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_role_permission")
public class SysRolePermissionEntity {
    @TableField("role_id")
    private Long roleId;
    
    @TableField("permission_id")
    private Long permissionId;
    
    @TableField("created_at")
    private LocalDateTime createdAt;
}
