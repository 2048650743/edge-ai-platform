package com.fhg.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.business.entity.EcgFollowupEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface EcgFollowupMapper extends BaseMapper<EcgFollowupEntity> {

    @Select("SELECT * FROM ecg_follow_up WHERE tenant_id = #{tenantId} AND followup_id = #{followupId} LIMIT 1")
    EcgFollowupEntity selectByTenantAndFollowupId(@Param("tenantId") String tenantId, @Param("followupId") String followupId);

    @Select("SELECT * FROM ecg_follow_up WHERE followup_id = #{followupId} LIMIT 1")
    EcgFollowupEntity selectByFollowupId(@Param("followupId") String followupId);
}
