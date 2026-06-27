package com.fhg.auth.service;

import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

public interface AvatarStorageService {
    String saveAvatar(String username, MultipartFile file);

    Resource loadAvatarAsResource(String filename);
}
