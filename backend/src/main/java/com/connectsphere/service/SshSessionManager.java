package com.connectsphere.service;

import com.connectsphere.model.SshProfile;
import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.ChannelShell;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SshSessionManager {

    public record ExecResult(int exitCode, String stdout, String stderr) {
        public String combinedOutput() {
            if (stderr == null || stderr.isBlank()) {
                return stdout != null ? stdout : "";
            }
            if (stdout == null || stdout.isBlank()) {
                return stderr;
            }
            return stdout + "\n" + stderr;
        }
    }

    @FunctionalInterface
    public interface SftpCallback<T> {
        T execute(ChannelSftp sftp) throws Exception;
    }

    private final VaultService vaultService;
    private final Map<String, Session> activeSessions = new ConcurrentHashMap<>();
    private final Map<String, Object> sessionLocks = new ConcurrentHashMap<>();

    public SshSessionManager(VaultService vaultService) {
        this.vaultService = vaultService;
    }

    public boolean isConnected(String serverId) {
        Session session = activeSessions.get(serverId);
        return session != null && session.isConnected();
    }

    public Session connect(String serverId, String overridePassword, String overridePrivateKey, String overridePassphrase) {
        Object lock = sessionLocks.computeIfAbsent(serverId, k -> new Object());
        synchronized (lock) {
            Session existing = activeSessions.get(serverId);
            if (existing != null && existing.isConnected()) {
                return existing;
            }
            SshProfile profile = vaultService.getRequiredServer(serverId);
            Session session = createAndConnectSession(profile, overridePassword, overridePrivateKey, overridePassphrase);
            activeSessions.put(serverId, session);
            return session;
        }
    }

    public Session getOrReconnectSession(String serverId) {
        Session existing = activeSessions.get(serverId);
        if (existing != null && existing.isConnected()) {
            return existing;
        }
        Object lock = sessionLocks.computeIfAbsent(serverId, k -> new Object());
        synchronized (lock) {
            existing = activeSessions.get(serverId);
            if (existing != null && existing.isConnected()) {
                return existing;
            }
            SshProfile profile = vaultService.getRequiredServer(serverId);
            boolean hasSaved = (profile.getPassword() != null && !profile.getPassword().isEmpty())
                    || (profile.getPrivateKey() != null && !profile.getPrivateKey().isEmpty());
            if (!hasSaved) {
                throw new IllegalStateException("当前服务器尚未连接或未保存本地密码，请先点击连接");
            }
            Session session = createAndConnectSession(profile, null, null, null);
            activeSessions.put(serverId, session);
            return session;
        }
    }

    private Session createAndConnectSession(SshProfile profile,
                                            String overridePassword,
                                            String overridePrivateKey,
                                            String overridePassphrase) {
        try {
            JSch jsch = new JSch();
            String authType = profile.getAuthType() != null ? profile.getAuthType().toUpperCase() : "PASSWORD";

            if ("PRIVATE_KEY".equals(authType)) {
                String privateKey = (overridePrivateKey != null && !overridePrivateKey.isEmpty())
                        ? overridePrivateKey : profile.getPrivateKey();
                if (privateKey == null || privateKey.isBlank()) {
                    throw new IllegalArgumentException("SSH 私钥内容为空，请输入或配置私钥");
                }
                String passphrase = (overridePassphrase != null && !overridePassphrase.isEmpty())
                        ? overridePassphrase : profile.getPassphrase();
                byte[] keyBytes = privateKey.trim().getBytes(StandardCharsets.UTF_8);
                byte[] passBytes = (passphrase != null && !passphrase.isEmpty())
                        ? passphrase.getBytes(StandardCharsets.UTF_8) : null;
                jsch.addIdentity(profile.getId(), keyBytes, null, passBytes);
            }

            Session session = jsch.getSession(profile.getUsername(), profile.getHost(), profile.getPort());
            if (!"PRIVATE_KEY".equals(authType)) {
                String password = (overridePassword != null && !overridePassword.isEmpty())
                        ? overridePassword : profile.getPassword();
                if (password == null) {
                    throw new IllegalArgumentException("SSH 登录密码为空，请输入密码");
                }
                session.setPassword(password);
            }

            Properties config = new Properties();
            config.put("StrictHostKeyChecking", "no");
            config.put("PreferredAuthentications", "publickey,password,keyboard-interactive");
            session.setConfig(config);
            session.setServerAliveInterval(15_000);
            session.setServerAliveCountMax(4);
            session.connect(10_000);
            return session;
        } catch (JSchException e) {
            throw new IllegalStateException("SSH 连接失败 (" + profile.getHost() + ":" + profile.getPort() + "): " + e.getMessage(), e);
        }
    }

    public void disconnect(String serverId) {
        Session session = activeSessions.remove(serverId);
        if (session != null && session.isConnected()) {
            session.disconnect();
        }
    }

    public ExecResult exec(String serverId, String command, int timeoutSeconds) {
        Session session = getOrReconnectSession(serverId);
        ChannelExec channel = null;
        try {
            channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand(command);
            channel.setInputStream(null);
            ByteArrayOutputStream stdoutStream = new ByteArrayOutputStream();
            ByteArrayOutputStream stderrStream = new ByteArrayOutputStream();
            channel.setOutputStream(stdoutStream);
            channel.setErrStream(stderrStream);
            channel.connect(10_000);

            long deadline = System.currentTimeMillis() + (timeoutSeconds * 1000L);
            while (!channel.isClosed()) {
                if (System.currentTimeMillis() > deadline) {
                    throw new IllegalStateException("远程命令执行超时 (" + timeoutSeconds + "s)");
                }
                Thread.sleep(20);
            }

            return new ExecResult(
                    channel.getExitStatus(),
                    stdoutStream.toString(StandardCharsets.UTF_8),
                    stderrStream.toString(StandardCharsets.UTF_8)
            );
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("远程命令执行失败: " + e.getMessage(), e);
        } finally {
            if (channel != null && channel.isConnected()) {
                channel.disconnect();
            }
        }
    }

    public <T> T withSftp(String serverId, SftpCallback<T> callback) {
        Session session = getOrReconnectSession(serverId);
        ChannelSftp sftp = null;
        try {
            sftp = (ChannelSftp) session.openChannel("sftp");
            sftp.connect(10_000);
            sftp.setFilenameEncoding(StandardCharsets.UTF_8);
            return callback.execute(sftp);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("SFTP 文件操作失败: " + e.getMessage(), e);
        } finally {
            if (sftp != null && sftp.isConnected()) {
                sftp.disconnect();
            }
        }
    }

    public ChannelShell openShell(String serverId, int cols, int rows) {
        Session session = getOrReconnectSession(serverId);
        try {
            ChannelShell shell = (ChannelShell) session.openChannel("shell");
            shell.setPty(true);
            int safeCols = cols > 0 ? cols : 120;
            int safeRows = rows > 0 ? rows : 32;
            shell.setPtyType("xterm-256color", safeCols, safeRows, 0, 0);
            return shell;
        } catch (JSchException e) {
            throw new IllegalStateException("打开 SSH 交互终端失败: " + e.getMessage(), e);
        }
    }

    @PreDestroy
    public void shutdown() {
        for (Session session : activeSessions.values()) {
            try {
                if (session.isConnected()) {
                    session.disconnect();
                }
            } catch (Exception ignored) {
            }
        }
        activeSessions.clear();
    }
}
