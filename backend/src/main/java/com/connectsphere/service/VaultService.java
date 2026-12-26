package com.connectsphere.service;

import com.connectsphere.model.EncryptedBackupEnvelope;
import com.connectsphere.model.ManagedApp;
import com.connectsphere.model.SshProfile;
import com.connectsphere.model.VaultData;
import com.connectsphere.security.CryptoUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class VaultService {

    private final ObjectMapper objectMapper;
    private final Path dataDir;
    private final Path keyFile;
    private final Path vaultFile;
    private byte[] localMasterKey;
    private VaultData cachedVault;

    public VaultService(ObjectMapper objectMapper,
                        @Value("${connectsphere.data-dir:${user.home}/.connectsphere}") String dataDirPath) {
        this.objectMapper = objectMapper;
        this.dataDir = Paths.get(dataDirPath).toAbsolutePath().normalize();
        this.keyFile = this.dataDir.resolve(".local.key");
        this.vaultFile = this.dataDir.resolve("vault.dat");
    }

    @PostConstruct
    public synchronized void init() {
        try {
            Files.createDirectories(dataDir);
            loadOrCreateMasterKey();
            loadVault();
        } catch (IOException e) {
            throw new IllegalStateException("初始化本地安全配置目录失败: " + e.getMessage(), e);
        }
    }

    private void loadOrCreateMasterKey() throws IOException {
        if (Files.exists(keyFile)) {
            String encoded = Files.readString(keyFile, StandardCharsets.UTF_8).trim();
            this.localMasterKey = Base64.getDecoder().decode(encoded);
        } else {
            this.localMasterKey = CryptoUtils.generateAes256Key();
            String encoded = Base64.getEncoder().encodeToString(this.localMasterKey);
            Files.writeString(keyFile, encoded, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            try {
                Files.setPosixFilePermissions(keyFile,
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) {
                // Non-POSIX filesystem (e.g. Windows NTFS)
            }
        }
    }

    private void loadVault() throws IOException {
        if (!Files.exists(vaultFile)) {
            this.cachedVault = new VaultData();
            persistVault();
            return;
        }
        String encrypted = Files.readString(vaultFile, StandardCharsets.UTF_8).trim();
        if (encrypted.isEmpty()) {
            this.cachedVault = new VaultData();
            return;
        }
        String json = CryptoUtils.decryptWithRawKey(encrypted, localMasterKey);
        this.cachedVault = objectMapper.readValue(json, VaultData.class);
    }

    private synchronized void persistVault() {
        try {
            String json = objectMapper.writeValueAsString(this.cachedVault);
            String encrypted = CryptoUtils.encryptWithRawKey(json, localMasterKey);
            Files.writeString(vaultFile, encrypted, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new IllegalStateException("保存本地加密配置失败: " + e.getMessage(), e);
        }
    }

    public synchronized List<SshProfile> listServers() {
        return new ArrayList<>(cachedVault.getServers());
    }

    public synchronized Optional<SshProfile> findServer(String id) {
        return cachedVault.getServers().stream()
                .filter(s -> s.getId().equals(id))
                .findFirst();
    }

    public synchronized SshProfile getRequiredServer(String id) {
        return findServer(id)
                .orElseThrow(() -> new IllegalArgumentException("未找到对应的 SSH 服务器连接配置"));
    }

    public synchronized SshProfile saveServer(SshProfile incoming) {
        if (incoming.getHost() == null || incoming.getHost().isBlank()) {
            throw new IllegalArgumentException("服务器主机 IP / 域名不能为空");
        }
        if (incoming.getUsername() == null || incoming.getUsername().isBlank()) {
            throw new IllegalArgumentException("SSH 用户名不能为空");
        }
        if (incoming.getPort() <= 0 || incoming.getPort() > 65535) {
            incoming.setPort(22);
        }
        if (incoming.getName() == null || incoming.getName().isBlank()) {
            incoming.setName(incoming.getHost());
        }

        if (incoming.getId() == null || incoming.getId().isBlank()) {
            incoming.setId(UUID.randomUUID().toString());
            if (!incoming.isRememberCredential()) {
                incoming.setPassword(null);
                incoming.setPrivateKey(null);
                incoming.setPassphrase(null);
            }
            cachedVault.getServers().add(incoming);
            persistVault();
            return incoming;
        }

        SshProfile existing = getRequiredServer(incoming.getId());
        existing.setName(incoming.getName());
        existing.setHost(incoming.getHost().trim());
        existing.setPort(incoming.getPort());
        existing.setUsername(incoming.getUsername().trim());
        existing.setAuthType(incoming.getAuthType() != null ? incoming.getAuthType() : "PASSWORD");
        existing.setRememberCredential(incoming.isRememberCredential());

        if (incoming.isRememberCredential()) {
            if (incoming.getPassword() != null && !incoming.getPassword().isEmpty()) {
                existing.setPassword(incoming.getPassword());
            }
            if (incoming.getPrivateKey() != null && !incoming.getPrivateKey().isEmpty()) {
                existing.setPrivateKey(incoming.getPrivateKey());
            }
            if (incoming.getPassphrase() != null) {
                existing.setPassphrase(incoming.getPassphrase());
            }
        } else {
            existing.setPassword(null);
            existing.setPrivateKey(null);
            existing.setPassphrase(null);
        }

        persistVault();
        return existing;
    }

    public synchronized void deleteServer(String id) {
        cachedVault.getServers().removeIf(s -> s.getId().equals(id));
        persistVault();
    }

    public synchronized ManagedApp addOrUpdateManagedApp(String serverId, ManagedApp app) {
        SshProfile server = getRequiredServer(serverId);
        if (app.getCategory() == null) {
            throw new IllegalArgumentException("请选择程序或服务类型分类");
        }
        if (app.getName() == null || app.getName().isBlank()) {
            throw new IllegalArgumentException("名称不能为空");
        }
        if (app.getPath() == null || app.getPath().isBlank()) {
            throw new IllegalArgumentException("路径不能为空");
        }

        ManagedApp result;
        if (app.getId() == null || app.getId().isBlank()) {
            // Check duplicate by category + path
            Optional<ManagedApp> dup = server.getManagedApps().stream()
                    .filter(a -> a.getCategory() == app.getCategory() && a.getPath().equals(app.getPath().trim()))
                    .findFirst();
            if (dup.isPresent()) {
                ManagedApp exist = dup.get();
                exist.setName(app.getName().trim());
                if (app.getArgs() != null) {
                    exist.setArgs(app.getArgs());
                }
                if (app.getLogPath() != null) {
                    exist.setLogPath(app.getLogPath());
                }
                persistVault();
                return exist;
            }
            app.setId(UUID.randomUUID().toString());
            app.setName(app.getName().trim());
            app.setPath(app.getPath().trim());
            server.getManagedApps().add(app);
            result = app;
        } else {
            ManagedApp existing = server.getManagedApps().stream()
                    .filter(a -> a.getId().equals(app.getId()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("未找到指定的程序/脚本配置"));
            existing.setCategory(app.getCategory());
            existing.setName(app.getName().trim());
            existing.setPath(app.getPath().trim());
            existing.setArgs(app.getArgs());
            existing.setLogPath(app.getLogPath());
            result = existing;
        }
        persistVault();
        return result;
    }

    public synchronized void removeManagedApp(String serverId, String appId) {
        SshProfile server = getRequiredServer(serverId);
        server.getManagedApps().removeIf(a -> a.getId().equals(appId));
        persistVault();
    }

    public synchronized byte[] exportBackup(String exportPassword) {
        if (exportPassword == null || exportPassword.length() < 4) {
            throw new IllegalArgumentException("请设置至少 4 位的导出文件保护密码");
        }
        try {
            String plainJson = objectMapper.writeValueAsString(cachedVault);
            byte[] salt = CryptoUtils.generateSalt();
            byte[] iv = CryptoUtils.generateIv();
            byte[] cipherBytes = CryptoUtils.encryptWithPassphrase(plainJson, exportPassword, salt, iv);

            EncryptedBackupEnvelope envelope = new EncryptedBackupEnvelope();
            envelope.setSalt(Base64.getEncoder().encodeToString(salt));
            envelope.setIv(Base64.getEncoder().encodeToString(iv));
            envelope.setCipherText(Base64.getEncoder().encodeToString(cipherBytes));
            envelope.setExportedAt(System.currentTimeMillis());

            return objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsBytes(envelope);
        } catch (IOException e) {
            throw new IllegalStateException("导出配置文件失败: " + e.getMessage(), e);
        }
    }

    public synchronized int importBackup(byte[] backupBytes, String importPassword, boolean replaceAll) {
        if (importPassword == null || importPassword.isEmpty()) {
            throw new IllegalArgumentException("请输入备份文件保护密码");
        }
        try {
            EncryptedBackupEnvelope envelope = objectMapper.readValue(backupBytes, EncryptedBackupEnvelope.class);
            if (!"ConnectSphereVault".equals(envelope.getFormat())) {
                throw new IllegalArgumentException("不是有效的 ConnectSphere 配置备份文件");
            }
            byte[] salt = Base64.getDecoder().decode(envelope.getSalt());
            byte[] iv = Base64.getDecoder().decode(envelope.getIv());
            byte[] cipherBytes = Base64.getDecoder().decode(envelope.getCipherText());

            String plainJson = CryptoUtils.decryptWithPassphrase(cipherBytes, importPassword, salt, iv);
            VaultData imported = objectMapper.readValue(plainJson, VaultData.class);

            if (replaceAll) {
                cachedVault.setServers(new ArrayList<>(imported.getServers()));
            } else {
                for (SshProfile incoming : imported.getServers()) {
                    Optional<SshProfile> match = cachedVault.getServers().stream()
                            .filter(s -> s.getId().equals(incoming.getId())
                                    || (s.getHost().equalsIgnoreCase(incoming.getHost())
                                    && s.getPort() == incoming.getPort()
                                    && s.getUsername().equals(incoming.getUsername())))
                            .findFirst();
                    if (match.isPresent()) {
                        SshProfile target = match.get();
                        target.setName(incoming.getName());
                        target.setAuthType(incoming.getAuthType());
                        target.setRememberCredential(incoming.isRememberCredential());
                        if (incoming.getPassword() != null && !incoming.getPassword().isEmpty()) {
                            target.setPassword(incoming.getPassword());
                        }
                        if (incoming.getPrivateKey() != null && !incoming.getPrivateKey().isEmpty()) {
                            target.setPrivateKey(incoming.getPrivateKey());
                        }
                        if (incoming.getPassphrase() != null) {
                            target.setPassphrase(incoming.getPassphrase());
                        }
                        for (ManagedApp app : incoming.getManagedApps()) {
                            boolean exists = target.getManagedApps().stream()
                                    .anyMatch(a -> a.getCategory() == app.getCategory()
                                            && a.getPath().equals(app.getPath()));
                            if (!exists) {
                                if (app.getId() == null || app.getId().isBlank()) {
                                    app.setId(UUID.randomUUID().toString());
                                }
                                target.getManagedApps().add(app);
                            }
                        }
                    } else {
                        if (incoming.getId() == null || incoming.getId().isBlank()) {
                            incoming.setId(UUID.randomUUID().toString());
                        }
                        cachedVault.getServers().add(incoming);
                    }
                }
            }
            persistVault();
            return imported.getServers().size();
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("配置文件解析或解密失败，请确认文件完整且密码正确");
        }
    }
}
