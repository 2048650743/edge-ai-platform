package com.fhg.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.business.entity.EcgCaseResultEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface EcgCaseResultMapper extends BaseMapper<EcgCaseResultEntity> {

    @Select("SELECT * FROM ecg_case_result WHERE biz_request_id = #{requestId} LIMIT 1")
    EcgCaseResultEntity selectByRequestId(@Param("requestId") String requestId);

    @Select("SELECT * FROM ecg_case_result WHERE biz_request_id = #{requestId} LIMIT 1 FOR UPDATE")
    EcgCaseResultEntity selectByRequestIdForUpdate(@Param("requestId") String requestId);

    @Select("SELECT * FROM ecg_case_result WHERE biz_request_id = #{requestId} AND tenant_id = #{tenantId} LIMIT 1")
    EcgCaseResultEntity selectByRequestIdAndTenant(@Param("requestId") String requestId, @Param("tenantId") String tenantId);

    @Select("SELECT * FROM ecg_case_result WHERE biz_request_id = #{requestId} AND tenant_id = #{tenantId} LIMIT 1 FOR UPDATE")
    EcgCaseResultEntity selectByRequestIdForUpdateAndTenant(@Param("requestId") String requestId, @Param("tenantId") String tenantId);
}
