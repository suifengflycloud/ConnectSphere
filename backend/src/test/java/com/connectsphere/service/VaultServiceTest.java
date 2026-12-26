package com.connectsphere.service;

import com.connectsphere.model.AppCategory;
import com.connectsphere.model.ManagedApp;
import com.connectsphere.model.SshProfile;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VaultServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void shouldEncryptCredentialsLocallyAndExportImportAcrossComputers() throws Exception {
        Path pc1Dir = tempDir.resolve("pc1");
        Path pc2Dir = tempDir.resolve("pc2");
        ObjectMapper mapper = new ObjectMapper();

        VaultService pc1Vault = new VaultService(mapper, pc1Dir.toString());
        pc1Vault.init();

        SshProfile profile = new SshProfile();
        profile.setName("生产服务器-华东");
        profile.setHost("10.0.1.12");
        profile.setPort(22);
        profile.setUsername("root");
        profile.setPassword("SuperSecret#2026!");
        profile.setRememberCredential(true);
        SshProfile saved = pc1Vault.saveServer(profile);

        pc1Vault.addOrUpdateManagedApp(saved.getId(),
                new ManagedApp(null, AppCategory.JAR, "order-service.jar", "/opt/apps/order-service.jar", "-Xmx512m", null));
        pc1Vault.addOrUpdateManagedApp(saved.getId(),
                new ManagedApp(null, AppCategory.REDIS, "Redis 服务", "/usr/bin/redis-server", "", null));

        // Verify local vault.dat does NOT contain plaintext password or host
        String rawVaultDiskContent = Files.readString(pc1Dir.resolve("vault.dat"), StandardCharsets.UTF_8);
        assertFalse(rawVaultDiskContent.contains("SuperSecret#2026!"));
        assertFalse(rawVaultDiskContent.contains("10.0.1.12"));

        // Export encrypted backup
        byte[] backupBytes = pc1Vault.exportBackup("TransferKey@888");
        String rawBackupStr = new String(backupBytes, StandardCharsets.UTF_8);
        assertFalse(rawBackupStr.contains("SuperSecret#2026!"));

        // Wrong password must fail
        VaultService pc2Vault = new VaultService(mapper, pc2Dir.toString());
        pc2Vault.init();
        assertThrows(IllegalArgumentException.class,
                () -> pc2Vault.importBackup(backupBytes, "WrongPassword", false));

        // Correct password restores full connection + password + managed apps on PC 2
        int count = pc2Vault.importBackup(backupBytes, "TransferKey@888", false);
        assertEquals(1, count);

        List<SshProfile> restoredList = pc2Vault.listServers();
        assertEquals(1, restoredList.size());
        SshProfile restored = restoredList.get(0);
        assertEquals("生产服务器-华东", restored.getName());
        assertEquals("10.0.1.12", restored.getHost());
        assertEquals("SuperSecret#2026!", restored.getPassword());
        assertEquals(2, restored.getManagedApps().size());
    }
}
