package com.fhg.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.business.entity.EcgCaseSignalEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface EcgCaseSignalMapper extends BaseMapper<EcgCaseSignalEntity> {

    @Select("SELECT id, biz_request_id AS requestId, tenant_id, sampling_rate, lead_names, mongo_id, created_at FROM ecg_case_signal WHERE biz_request_id = #{requestId} LIMIT 1")
    EcgCaseSignalEntity selectByRequestId(@Param("requestId") String requestId);

    @Select("SELECT id, biz_request_id AS requestId, tenant_id, sampling_rate, lead_names, mongo_id, created_at FROM ecg_case_signal WHERE biz_request_id = #{requestId} AND tenant_id = #{tenantId} LIMIT 1")
    EcgCaseSignalEntity selectByRequestIdAndTenant(@Param("requestId") String requestId, @Param("tenantId") String tenantId);
}
