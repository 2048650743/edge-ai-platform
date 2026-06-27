package com.fhg.business.service.impl;

import com.fhg.business.dto.DeviceBindRequest;
import com.fhg.business.dto.DeviceBindingResponse;
import com.fhg.business.entity.EcgDeviceBindingEntity;
import com.fhg.business.mapper.EcgDeviceBindingMapper;
import com.fhg.business.security.TenantContext;
import com.fhg.business.service.DeviceBindingService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

@Service
public class DeviceBindingServiceImpl implements DeviceBindingService {

    private final EcgDeviceBindingMapper bindingMapper;

    public DeviceBindingServiceImpl(EcgDeviceBindingMapper bindingMapper) {
        this.bindingMapper = bindingMapper;
    }

    @Override
    @Transactional
    public DeviceBindingResponse bindDevice(DeviceBindRequest request) {
        String tenantId = resolveTenantId();
        String normalizedDeviceId = normalize(request.deviceId());
        String normalizedPatientId = normalize(request.patientId());
        String alias = normalizeNullable(request.alias());

        EcgDeviceBindingEntity existing = bindingMapper.selectByTenantAndDeviceId(tenantId, normalizedDeviceId);
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        EcgDeviceBindingEntity entity = existing == null ? new EcgDeviceBindingEntity() : existing;
        entity.setTenantId(tenantId);
        entity.setDeviceId(normalizedDeviceId);
        entity.setPatientId(normalizedPatientId);
        entity.setAlias(alias);
        entity.setUpdatedAt(now);
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }

        if (entity.getId() == null) {
            bindingMapper.insert(entity);
        } else {
            bindingMapper.updateById(entity);
        }

        return map(entity);
    }

    @Override
    public Optional<DeviceBindingResponse> findByDeviceId(String deviceId) {
        String tenantId = resolveTenantId();
        EcgDeviceBindingEntity entity = bindingMapper.selectByTenantAndDeviceId(tenantId, normalize(deviceId));
        return Optional.ofNullable(entity).map(this::map);
    }

    @Override
    public List<DeviceBindingResponse> listByPatientId(String patientId) {
        String tenantId = resolveTenantId();
        return bindingMapper.selectByTenantAndPatientId(tenantId, normalize(patientId))
                .stream()
                .map(this::map)
                .toList();
    }

    @Override
    @Transactional
    public boolean unbindDevice(String deviceId, String patientId) {
        String tenantId = resolveTenantId();
        String normalizedDeviceId = normalize(deviceId);
        String normalizedPatientId = normalize(patientId);

        // 查询设备绑定记录
        EcgDeviceBindingEntity entity = bindingMapper.selectByTenantAndDeviceId(tenantId, normalizedDeviceId);
        if (entity == null) {
            return false; // 设备不存在
        }

        // 验证设备是否属于该患者
        if (!normalizedPatientId.equals(entity.getPatientId())) {
            return false; // 设备不属于该患者，无权解绑
        }

        // 删除绑定记录
        bindingMapper.deleteById(entity.getId());
        return true;
    }

    @Override
    public List<DeviceBindingResponse> listByPatientIdWithPagination(String patientId, int page, int size) {
        String tenantId = resolveTenantId();
        String normalizedPatientId = normalize(patientId);

        if (page < 0) {
            page = 0;
        }
        if (size <= 0 || size > 100) {
            size = 20;
        }

        // 查询所有记录，然后手动分页
        List<EcgDeviceBindingEntity> allRecords = bindingMapper.selectByTenantAndPatientId(tenantId, normalizedPatientId);

        int fromIndex = page * size;
        if (fromIndex >= allRecords.size()) {
            return List.of();
        }

        int toIndex = Math.min(fromIndex + size, allRecords.size());
        return allRecords.subList(fromIndex, toIndex)
                .stream()
                .map(this::map)
                .toList();
    }

    private DeviceBindingResponse map(EcgDeviceBindingEntity entity) {
        return new DeviceBindingResponse(
                entity.getDeviceId(),
                entity.getPatientId(),
                entity.getAlias(),
                entity.getTenantId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    private String resolveTenantId() {
        String tenantId = TenantContext.getTenantId();
        return tenantId == null || tenantId.isBlank() ? "DEFAULT" : tenantId;
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Required value is empty");
        }
        return value.trim();
    }

    private String normalizeNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

