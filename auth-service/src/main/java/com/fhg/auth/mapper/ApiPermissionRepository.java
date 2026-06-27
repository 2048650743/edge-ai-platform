package com.fhg.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.auth.entity.ApiPermissionEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * API 权限数据访问接口
 * 使用 mybatis-plus 管理，权限管理的单一数据源
 */
@Mapper
public interface ApiPermissionRepository extends BaseMapper<ApiPermissionEntity> {

    /**
     * 根据 API 路径和 HTTP 方法查询所需权限代码
     */
    @Select("SELECT sp.perm_code FROM sys_api_permission sap " +
            "JOIN sys_permission sp ON sap.permission_id = sp.id " +
            "WHERE sap.api_path = #{path} AND sap.http_method = #{method} LIMIT 1")
    String findPermissionByPathAndMethod(
        @Param("path") String path, 
        @Param("method") String method
    );

    /**
     * 查询所有 API 权限配置
     * 用于在代码中进行路径模式匹配
     */
    @Select("SELECT sap.api_path AS apiPath, sap.http_method AS httpMethod, sp.perm_code AS permCode FROM sys_api_permission sap " +
            "JOIN sys_permission sp ON sap.permission_id = sp.id")
    List<ApiPermissionMapping> findAllApiPermissions();

    /**
     * 获取某个角色的所有权限代码
     */
    @Select("SELECT DISTINCT sp.perm_code FROM sys_role sr " +
            "JOIN sys_role_permission srp ON sr.id = srp.role_id " +
            "JOIN sys_permission sp ON srp.permission_id = sp.id " +
            "WHERE sr.role_key = #{roleKey}")
    Collection<String> findPermissionsByRole(@Param("roleKey") String roleKey);
}
