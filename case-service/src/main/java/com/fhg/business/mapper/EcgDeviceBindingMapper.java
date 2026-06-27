package com.fhg.business.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fhg.business.entity.EcgDeviceBindingEntity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface EcgDeviceBindingMapper extends BaseMapper<EcgDeviceBindingEntity> {

    @Select("SELECT * FROM ecg_device_binding WHERE tenant_id = #{tenantId} AND device_id = #{deviceId} LIMIT 1")
    EcgDeviceBindingEntity selectByTenantAndDeviceId(@Param("tenantId") String tenantId, @Param("deviceId") String deviceId);

    @Select("SELECT * FROM ecg_device_binding WHERE tenant_id = #{tenantId} AND patient_id = #{patientId} ORDER BY updated_at DESC")
    List<EcgDeviceBindingEntity> selectByTenantAndPatientId(@Param("tenantId") String tenantId, @Param("patientId") String patientId);
}

