package com.connectsphere.service;

import com.connectsphere.model.AppCategory;
import com.connectsphere.model.RemoteFileItem;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.SftpATTRS;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.Vector;

@Service
public class SftpFileService {

    private static final long MAX_EDITABLE_BYTES = 5L * 1024 * 1024; // 5 MB
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private static final Set<String> BINARY_EXTENSIONS = Set.of(
            ".jar", ".war", ".zip", ".tar", ".gz", ".tgz", ".bz2", ".xz", ".7z", ".rar",
            ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".bmp", ".pdf",
            ".class", ".so", ".dll", ".exe", ".bin", ".pyc", ".whl", ".mp4", ".mp3"
    );

    private final SshSessionManager sshSessionManager;

    public SftpFileService(SshSessionManager sshSessionManager) {
        this.sshSessionManager = sshSessionManager;
    }

    public Map<String, Object> listDirectory(String serverId, String requestedPath) {
        return sshSessionManager.withSftp(serverId, sftp -> {
            String targetPath = (requestedPath == null || requestedPath.isBlank())
                    ? sftp.pwd()
                    : requestedPath.trim();
            sftp.cd(targetPath);
            String currentPath = sftp.pwd();

            @SuppressWarnings("unchecked")
            Vector<ChannelSftp.LsEntry> entries = sftp.ls(currentPath);
            List<RemoteFileItem> items = new ArrayList<>();

            for (ChannelSftp.LsEntry entry : entries) {
                String filename = entry.getFilename();
                if (".".equals(filename) || "..".equals(filename)) {
                    continue;
                }
                SftpATTRS attrs = entry.getAttrs();
                String fullPath = "/".equals(currentPath)
                        ? "/" + filename
                        : currentPath + "/" + filename;

                boolean isDir = attrs.isDir();
                if (attrs.isLink()) {
                    try {
                        SftpATTRS linkTarget = sftp.stat(fullPath);
                        isDir = linkTarget.isDir();
                    } catch (Exception ignored) {
                    }
                }

                RemoteFileItem item = new RemoteFileItem();
                item.setName(filename);
                item.setPath(fullPath);
                item.setDir(isDir);
                item.setSize(attrs.getSize());
                item.setSizeDisplay(isDir ? "--" : formatSize(attrs.getSize()));
                item.setModifiedTime(TIME_FMT.format(Instant.ofEpochSecond(attrs.getMTime())));
                item.setPermissions(attrs.getPermissionsString());

                String lower = filename.toLowerCase(Locale.ROOT);
                if (!isDir) {
                    if (lower.endsWith(".jar")) {
                        item.setRunnableCategory(AppCategory.JAR);
                    } else if (lower.endsWith(".sh")) {
                        item.setRunnableCategory(AppCategory.SHELL);
                    } else if (lower.endsWith(".py")) {
                        item.setRunnableCategory(AppCategory.PYTHON);
                    }
                    item.setEditable(isEditableFile(lower, attrs.getSize()));
                }
                items.add(item);
            }

            items.sort(Comparator.comparing(RemoteFileItem::isDir).reversed()
                    .thenComparing(i -> i.getName().toLowerCase(Locale.ROOT)));

            Map<String, Object> result = new HashMap<>();
            result.put("currentPath", currentPath);
            result.put("parentPath", computeParentPath(currentPath));
            result.put("items", items);
            return result;
        });
    }

    public String uploadFile(String serverId, String targetDir, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择需要上传的文件");
        }
        String originalName = file.getOriginalFilename();
        if (originalName == null || originalName.isBlank()) {
            throw new IllegalArgumentException("上传文件名无效");
        }
        // Sanitize basename
        String fileName = originalName.replace("\\", "/");
        int slashIdx = fileName.lastIndexOf('/');
        if (slashIdx >= 0) {
            fileName = fileName.substring(slashIdx + 1);
        }
        String finalFileName = fileName;

        return sshSessionManager.withSftp(serverId, sftp -> {
            String dir = (targetDir == null || targetDir.isBlank()) ? sftp.pwd() : targetDir.trim();
            String destPath = "/".equals(dir) ? "/" + finalFileName : dir.replaceAll("/+$", "") + "/" + finalFileName;
            try (InputStream in = file.getInputStream()) {
                sftp.put(in, destPath, ChannelSftp.OVERWRITE);
            }
            return destPath;
        });
    }

    public void streamDownload(String serverId, String remotePath, OutputStream out) {
        if (remotePath == null || remotePath.isBlank()) {
            throw new IllegalArgumentException("下载文件路径不能为空");
        }
        sshSessionManager.withSftp(serverId, sftp -> {
            SftpATTRS attrs = sftp.stat(remotePath);
            if (attrs.isDir()) {
                throw new IllegalArgumentException("暂不支持直接下载整个文件夹，请选择具体文件");
            }
            try (InputStream in = sftp.get(remotePath)) {
                in.transferTo(out);
            }
            return null;
        });
    }

    public String readFileContent(String serverId, String remotePath) {
        if (remotePath == null || remotePath.isBlank()) {
            throw new IllegalArgumentException("文件路径不能为空");
        }
        return sshSessionManager.withSftp(serverId, sftp -> {
            SftpATTRS attrs = sftp.stat(remotePath);
            if (attrs.isDir()) {
                throw new IllegalArgumentException("不能直接作为文本编辑文件夹");
            }
            if (attrs.getSize() > MAX_EDITABLE_BYTES) {
                throw new IllegalArgumentException("文件大小超过 5MB (" + formatSize(attrs.getSize()) + ")，建议下载到本地查看");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = sftp.get(remotePath)) {
                in.transferTo(out);
            }
            return out.toString(StandardCharsets.UTF_8);
        });
    }

    public void saveFileContent(String serverId, String remotePath, String content) {
        if (remotePath == null || remotePath.isBlank()) {
            throw new IllegalArgumentException("文件路径不能为空");
        }
        sshSessionManager.withSftp(serverId, sftp -> {
            Integer existingPerm = null;
            try {
                SftpATTRS attrs = sftp.stat(remotePath);
                existingPerm = attrs.getPermissions() & 07777;
            } catch (Exception ignored) {
                // Creating new file
            }
            byte[] bytes = (content != null ? content : "").getBytes(StandardCharsets.UTF_8);
            try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
                sftp.put(in, remotePath, ChannelSftp.OVERWRITE);
            }
            if (existingPerm != null) {
                try {
                    sftp.chmod(existingPerm, remotePath);
                } catch (Exception ignored) {
                }
            }
            return null;
        });
    }

    public void createDirectory(String serverId, String dirPath) {
        if (dirPath == null || dirPath.isBlank()) {
            throw new IllegalArgumentException("目录路径不能为空");
        }
        sshSessionManager.withSftp(serverId, sftp -> {
            sftp.mkdir(dirPath.trim());
            return null;
        });
    }

    public void deletePath(String serverId, String remotePath) {
        if (remotePath == null || remotePath.isBlank() || "/".equals(remotePath.trim())) {
            throw new IllegalArgumentException("不允许删除根目录或空路径");
        }
        sshSessionManager.withSftp(serverId, sftp -> {
            SftpATTRS attrs = sftp.stat(remotePath.trim());
            if (attrs.isDir()) {
                sftp.rmdir(remotePath.trim());
            } else {
                sftp.rm(remotePath.trim());
            }
            return null;
        });
    }

    private boolean isEditableFile(String lowerName, long size) {
        if (size > MAX_EDITABLE_BYTES) {
            return false;
        }
        for (String ext : BINARY_EXTENSIONS) {
            if (lowerName.endsWith(ext)) {
                return false;
            }
        }
        return true;
    }

    private String computeParentPath(String currentPath) {
        if (currentPath == null || currentPath.isEmpty() || "/".equals(currentPath)) {
            return "/";
        }
        int idx = currentPath.lastIndexOf('/');
        return idx <= 0 ? "/" : currentPath.substring(0, idx);
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.ROOT, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.ROOT, "%.1f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.ROOT, "%.2f GB", gb);
    }
}
