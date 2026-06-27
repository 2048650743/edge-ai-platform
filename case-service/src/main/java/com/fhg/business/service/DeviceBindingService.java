package com.fhg.business.service;

import com.fhg.business.dto.DeviceBindRequest;
import com.fhg.business.dto.DeviceBindingResponse;

import java.util.List;
import java.util.Optional;

public interface DeviceBindingService {

    DeviceBindingResponse bindDevice(DeviceBindRequest request);

    Optional<DeviceBindingResponse> findByDeviceId(String deviceId);

    List<DeviceBindingResponse> listByPatientId(String patientId);

    /**
     * 解绑设备
     * @param deviceId 设备ID
     * @param patientId 患者ID（用于验证权限）
     * @return true 解绑成功，false 设备不存在或不属于该患者
     */
    boolean unbindDevice(String deviceId, String patientId);

    /**
     * 根据患者ID查询设备列表（支持分页）
     * @param patientId 患者ID
     * @param page 页码
     * @param size 每页大小
     * @return 设备绑定列表
     */
    List<DeviceBindingResponse> listByPatientIdWithPagination(String patientId, int page, int size);
}

