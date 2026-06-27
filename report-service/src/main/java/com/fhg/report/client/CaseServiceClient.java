package com.fhg.report.client;

import com.fhg.report.entity.EcgCaseResultEntity;
import com.fhg.report.entity.EcgCaseSignalEntity;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.Optional;

/**
 * Case Service Feign 客户端
 * 用于调用 case-service 的病例数据查询接口
 */
@FeignClient(name = "case-service", url = "${case.service.url:http://case-service:8081}")
public interface CaseServiceClient {
    
    /**
     * 根据请求ID获取病例结果
     */
    @GetMapping("/api/case/results/{requestId}")
    Optional<EcgCaseResultEntity> getResultByRequestId(@PathVariable String requestId);
    
    /**
     * 根据请求ID获取信号数据
     */
    @GetMapping("/api/case/signals/{requestId}")
    Optional<EcgCaseSignalEntity> getSignalByRequestId(@PathVariable String requestId);
}
