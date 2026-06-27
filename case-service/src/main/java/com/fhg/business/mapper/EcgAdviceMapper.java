package com.fhg.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.business.entity.EcgAdviceEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface EcgAdviceMapper extends BaseMapper<EcgAdviceEntity> {

    @Select("SELECT * FROM ecg_advice WHERE tenant_id = #{tenantId} AND advice_id = #{adviceId} LIMIT 1")
    EcgAdviceEntity selectByTenantAndAdviceId(@Param("tenantId") String tenantId, @Param("adviceId") String adviceId);

    @Select("SELECT * FROM ecg_advice WHERE advice_id = #{adviceId} LIMIT 1")
    EcgAdviceEntity selectByAdviceId(@Param("adviceId") String adviceId);
}
