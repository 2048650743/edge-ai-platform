package com.fhg.review.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.review.entity.EcgCaseReviewEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface EcgCaseReviewMapper extends BaseMapper<EcgCaseReviewEntity> {

    @Select("SELECT * FROM ecg_case_review WHERE biz_request_id = #{requestId} LIMIT 1")
    EcgCaseReviewEntity selectByRequestId(@Param("requestId") String requestId);

    @Select("SELECT * FROM ecg_case_review WHERE biz_request_id = #{requestId} AND tenant_id = #{tenantId} LIMIT 1")
    EcgCaseReviewEntity selectByRequestIdAndTenant(@Param("requestId") String requestId, @Param("tenantId") String tenantId);

    @Select("<script>" +
            "SELECT biz_request_id FROM ecg_case_review WHERE biz_request_id IN " +
            "<foreach item='id' collection='requestIds' open='(' separator=',' close=')'>" +
            "#{id}" +
            "</foreach>" +
            "</script>")
    List<String> selectReviewedRequestIds(@Param("requestIds") List<String> requestIds);

    @Select("<script>" +
            "SELECT biz_request_id FROM ecg_case_review WHERE tenant_id = #{tenantId} AND biz_request_id IN " +
            "<foreach item='id' collection='requestIds' open='(' separator=',' close=')'>" +
            "#{id}" +
            "</foreach>" +
            "</script>")
    List<String> selectReviewedRequestIdsByTenant(@Param("tenantId") String tenantId, @Param("requestIds") List<String> requestIds);
}
