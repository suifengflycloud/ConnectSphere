package com.connectsphere.controller;

import com.connectsphere.model.ApiResponse;
import com.connectsphere.model.SshProfile;
import com.connectsphere.model.SshProfileViewDto;
import com.connectsphere.service.SshSessionManager;
import com.connectsphere.service.VaultService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api")
public class ServerController {

    private final VaultService vaultService;
    private final SshSessionManager sshSessionManager;

    public ServerController(VaultService vaultService, SshSessionManager sshSessionManager) {
        this.vaultService = vaultService;
        this.sshSessionManager = sshSessionManager;
    }

    @GetMapping("/servers")
    public ApiResponse<List<SshProfileViewDto>> listServers() {
        List<SshProfileViewDto> list = vaultService.listServers().stream()
                .map(p -> SshProfileViewDto.from(p, sshSessionManager.isConnected(p.getId())))
                .collect(Collectors.toList());
        return ApiResponse.ok(list);
    }

    @PostMapping("/servers")
    public ApiResponse<SshProfileViewDto> createServer(@RequestBody Map<String, Object> body) {
        SshProfile incoming = mapProfileFromBody(null, body);
        boolean connectNow = Boolean.TRUE.equals(body.get("connectNow"));
        String rawPassword = (String) body.get("password");
        String rawPrivateKey = (String) body.get("privateKey");
        String rawPassphrase = (String) body.get("passphrase");

        SshProfile saved = vaultService.saveServer(incoming);
        if (connectNow) {
            sshSessionManager.connect(saved.getId(), rawPassword, rawPrivateKey, rawPassphrase);
        }
        return ApiResponse.ok("保存成功", SshProfileViewDto.from(saved, sshSessionManager.isConnected(saved.getId())));
    }

    @PutMapping("/servers/{id}")
    public ApiResponse<SshProfileViewDto> updateServer(@PathVariable String id,
                                                       @RequestBody Map<String, Object> body) {
        SshProfile incoming = mapProfileFromBody(id, body);
        boolean reconnect = Boolean.TRUE.equals(body.get("connectNow"));
        String rawPassword = (String) body.get("password");
        String rawPrivateKey = (String) body.get("privateKey");
        String rawPassphrase = (String) body.get("passphrase");

        SshProfile saved = vaultService.saveServer(incoming);
        if (reconnect) {
            sshSessionManager.disconnect(id);
            sshSessionManager.connect(id, rawPassword, rawPrivateKey, rawPassphrase);
        }
        return ApiResponse.ok("更新成功", SshProfileViewDto.from(saved, sshSessionManager.isConnected(saved.getId())));
    }

    @DeleteMapping("/servers/{id}")
    public ApiResponse<Void> deleteServer(@PathVariable String id) {
        sshSessionManager.disconnect(id);
        vaultService.deleteServer(id);
        return ApiResponse.ok("已删除连接配置", null);
    }

    @PostMapping("/servers/{id}/connect")
    public ApiResponse<SshProfileViewDto> connectServer(@PathVariable String id,
                                                        @RequestBody(required = false) Map<String, String> body) {
        String pwd = body != null ? body.get("password") : null;
        String pk = body != null ? body.get("privateKey") : null;
        String pass = body != null ? body.get("passphrase") : null;
        sshSessionManager.connect(id, pwd, pk, pass);
        SshProfile profile = vaultService.getRequiredServer(id);
        return ApiResponse.ok("SSH 连接成功", SshProfileViewDto.from(profile, true));
    }

    @PostMapping("/servers/{id}/disconnect")
    public ApiResponse<SshProfileViewDto> disconnectServer(@PathVariable String id) {
        sshSessionManager.disconnect(id);
        SshProfile profile = vaultService.getRequiredServer(id);
        return ApiResponse.ok("已断开连接", SshProfileViewDto.from(profile, false));
    }

    @PostMapping("/vault/export")
    public ResponseEntity<byte[]> exportVault(@RequestBody Map<String, String> body) {
        String password = body != null ? body.get("password") : null;
        byte[] encryptedBytes = vaultService.exportBackup(password);
        String filename = "connectsphere-backup-" + LocalDate.now() + ".csphere";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(encryptedBytes);
    }

    @PostMapping("/vault/import")
    public ApiResponse<Map<String, Object>> importVault(
            @RequestParam("file") MultipartFile file,
            @RequestParam("password") String password,
            @RequestParam(value = "replaceAll", defaultValue = "false") boolean replaceAll) throws Exception {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请选择需要导入的 .csphere 备份文件");
        }
        int count = vaultService.importBackup(file.getBytes(), password, replaceAll);
        return ApiResponse.ok("成功导入并恢复 " + count + " 台服务器连接配置", Map.of("importedCount", count));
    }

    private SshProfile mapProfileFromBody(String id, Map<String, Object> body) {
        SshProfile p = new SshProfile();
        p.setId(id);
        p.setName((String) body.get("name"));
        p.setHost((String) body.get("host"));
        Object portObj = body.get("port");
        if (portObj instanceof Number num) {
            p.setPort(num.intValue());
        } else if (portObj instanceof String s && !s.isBlank()) {
            p.setPort(Integer.parseInt(s.trim()));
        } else {
            p.setPort(22);
        }
        p.setUsername((String) body.get("username"));
        p.setAuthType(body.get("authType") != null ? String.valueOf(body.get("authType")) : "PASSWORD");
        p.setPassword((String) body.get("password"));
        p.setPrivateKey((String) body.get("privateKey"));
        p.setPassphrase((String) body.get("passphrase"));
        Object rem = body.get("rememberCredential");
        p.setRememberCredential(rem == null || Boolean.TRUE.equals(rem));
        return p;
    }
}
