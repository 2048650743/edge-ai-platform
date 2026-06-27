package com.fhg.auth.service.impl;

import com.fhg.auth.service.AvatarStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class AvatarStorageServiceImpl implements AvatarStorageService {
    private static final Logger LOGGER = LoggerFactory.getLogger(AvatarStorageServiceImpl.class);
    private static final long MAX_FILE_SIZE = 5 * 1024 * 1024;
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of(".jpg", ".jpeg", ".png", ".webp", ".gif");
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp",
            "image/gif"
    );

    private final Path storageRoot;

    public AvatarStorageServiceImpl(@Value("${app.avatar.storage-dir:uploads/avatars}") String storageDir) {
        this.storageRoot = Path.of(storageDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.storageRoot);
        } catch (IOException ex) {
            throw new IllegalStateException("failed to initialize avatar storage directory", ex);
        }
    }

    @Override
    public String saveAvatar(String username, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            LOGGER.warn("Avatar save attempt with empty file for username: {}", username);
            throw new IllegalArgumentException("头像文件不能为空");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            LOGGER.warn("Avatar file too large for username: {}, size: {} bytes", username, file.getSize());
            throw new IllegalArgumentException("头像文件大小不能超过 5MB");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_CONTENT_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            LOGGER.warn("Unsupported avatar content type for username: {}, contentType: {}", username, contentType);
            throw new IllegalArgumentException("仅支持 JPG/PNG/WEBP/GIF 图片");
        }

        String original = StringUtils.cleanPath(file.getOriginalFilename() == null ? "" : file.getOriginalFilename());
        String ext = extensionOf(original);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            LOGGER.warn("Unsupported avatar extension for username: {}, filename: {}, ext: {}", username, original, ext);
            throw new IllegalArgumentException("头像文件扩展名不支持");
        }

        String safeUser = username == null ? "user" : username.replaceAll("[^a-zA-Z0-9_-]", "_");
        String filename = safeUser + "-" + UUID.randomUUID() + ext;
        Path target = storageRoot.resolve(filename).normalize();
        if (!target.startsWith(storageRoot)) {
            LOGGER.error("Path traversal attempt detected for username: {}, filename: {}", username, filename);
            throw new IllegalArgumentException("非法文件路径");
        }
        try {
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
            LOGGER.info("Avatar saved successfully for username: {}, filename: {}, size: {} bytes", 
                    username, filename, file.getSize());
        } catch (IOException ex) {
            String errorMsg;
            Throwable cause = ex.getCause();
            if (cause != null && cause.getMessage() != null) {
                String causeMsg = cause.getMessage().toLowerCase();
                if (causeMsg.contains("no space") || causeMsg.contains("disk full")) {
                    errorMsg = "磁盘空间不足，无法保存头像文件";
                    LOGGER.error("Disk space full when saving avatar for username: {}", username);
                } else if (causeMsg.contains("permission") || causeMsg.contains("access denied")) {
                    errorMsg = "没有权限保存头像文件";
                    LOGGER.error("Permission denied when saving avatar for username: {}", username);
                } else {
                    errorMsg = "头像文件保存失败: " + ex.getMessage();
                }
            } else {
                errorMsg = "头像文件保存失败: " + ex.getMessage();
            }
            LOGGER.error("Avatar save failed for user: {} at path: {}", username, target, ex);
            throw new IllegalStateException(errorMsg, ex);
        }
        return "/api/auth/avatars/" + filename;
    }

    @Override
    public Resource loadAvatarAsResource(String filename) {
        if (!StringUtils.hasText(filename) || filename.contains("..")) {
            LOGGER.warn("Invalid avatar filename: {}", filename);
            throw new IllegalArgumentException("非法文件名");
        }
        Path file = storageRoot.resolve(filename).normalize();
        if (!file.startsWith(storageRoot) || !Files.exists(file)) {
            LOGGER.warn("Avatar file not found or access denied: {}", filename);
            throw new IllegalArgumentException("头像文件不存在");
        }
        try {
            LOGGER.debug("Loading avatar resource: {}", filename);
            return new UrlResource(file.toUri());
        } catch (MalformedURLException ex) {
            LOGGER.error("Failed to load avatar resource: {}", filename, ex);
            throw new IllegalStateException("头像文件读取失败", ex);
        }
    }

    private String extensionOf(String filename) {
        int idx = filename.lastIndexOf('.');
        if (idx < 0 || idx == filename.length() - 1) {
            return "";
        }
        return filename.substring(idx).toLowerCase(Locale.ROOT);
    }
}
