package com.fhg.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.auth.entity.SysRoleEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysRoleMapper extends BaseMapper<SysRoleEntity> {
    @Select("""
            SELECT r.* FROM sys_role r
            JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.enabled = TRUE
            ORDER BY r.id
            """)
    List<SysRoleEntity> findByUserId(Long userId);

    List<SysRoleEntity> findByUserIds(@Param("userIds") List<Long> userIds);
}
