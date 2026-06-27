package com.fhg.auth.dto;

import jakarta.validation.constraints.Size;

public record UpdateProfileRequest(
        @Size(max = 100, message = "真实姓名长度不能超过100")
        String realName,
        
        @Size(max = 500, message = "头像URL长度不能超过500")
        String avatarUrl,
        
        String gender,
        
        Integer age,
        
        @Size(max = 20, message = "手机号长度不能超过20")
        String phone,
        
        @Size(max = 2000, message = "病史长度不能超过2000")
        String medicalHistory
) {
}
