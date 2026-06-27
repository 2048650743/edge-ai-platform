package com.fhg.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("sys_role")
public class SysRoleEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    
    @TableField("role_key")
    private String roleKey;
    
    @TableField("role_name")
    private String roleName;
    
    @TableField("description")
    private String description;
    
    @TableField("enabled")
    private Boolean enabled;
    
    @TableField("created_at")
    private LocalDateTime createdAt;
    
    @TableField("updated_at")
    private LocalDateTime updatedAt;
    
    @TableField(exist = false)
    private Long userId;
}
