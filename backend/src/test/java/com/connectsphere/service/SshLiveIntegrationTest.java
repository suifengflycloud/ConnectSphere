package com.connectsphere.service;

import com.connectsphere.model.AppCategory;
import com.connectsphere.model.ManagedApp;
import com.connectsphere.model.ManagedAppStatusDto;
import com.connectsphere.model.ServerStatusDto;
import com.connectsphere.model.SshProfile;
import com.connectsphere.ws.TerminalWebSocketHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jcraft.jsch.ChannelShell;
import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.server.shell.ProcessShellFactory;
import org.apache.sshd.sftp.server.SftpSubsystemFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.junit.jupiter.api.Assertions.*;

class SshLiveIntegrationTest {

    @TempDir
    Path tempDir;

    private SshServer sshd;
    private int sshPort;

    @BeforeEach
    void startEmbeddedSshServer() throws Exception {
        sshd = SshServer.setUpDefaultServer();
        sshd.setHost("127.0.0.1");
        sshd.setPort(0); // ephemeral port
        sshd.setKeyPairProvider(new SimpleGeneratorHostKeyProvider(tempDir.resolve("hostkey.ser")));
        sshd.setPasswordAuthenticator((username, password, session) ->
                "testuser".equals(username) && "TestPass#2026".equals(password));
        sshd.setSubsystemFactories(Collections.singletonList(new SftpSubsystemFactory()));
        sshd.setCommandFactory((channel, command) ->
                new ProcessShellFactory("/bin/sh", "/bin/sh", "-c", command).createShell(channel));
        // Allocate a real Linux kernel PTY via Python pty.spawn so bash readline Tab completion is active
        sshd.setShellFactory(new ProcessShellFactory(
                "python3",
                "python3", "-c", "import os,pty; os.environ['TERM']='xterm-256color'; pty.spawn(['/bin/bash','--norc','-i'])"
        ));
        sshd.start();
        sshPort = sshd.getPort();
    }

    @AfterEach
    void stopEmbeddedSshServer() throws Exception {
        if (sshd != null) {
            sshd.stop(true);
        }
    }

    @Test
    void shouldVerifyRealSshSftpProcessLifecycleTabCompletionAndServerStatus() throws Exception {
        Path workspaceDir = tempDir.resolve("remote_apps_unique_dir");
        Files.createDirectories(workspaceDir);

        Path jarFile = buildTinyRunnableJar(workspaceDir);
        Path pyFile = workspaceDir.resolve("worker.py");
        Files.writeString(pyFile,
                "import time\nprint('[Python] Worker started')\ntime.sleep(15)\n",
                StandardCharsets.UTF_8);
        Path ymlFile = workspaceDir.resolve("application.yml");
        Files.writeString(ymlFile, "server:\n  port: 8081\n", StandardCharsets.UTF_8);

        ObjectMapper mapper = new ObjectMapper();
        VaultService vault = new VaultService(mapper, tempDir.resolve("vault_dir").toString());
        vault.init();

        SshProfile profile = new SshProfile();
        profile.setName("测试服务器");
        profile.setHost("127.0.0.1");
        profile.setPort(sshPort);
        profile.setUsername("testuser");
        profile.setAuthType("PASSWORD");
        profile.setPassword("TestPass#2026");
        profile.setRememberCredential(true);
        SshProfile saved = vault.saveServer(profile);

        SshSessionManager sshManager = new SshSessionManager(vault);
        TerminalWebSocketHandler wsHandler = new TerminalWebSocketHandler(sshManager, mapper);
        SftpFileService sftpService = new SftpFileService(sshManager);
        AppManagerService appService = new AppManagerService(vault, sshManager, wsHandler);
        ServerStatusService statusService = new ServerStatusService(sshManager);

        ManagedApp jarApp = null;
        ManagedApp pyApp = null;
        try {
            sshManager.connect(saved.getId(), null, null, null);
            assertTrue(sshManager.isConnected(saved.getId()));

            Map<String, Object> dirListing = sftpService.listDirectory(saved.getId(), workspaceDir.toString());
            assertEquals(workspaceDir.toString(), dirListing.get("currentPath"));
            String content = sftpService.readFileContent(saved.getId(), ymlFile.toString());
            assertTrue(content.contains("8081"));
            sftpService.saveFileContent(saved.getId(), ymlFile.toString(), content.replace("8081", "9090"));
            assertTrue(sftpService.readFileContent(saved.getId(), ymlFile.toString()).contains("9090"));

            jarApp = vault.addOrUpdateManagedApp(saved.getId(), new ManagedApp(
                    null, AppCategory.JAR, jarFile.getFileName().toString(), jarFile.toString(), "-Xmx64m", null));
            pyApp = vault.addOrUpdateManagedApp(saved.getId(), new ManagedApp(
                    null, AppCategory.PYTHON, "worker.py", pyFile.toString(), "", null));

            appService.startApp(saved.getId(), jarApp.getId(), "BACKGROUND", "-Xmx64m");
            List<ManagedAppStatusDto> statuses = appService.listAppsWithLiveStatus(saved.getId(), false);
            String jarId = jarApp.getId();
            ManagedAppStatusDto jarStatus = statuses.stream()
                    .filter(s -> s.getId().equals(jarId))
                    .findFirst().orElseThrow();
            assertTrue(jarStatus.isRunning(), "JAR should be running");
            assertTrue(jarStatus.getPid().matches("\\d+"), "JAR should report numeric PID");
            assertNotEquals("--", jarStatus.getMemory(), "JAR should report live RSS memory");

            List<String> jarLogs = appService.getAppLogs(saved.getId(), jarId, 100, null);
            assertTrue(jarLogs.stream().anyMatch(l -> l.contains("TinyJarBootedOK")),
                    "Categorized JAR logs should contain TinyJarBootedOK, got: " + jarLogs);

            String oldPid = jarStatus.getPid();
            ManagedAppStatusDto restarted = appService.restartApp(saved.getId(), jarId);
            assertTrue(restarted.isRunning());
            assertNotEquals(oldPid, restarted.getPid());

            ManagedAppStatusDto stoppedJar = appService.stopApp(saved.getId(), jarId);
            assertFalse(stoppedJar.isRunning());
            assertEquals("--", stoppedJar.getPid());

            appService.startApp(saved.getId(), pyApp.getId(), "BACKGROUND", "");
            ManagedAppStatusDto stoppedPy = appService.stopApp(saved.getId(), pyApp.getId());
            assertFalse(stoppedPy.isRunning());

            ChannelShell shell = sshManager.openShell(saved.getId(), 120, 32);
            InputStream shellOut = shell.getInputStream();
            OutputStream shellIn = shell.getOutputStream();
            shell.connect(5000);
            Thread.sleep(350);
            String tabCmd = "cd " + tempDir + "/remote_apps_uniq\t\npwd\n";
            shellIn.write(tabCmd.getBytes(StandardCharsets.UTF_8));
            shellIn.flush();

            String transcript = readAvailableFor(shellOut, 1200);
            shell.disconnect();
            assertTrue(transcript.contains("remote_apps_unique_dir"),
                    "Tab completion should expand prefix to remote_apps_unique_dir, transcript: " + transcript);

            ServerStatusDto status = statusService.inspectServerStatus(saved.getId());
            assertNotNull(status.getFreeMemory());
            assertTrue(status.getCpuUsage().endsWith("%"));
            assertNotNull(status.getDiskFree());
            assertFalse(status.getOsVersion().isBlank());
            assertNotEquals("未安装", status.getJdkVersion());
            assertNotEquals("未安装", status.getPythonVersion());
            assertNotNull(status.getRedisVersion());
            assertNotNull(status.getNginxVersion());
            assertNotNull(status.getMysqlVersion());
        } finally {
            try {
                if (jarApp != null) appService.stopApp(saved.getId(), jarApp.getId());
                if (pyApp != null) appService.stopApp(saved.getId(), pyApp.getId());
            } catch (Exception ignored) {
            }
            sshManager.shutdown();
        }
    }

    private Path buildTinyRunnableJar(Path dir) throws Exception {
        Path srcDir = dir.resolve("build_src");
        Files.createDirectories(srcDir);
        Path javaFile = srcDir.resolve("TinyApp.java");
        Files.writeString(javaFile, """
                public class TinyApp {
                    public static void main(String[] args) throws Exception {
                        System.out.println("TinyJarBootedOK");
                        System.out.flush();
                        Thread.sleep(15000);
                    }
                }
                """, StandardCharsets.UTF_8);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, javaFile.toString()));

        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "TinyApp");

        Path jarPath = dir.resolve("tiny-demo.jar");
        try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(jarPath), manifest)) {
            jos.putNextEntry(new JarEntry("TinyApp.class"));
            jos.write(Files.readAllBytes(srcDir.resolve("TinyApp.class")));
            jos.closeEntry();
        }
        return jarPath;
    }

    private String readAvailableFor(InputStream in, long waitMs) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        long end = System.currentTimeMillis() + waitMs;
        while (System.currentTimeMillis() < end) {
            while (in.available() > 0) {
                int r = in.read(buf);
                if (r > 0) out.write(buf, 0, r);
            }
            if (out.toString(StandardCharsets.UTF_8).contains("remote_apps_unique_dir")) {
                break;
            }
            Thread.sleep(50);
        }
        return out.toString(StandardCharsets.UTF_8);
    }
}
