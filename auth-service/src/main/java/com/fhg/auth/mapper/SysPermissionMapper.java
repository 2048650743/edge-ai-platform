package com.fhg.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.auth.entity.SysPermissionEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysPermissionMapper extends BaseMapper<SysPermissionEntity> {
    @Select("""
            SELECT DISTINCT p.* FROM sys_permission p
            JOIN sys_role_permission rp ON rp.permission_id = p.id
            JOIN sys_user_role ur ON ur.role_id = rp.role_id
            JOIN sys_role r ON r.id = ur.role_id
            WHERE ur.user_id = #{userId} AND r.enabled = TRUE
            ORDER BY p.id
            """)
    List<SysPermissionEntity> findByUserId(Long userId);

    @Select("""
            SELECT p.* FROM sys_permission p
            JOIN sys_role_permission rp ON rp.permission_id = p.id
            WHERE rp.role_id = #{roleId}
            ORDER BY p.id
            """)
    List<SysPermissionEntity> findByRoleId(Long roleId);

    List<SysPermissionEntity> findByRoleIds(@Param("roleIds") List<Long> roleIds);
}
