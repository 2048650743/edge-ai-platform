package com.fhg.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.business.entity.TenantQuotaEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDate;
import java.time.OffsetDateTime;

@Mapper
public interface TenantQuotaMapper extends BaseMapper<TenantQuotaEntity> {

    @Select("SELECT * FROM tenant_quota WHERE tenant_id = #{tenantId} LIMIT 1")
    TenantQuotaEntity selectByTenantId(@Param("tenantId") String tenantId);

    /**
     * 原子扣减配额（CAS）：读-判-写合并为单条条件 UPDATE。
     * 跨天时自动重置 used_today 为本次扣减量；额度不足时条件不满足，影响行数为 0。
     */
    @Update("UPDATE tenant_quota SET "
            + "used_today = CASE WHEN usage_date = #{today} THEN used_today + #{cost} ELSE #{cost} END, "
            + "usage_date = #{today}, updated_at = #{now} "
            + "WHERE tenant_id = #{tenantId} "
            + "AND daily_limit >= CASE WHEN usage_date = #{today} THEN used_today + #{cost} ELSE #{cost} END")
    int tryConsumeQuota(@Param("tenantId") String tenantId,
                        @Param("cost") int cost,
                        @Param("today") LocalDate today,
                        @Param("now") OffsetDateTime now);
}
