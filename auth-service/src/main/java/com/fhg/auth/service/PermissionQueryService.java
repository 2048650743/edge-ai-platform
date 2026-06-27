package com.fhg.auth.service;

import java.util.List;

public interface PermissionQueryService {
    String getPermissionForApi(String apiPath, String httpMethod);

    List<String> getPermissionsByRole(String roleKey);
}
