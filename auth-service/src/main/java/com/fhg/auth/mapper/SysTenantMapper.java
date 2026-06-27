package com.fhg.auth.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.auth.entity.SysTenantEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysTenantMapper extends BaseMapper<SysTenantEntity> {
    @Select("""
            SELECT * FROM sys_tenant
            WHERE enabled = TRUE
            ORDER BY tenant_id
            """)
    List<SysTenantEntity> findEnabled();
}
