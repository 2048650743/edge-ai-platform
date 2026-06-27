package com.fhg.auth.mapper;

import lombok.Data;

/**
 * API 权限映射记录
 */
@Data
public class ApiPermissionMapping {
    private String apiPath;
    private String httpMethod;
    private String permCode;
}
