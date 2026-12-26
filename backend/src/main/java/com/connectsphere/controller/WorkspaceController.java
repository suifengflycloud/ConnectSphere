package com.connectsphere.controller;

import com.connectsphere.model.ApiResponse;
import com.connectsphere.model.AppCategory;
import com.connectsphere.model.ManagedApp;
import com.connectsphere.model.ManagedAppStatusDto;
import com.connectsphere.model.ServerStatusDto;
import com.connectsphere.service.AppManagerService;
import com.connectsphere.service.ServerStatusService;
import com.connectsphere.service.SftpFileService;
import com.connectsphere.service.VaultService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/servers/{serverId}")
public class WorkspaceController {

    private final VaultService vaultService;
    private final AppManagerService appManagerService;
    private final SftpFileService sftpFileService;
    private final ServerStatusService serverStatusService;

    public WorkspaceController(VaultService vaultService,
                               AppManagerService appManagerService,
                               SftpFileService sftpFileService,
                               ServerStatusService serverStatusService) {
        this.vaultService = vaultService;
        this.appManagerService = appManagerService;
        this.sftpFileService = sftpFileService;
        this.serverStatusService = serverStatusService;
    }

    // ==================== 1. Program & Service Maintenance (6 Categories) ====================

    @GetMapping("/apps")
    public ApiResponse<List<ManagedAppStatusDto>> listApps(
            @PathVariable String serverId,
            @RequestParam(value = "autoDiscover", defaultValue = "true") boolean autoDiscover) {
        return ApiResponse.ok(appManagerService.listAppsWithLiveStatus(serverId, autoDiscover));
    }

    @PostMapping("/apps")
    public ApiResponse<ManagedApp> saveApp(@PathVariable String serverId,
                                           @RequestBody ManagedApp app) {
        ManagedApp saved = vaultService.addOrUpdateManagedApp(serverId, app);
        return ApiResponse.ok("已保存到维护列表", saved);
    }

    @PutMapping("/apps/{appId}")
    public ApiResponse<ManagedApp> updateApp(@PathVariable String serverId,
                                             @PathVariable String appId,
                                             @RequestBody ManagedApp app) {
        app.setId(appId);
        ManagedApp saved = vaultService.addOrUpdateManagedApp(serverId, app);
        return ApiResponse.ok("已更新配置", saved);
    }

    @DeleteMapping("/apps/{appId}")
    public ApiResponse<Void> deleteApp(@PathVariable String serverId,
                                       @PathVariable String appId) {
        vaultService.removeManagedApp(serverId, appId);
        return ApiResponse.ok("已从维护列表移除", null);
    }

    @PostMapping("/apps/discover")
    public ApiResponse<Map<String, Object>> discoverApps(@PathVariable String serverId) {
        int count = appManagerService.discoverRemoteApps(serverId);
        return ApiResponse.ok("自动扫描完成", Map.of(
                "discoveredCount", count,
                "apps", appManagerService.listAppsWithLiveStatus(serverId, false)
        ));
    }

    @PostMapping("/apps/{appId}/start")
    public ApiResponse<Map<String, Object>> startApp(@PathVariable String serverId,
                                                     @PathVariable String appId,
                                                     @RequestBody(required = false) Map<String, String> body) {
        String mode = body != null ? body.get("mode") : "BACKGROUND";
        String args = body != null ? body.get("args") : null;
        Map<String, Object> result = appManagerService.startApp(serverId, appId, mode, args);
        return ApiResponse.ok("启动指令已执行", result);
    }

    @PostMapping("/apps/{appId}/stop")
    public ApiResponse<ManagedAppStatusDto> stopApp(@PathVariable String serverId,
                                                    @PathVariable String appId) {
        return ApiResponse.ok("已停止运行", appManagerService.stopApp(serverId, appId));
    }

    @PostMapping("/apps/{appId}/restart")
    public ApiResponse<ManagedAppStatusDto> restartApp(@PathVariable String serverId,
                                                       @PathVariable String appId) {
        return ApiResponse.ok("已重启完成", appManagerService.restartApp(serverId, appId));
    }

    @GetMapping("/apps/{appId}/logs")
    public ApiResponse<List<String>> getAppLogs(
            @PathVariable String serverId,
            @PathVariable String appId,
            @RequestParam(value = "lines", defaultValue = "250") int lines,
            @RequestParam(value = "keyword", required = false) String keyword) {
        return ApiResponse.ok(appManagerService.getAppLogs(serverId, appId, lines, keyword));
    }

    @PostMapping("/apps/{appId}/logs/clear")
    public ApiResponse<Void> clearAppLogs(@PathVariable String serverId,
                                          @PathVariable String appId) {
        appManagerService.clearAppLogs(serverId, appId);
        return ApiResponse.ok("日志已清空", null);
    }

    // ==================== 2. Remote File Management & Online Editing ====================

    @GetMapping("/files")
    public ApiResponse<Map<String, Object>> listFiles(
            @PathVariable String serverId,
            @RequestParam(value = "path", required = false) String path) {
        return ApiResponse.ok(sftpFileService.listDirectory(serverId, path));
    }

    @PostMapping("/files/upload")
    public ApiResponse<Map<String, Object>> uploadFile(
            @PathVariable String serverId,
            @RequestParam(value = "path", required = false) String path,
            @RequestParam("file") MultipartFile file) {
        String savedPath = sftpFileService.uploadFile(serverId, path, file);
        String lower = savedPath.toLowerCase();
        AppCategory detectedCategory = null;
        if (lower.endsWith(".jar")) {
            detectedCategory = AppCategory.JAR;
        } else if (lower.endsWith(".sh")) {
            detectedCategory = AppCategory.SHELL;
        } else if (lower.endsWith(".py")) {
            detectedCategory = AppCategory.PYTHON;
        }
        return ApiResponse.ok("文件上传成功", Map.of(
                "remotePath", savedPath,
                "runnableCategory", detectedCategory != null ? detectedCategory.name() : ""
        ));
    }

    @GetMapping("/files/download")
    public void downloadFile(@PathVariable String serverId,
                             @RequestParam("path") String path,
                             HttpServletResponse response) throws Exception {
        String filename = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        response.setContentType("application/octet-stream");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + encoded);
        sftpFileService.streamDownload(serverId, path, response.getOutputStream());
        response.flushBuffer();
    }

    @GetMapping("/files/content")
    public ApiResponse<Map<String, String>> readFileContent(@PathVariable String serverId,
                                                            @RequestParam("path") String path) {
        String content = sftpFileService.readFileContent(serverId, path);
        return ApiResponse.ok(Map.of("path", path, "content", content));
    }

    @PutMapping("/files/content")
    public ApiResponse<Void> saveFileContent(@PathVariable String serverId,
                                             @RequestBody Map<String, String> body) {
        String path = body != null ? body.get("path") : null;
        String content = body != null ? body.get("content") : "";
        sftpFileService.saveFileContent(serverId, path, content);
        return ApiResponse.ok("文件修改已保存到远程服务器", null);
    }

    @PostMapping("/files/mkdir")
    public ApiResponse<Void> createDirectory(@PathVariable String serverId,
                                             @RequestBody Map<String, String> body) {
        String path = body != null ? body.get("path") : null;
        sftpFileService.createDirectory(serverId, path);
        return ApiResponse.ok("文件夹创建成功", null);
    }

    @DeleteMapping("/files")
    public ApiResponse<Void> deleteFile(@PathVariable String serverId,
                                        @RequestParam("path") String path) {
        sftpFileService.deletePath(serverId, path);
        return ApiResponse.ok("已删除远程文件", null);
    }

    // ==================== 3. Server Status & Installed Versions ====================

    @GetMapping("/status")
    public ApiResponse<ServerStatusDto> getServerStatus(@PathVariable String serverId) {
        return ApiResponse.ok(serverStatusService.inspectServerStatus(serverId));
    }
}
