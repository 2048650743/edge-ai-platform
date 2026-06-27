package com.fhg.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.business.entity.TenantQuotaEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface TenantQuotaMapper extends BaseMapper<TenantQuotaEntity> {

    @Select("SELECT * FROM tenant_quota WHERE tenant_id = #{tenantId} LIMIT 1")
    TenantQuotaEntity selectByTenantId(@Param("tenantId") String tenantId);
}
