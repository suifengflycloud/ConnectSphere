package com.connectsphere.service;

import com.connectsphere.model.AppCategory;
import com.connectsphere.model.ManagedApp;
import com.connectsphere.model.ManagedAppStatusDto;
import com.connectsphere.model.SshProfile;
import com.connectsphere.ws.TerminalWebSocketHandler;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AppManagerService {

    private static class ProcInfo {
        final String pid;
        final long rssKb;
        final String args;

        ProcInfo(String pid, long rssKb, String args) {
            this.pid = pid;
            this.rssKb = rssKb;
            this.args = args;
        }
    }

    private static final String ENV_BOOTSTRAP =
            "export PATH=\"$PATH:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/usr/local/nginx/sbin:/usr/local/mysql/bin:/usr/local/redis/bin\"; "
            + "[ -f /etc/profile ] && . /etc/profile >/dev/null 2>&1 || true; "
            + "[ -f ~/.bash_profile ] && . ~/.bash_profile >/dev/null 2>&1 || true; "
            + "[ -f ~/.bashrc ] && . ~/.bashrc >/dev/null 2>&1 || true; ";

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final VaultService vaultService;
    private final SshSessionManager sshSessionManager;
    private final TerminalWebSocketHandler terminalWebSocketHandler;

    public AppManagerService(VaultService vaultService,
                             SshSessionManager sshSessionManager,
                             TerminalWebSocketHandler terminalWebSocketHandler) {
        this.vaultService = vaultService;
        this.sshSessionManager = sshSessionManager;
        this.terminalWebSocketHandler = terminalWebSocketHandler;
    }

    public List<ManagedAppStatusDto> listAppsWithLiveStatus(String serverId, boolean autoDiscoverServices) {
        SshProfile server = vaultService.getRequiredServer(serverId);
        if (autoDiscoverServices && shouldRunInitialDiscovery(server)) {
            try {
                discoverRemoteApps(serverId);
                server = vaultService.getRequiredServer(serverId);
            } catch (Exception ignored) {
            }
        }

        List<ManagedApp> apps = new ArrayList<>(server.getManagedApps());
        if (apps.isEmpty()) {
            return List.of();
        }

        // Single batched remote probe: ps + recorded pid files
        String probeCmd = "mkdir -p ~/.connectsphere/pids ~/.connectsphere/logs && "
                + "for f in ~/.connectsphere/pids/*.pid; do [ -f \"$f\" ] && echo \"PIDFILE:$(basename \"$f\" .pid):$(cat \"$f\" 2>/dev/null)\"; done; "
                + "echo '---PS---'; "
                + "ps -eo pid=,rss=,args= 2>/dev/null || ps aux 2>/dev/null";

        SshSessionManager.ExecResult res = sshSessionManager.exec(serverId, probeCmd, 15);
        Map<String, String> pidFiles = new HashMap<>();
        List<ProcInfo> procs = new ArrayList<>();
        Map<String, ProcInfo> procByPid = new HashMap<>();

        boolean inPs = false;
        for (String rawLine : res.stdout().split("\r?\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if ("---PS---".equals(line)) {
                inPs = true;
                continue;
            }
            if (!inPs) {
                if (line.startsWith("PIDFILE:")) {
                    String[] parts = line.split(":", 3);
                    if (parts.length == 3 && !parts[2].isBlank()) {
                        pidFiles.put(parts[1].trim(), parts[2].trim());
                    }
                }
            } else {
                String[] parts = line.split("\\s+", 3);
                if (parts.length >= 3 && parts[0].matches("\\d+") && parts[1].matches("\\d+")) {
                    ProcInfo p = new ProcInfo(parts[0], Long.parseLong(parts[1]), parts[2]);
                    procs.add(p);
                    procByPid.put(p.pid, p);
                }
            }
        }

        List<ManagedAppStatusDto> result = new ArrayList<>();
        for (ManagedApp app : apps) {
            ProcInfo matched = matchProcess(app, pidFiles.get(app.getId()), procs, procByPid);
            if (matched != null) {
                result.add(ManagedAppStatusDto.from(app, true, matched.pid, formatRssKb(matched.rssKb)));
            } else {
                result.add(ManagedAppStatusDto.from(app, false, null, null));
            }
        }
        return result;
    }

    private boolean shouldRunInitialDiscovery(SshProfile server) {
        return server.getManagedApps().isEmpty();
    }

    public int discoverRemoteApps(String serverId) {
        String cmd = ENV_BOOTSTRAP
                + "echo \"REDIS_BIN:$(command -v redis-server 2>/dev/null || ([ -x /usr/bin/redis-server ] && echo /usr/bin/redis-server) || ([ -x /usr/local/bin/redis-server ] && echo /usr/local/bin/redis-server))\"; "
                + "echo \"MYSQL_BIN:$(command -v mysqld 2>/dev/null || command -v mariadbd 2>/dev/null || ([ -x /usr/sbin/mysqld ] && echo /usr/sbin/mysqld) || ([ -x /usr/local/mysql/bin/mysqld ] && echo /usr/local/mysql/bin/mysqld))\"; "
                + "echo \"NGINX_BIN:$(command -v nginx 2>/dev/null || ([ -x /usr/sbin/nginx ] && echo /usr/sbin/nginx) || ([ -x /usr/local/nginx/sbin/nginx ] && echo /usr/local/nginx/sbin/nginx))\"; "
                + "echo '---JARS---'; "
                + "ps -eo pid=,args= 2>/dev/null | grep -E 'java .*\\.jar' | grep -v grep || true";

        SshSessionManager.ExecResult res = sshSessionManager.exec(serverId, cmd, 15);
        int added = 0;
        boolean inJars = false;

        for (String raw : res.stdout().split("\r?\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if ("---JARS---".equals(line)) {
                inJars = true;
                continue;
            }
            if (!inJars) {
                if (line.startsWith("REDIS_BIN:")) {
                    String bin = line.substring("REDIS_BIN:".length()).trim();
                    if (!bin.isEmpty()) {
                        vaultService.addOrUpdateManagedApp(serverId,
                                new ManagedApp(null, AppCategory.REDIS, "Redis 服务", bin, "", null));
                        added++;
                    }
                } else if (line.startsWith("MYSQL_BIN:")) {
                    String bin = line.substring("MYSQL_BIN:".length()).trim();
                    if (!bin.isEmpty()) {
                        vaultService.addOrUpdateManagedApp(serverId,
                                new ManagedApp(null, AppCategory.MYSQL, "MySQL 服务", bin, "", null));
                        added++;
                    }
                } else if (line.startsWith("NGINX_BIN:")) {
                    String bin = line.substring("NGINX_BIN:".length()).trim();
                    if (!bin.isEmpty()) {
                        vaultService.addOrUpdateManagedApp(serverId,
                                new ManagedApp(null, AppCategory.NGINX, "Nginx 服务", bin, "", null));
                        added++;
                    }
                }
            } else {
                // Parse running java -jar process
                String[] tokens = line.split("\\s+");
                for (String tok : tokens) {
                    if (tok.endsWith(".jar")) {
                        String jarPath = tok;
                        if (!jarPath.startsWith("/")) {
                            // Try resolving /proc/<pid>/cwd
                            String pid = tokens[0];
                            if (pid.matches("\\d+")) {
                                SshSessionManager.ExecResult cwdRes =
                                        sshSessionManager.exec(serverId, "readlink -f /proc/" + pid + "/cwd 2>/dev/null || true", 5);
                                String cwd = cwdRes.stdout().trim();
                                if (!cwd.isEmpty()) {
                                    jarPath = cwd.endsWith("/") ? cwd + jarPath : cwd + "/" + jarPath;
                                }
                            }
                        }
                        String name = basename(jarPath);
                        vaultService.addOrUpdateManagedApp(serverId,
                                new ManagedApp(null, AppCategory.JAR, name, jarPath, "", null));
                        added++;
                        break;
                    }
                }
            }
        }
        return added;
    }

    public Map<String, Object> startApp(String serverId, String appId, String mode, String overrideArgs) {
        SshProfile server = vaultService.getRequiredServer(serverId);
        ManagedApp app = findRequiredApp(server, appId);
        if (overrideArgs != null) {
            app.setArgs(overrideArgs.trim());
            vaultService.addOrUpdateManagedApp(serverId, app);
        }

        String launchMode = (mode != null && mode.equalsIgnoreCase("FOREGROUND")) ? "FOREGROUND" : "BACKGROUND";
        if ("FOREGROUND".equals(launchMode)) {
            String fgCommand = buildForegroundCommand(app);
            boolean sentToOpenTerm = terminalWebSocketHandler.sendCommandToActiveTerminal(serverId, fgCommand);
            Map<String, Object> resp = new HashMap<>();
            resp.put("mode", "FOREGROUND");
            resp.put("command", fgCommand);
            resp.put("sentToTerminal", sentToOpenTerm);
            return resp;
        }

        // Check if already running first
        List<ManagedAppStatusDto> currentList = listAppsWithLiveStatus(serverId, false);
        ManagedAppStatusDto currentStatus = currentList.stream()
                .filter(s -> s.getId().equals(appId))
                .findFirst()
                .orElse(null);
        if (currentStatus != null && currentStatus.isRunning()) {
            Map<String, Object> resp = new HashMap<>();
            resp.put("mode", "BACKGROUND");
            resp.put("status", currentStatus);
            resp.put("alreadyRunning", true);
            return resp;
        }

        String bgScript = buildBackgroundStartScript(app);
        sshSessionManager.exec(serverId, bgScript, 25);

        // Give the process a brief moment to initialize and write PID/bind resources
        sleepQuietly(600);

        ManagedAppStatusDto updated = listAppsWithLiveStatus(serverId, false).stream()
                .filter(s -> s.getId().equals(appId))
                .findFirst()
                .orElse(ManagedAppStatusDto.from(app, false, null, null));

        Map<String, Object> resp = new HashMap<>();
        resp.put("mode", "BACKGROUND");
        resp.put("status", updated);
        return resp;
    }

    public ManagedAppStatusDto stopApp(String serverId, String appId) {
        SshProfile server = vaultService.getRequiredServer(serverId);
        ManagedApp app = findRequiredApp(server, appId);

        ManagedAppStatusDto current = listAppsWithLiveStatus(serverId, false).stream()
                .filter(s -> s.getId().equals(appId))
                .findFirst()
                .orElse(null);

        String pid = (current != null && current.isRunning() && !"--".equals(current.getPid()))
                ? current.getPid() : "";

        String stopScript = buildStopScript(app, pid);
        sshSessionManager.exec(serverId, stopScript, 20);
        sleepQuietly(400);

        return listAppsWithLiveStatus(serverId, false).stream()
                .filter(s -> s.getId().equals(appId))
                .findFirst()
                .orElse(ManagedAppStatusDto.from(app, false, null, null));
    }

    public ManagedAppStatusDto restartApp(String serverId, String appId) {
        stopApp(serverId, appId);
        sleepQuietly(400);
        startApp(serverId, appId, "BACKGROUND", null);
        SshProfile server = vaultService.getRequiredServer(serverId);
        ManagedApp app = findRequiredApp(server, appId);
        return listAppsWithLiveStatus(serverId, false).stream()
                .filter(s -> s.getId().equals(appId))
                .findFirst()
                .orElse(ManagedAppStatusDto.from(app, false, null, null));
    }

    public List<String> getAppLogs(String serverId, String appId, int lines, String keyword) {
        SshProfile server = vaultService.getRequiredServer(serverId);
        ManagedApp app = findRequiredApp(server, appId);
        int safeLines = (lines > 0 && lines <= 2000) ? lines : 250;
        String logFileExpr = resolveLogFileExpr(app);

        StringBuilder cmd = new StringBuilder();
        cmd.append("mkdir -p ~/.connectsphere/logs; ");
        cmd.append("LOGF=").append(logFileExpr).append("; ");
        cmd.append("if [ -f \"$LOGF\" ] && [ -s \"$LOGF\" ]; then tail -n ").append(safeLines).append(" \"$LOGF\"; ");
        if (app.getCategory() == AppCategory.REDIS) {
            cmd.append("elif command -v journalctl >/dev/null 2>&1; then journalctl -u redis-server -u redis -n ")
               .append(safeLines).append(" --no-pager 2>/dev/null || echo '暂无 Redis 日志输出'; ");
        } else if (app.getCategory() == AppCategory.MYSQL) {
            cmd.append("elif [ -r /var/log/mysql/error.log ]; then tail -n ").append(safeLines).append(" /var/log/mysql/error.log; ")
               .append("elif command -v journalctl >/dev/null 2>&1; then journalctl -u mysql -u mysqld -u mariadb -n ")
               .append(safeLines).append(" --no-pager 2>/dev/null || echo '暂无 MySQL 日志输出'; ");
        } else if (app.getCategory() == AppCategory.NGINX) {
            cmd.append("elif [ -r /var/log/nginx/error.log ]; then tail -n ").append(safeLines).append(" /var/log/nginx/error.log; ")
               .append("elif command -v journalctl >/dev/null 2>&1; then journalctl -u nginx -n ")
               .append(safeLines).append(" --no-pager 2>/dev/null || echo '暂无 Nginx 日志输出'; ");
        } else {
            cmd.append("else echo '[暂无日志输出，启动程序后日志将在此按程序归类展示]'; ");
        }
        cmd.append("fi");

        SshSessionManager.ExecResult res = sshSessionManager.exec(serverId, cmd.toString(), 12);
        String out = res.stdout();
        if (out == null || out.isBlank()) {
            return List.of("[暂无日志输出]");
        }
        List<String> logLines = Arrays.asList(out.split("\r?\n"));
        if (keyword != null && !keyword.isBlank()) {
            String kw = keyword.trim().toLowerCase(Locale.ROOT);
            logLines = logLines.stream()
                    .filter(l -> l.toLowerCase(Locale.ROOT).contains(kw))
                    .collect(Collectors.toList());
        }
        return logLines;
    }

    public void clearAppLogs(String serverId, String appId) {
        SshProfile server = vaultService.getRequiredServer(serverId);
        ManagedApp app = findRequiredApp(server, appId);
        String logFileExpr = resolveLogFileExpr(app);
        sshSessionManager.exec(serverId, "LOGF=" + logFileExpr + "; [ -f \"$LOGF\" ] && : > \"$LOGF\" || true", 8);
    }

    private String buildForegroundCommand(ManagedApp app) {
        String path = app.getPath().trim();
        String dir = dirname(path);
        String args = app.getArgs() != null ? app.getArgs().trim() : "";

        return switch (app.getCategory()) {
            case JAR -> "cd " + shellQuote(dir) + " && java " + (args.isEmpty() ? "" : args + " ")
                    + "-jar " + shellQuote(path);
            case SHELL -> "cd " + shellQuote(dir) + " && sed -i 's/\\r$//' " + shellQuote(path)
                    + " 2>/dev/null; chmod +x " + shellQuote(path) + " && bash " + shellQuote(path)
                    + (args.isEmpty() ? "" : " " + args);
            case PYTHON -> "cd " + shellQuote(dir) + " && (command -v python3 >/dev/null 2>&1 && python3 -u "
                    + shellQuote(path) + (args.isEmpty() ? "" : " " + args)
                    + " || python -u " + shellQuote(path) + (args.isEmpty() ? "" : " " + args) + ")";
            case REDIS -> path.endsWith(".conf")
                    ? "redis-server " + shellQuote(path) + (args.isEmpty() ? "" : " " + args)
                    : shellQuote(path) + (args.isEmpty() ? "" : " " + args);
            case MYSQL -> "(systemctl start mysql || systemctl start mysqld || systemctl start mariadb || "
                    + shellQuote(path) + (args.isEmpty() ? "" : " " + args) + ")";
            case NGINX -> "(systemctl start nginx || " + shellQuote(path) + (args.isEmpty() ? "" : " " + args) + ")";
        };
    }

    private String buildBackgroundStartScript(ManagedApp app) {
        String path = app.getPath().trim();
        String dir = dirname(path);
        String args = app.getArgs() != null ? app.getArgs().trim() : "";
        String logExpr = resolveLogFileExpr(app);
        String pidExpr = "\"$HOME/.connectsphere/pids/" + sanitizeId(app.getId()) + ".pid\"";
        String now = TS_FMT.format(LocalDateTime.now());

        StringBuilder sb = new StringBuilder();
        sb.append(ENV_BOOTSTRAP);
        sb.append("mkdir -p \"$HOME/.connectsphere/logs\" \"$HOME/.connectsphere/pids\"; ");
        sb.append("LOGF=").append(logExpr).append("; ");
        sb.append("PIDF=").append(pidExpr).append("; ");
        sb.append("echo \"[").append(now).append("] [ConnectSphere] 正在启动 ").append(escapeDoubleQuotes(app.getName()))
          .append(" ...\" >> \"$LOGF\"; ");

        switch (app.getCategory()) {
            case JAR -> {
                sb.append("cd ").append(shellQuote(dir)).append(" || exit 1; ");
                sb.append("nohup java ").append(args.isEmpty() ? "" : args + " ")
                  .append("-jar ").append(shellQuote(path))
                  .append(" >> \"$LOGF\" 2>&1 < /dev/null & echo $! > \"$PIDF\"");
            }
            case SHELL -> {
                sb.append("cd ").append(shellQuote(dir)).append(" || exit 1; ");
                sb.append("sed -i 's/\\r$//' ").append(shellQuote(path)).append(" 2>/dev/null || true; ");
                sb.append("chmod +x ").append(shellQuote(path)).append(" 2>/dev/null || true; ");
                sb.append("nohup bash ").append(shellQuote(path))
                  .append(args.isEmpty() ? "" : " " + args)
                  .append(" >> \"$LOGF\" 2>&1 < /dev/null & echo $! > \"$PIDF\"");
            }
            case PYTHON -> {
                sb.append("cd ").append(shellQuote(dir)).append(" || exit 1; ");
                sb.append("PYBIN=$(command -v python3 2>/dev/null || command -v python 2>/dev/null || echo python3); ");
                sb.append("nohup \"$PYBIN\" -u ").append(shellQuote(path))
                  .append(args.isEmpty() ? "" : " " + args)
                  .append(" >> \"$LOGF\" 2>&1 < /dev/null & echo $! > \"$PIDF\"");
            }
            case REDIS -> {
                if (path.endsWith(".conf")) {
                    sb.append("nohup redis-server ").append(shellQuote(path)).append(" --daemonize no ")
                      .append(args).append(" >> \"$LOGF\" 2>&1 < /dev/null & echo $! > \"$PIDF\"");
                } else {
                    sb.append("if [ -d /run/systemd/system ] && (systemctl start redis-server >> \"$LOGF\" 2>&1 || systemctl start redis >> \"$LOGF\" 2>&1); then ")
                      .append("echo \"[").append(now).append("] systemd 已启动 Redis\" >> \"$LOGF\"; ")
                      .append("else ")
                      .append("RBIN=").append(shellQuote(path)).append("; [ ! -x \"$RBIN\" ] && RBIN=$(command -v redis-server 2>/dev/null || echo /usr/bin/redis-server); ")
                      .append("nohup \"$RBIN\" ").append(args).append(" --daemonize no >> \"$LOGF\" 2>&1 < /dev/null & echo $! > \"$PIDF\"; ")
                      .append("fi");
                }
            }
            case MYSQL -> {
                sb.append("if [ -d /run/systemd/system ] && (systemctl start mysql >> \"$LOGF\" 2>&1 || systemctl start mysqld >> \"$LOGF\" 2>&1 || systemctl start mariadb >> \"$LOGF\" 2>&1); then ")
                  .append("echo \"[").append(now).append("] systemd 已启动 MySQL\" >> \"$LOGF\"; ")
                  .append("elif service mysql start >> \"$LOGF\" 2>&1 || service mysqld start >> \"$LOGF\" 2>&1 || service mariadb start >> \"$LOGF\" 2>&1; then ")
                  .append("echo \"[").append(now).append("] service 已启动 MySQL\" >> \"$LOGF\"; ")
                  .append("else ")
                  .append("MBIN=").append(shellQuote(path)).append("; [ ! -x \"$MBIN\" ] && MBIN=$(command -v mysqld 2>/dev/null || echo /usr/sbin/mysqld); ")
                  .append("nohup \"$MBIN\" ").append(args).append(" >> \"$LOGF\" 2>&1 < /dev/null & echo $! > \"$PIDF\"; ")
                  .append("fi");
            }
            case NGINX -> {
                sb.append("if [ -d /run/systemd/system ] && systemctl start nginx >> \"$LOGF\" 2>&1; then ")
                  .append("echo \"[").append(now).append("] systemd 已启动 Nginx\" >> \"$LOGF\"; ")
                  .append("else ")
                  .append("NBIN=").append(shellQuote(path)).append("; [ ! -x \"$NBIN\" ] && NBIN=$(command -v nginx 2>/dev/null || echo /usr/sbin/nginx); ")
                  .append("\"$NBIN\" ").append(args).append(" >> \"$LOGF\" 2>&1 || true; ")
                  .append("fi");
            }
        }
        return sb.toString();
    }

    private String buildStopScript(ManagedApp app, String pid) {
        String logExpr = resolveLogFileExpr(app);
        String pidExpr = "\"$HOME/.connectsphere/pids/" + sanitizeId(app.getId()) + ".pid\"";
        String now = TS_FMT.format(LocalDateTime.now());

        StringBuilder sb = new StringBuilder();
        sb.append(ENV_BOOTSTRAP);
        sb.append("LOGF=").append(logExpr).append("; ");
        sb.append("PIDF=").append(pidExpr).append("; ");

        switch (app.getCategory()) {
            case REDIS -> sb.append("if [ -d /run/systemd/system ]; then systemctl stop redis-server 2>/dev/null || systemctl stop redis 2>/dev/null || true; fi; ");
            case MYSQL -> sb.append("if [ -d /run/systemd/system ]; then systemctl stop mysql 2>/dev/null || systemctl stop mysqld 2>/dev/null || systemctl stop mariadb 2>/dev/null || true; ")
                            .append("else service mysql stop 2>/dev/null || service mariadb stop 2>/dev/null || true; fi; ");
            case NGINX -> sb.append("if [ -d /run/systemd/system ]; then systemctl stop nginx 2>/dev/null || true; fi; ")
                            .append("nginx -s quit 2>/dev/null || true; ");
            default -> { }
        }

        if (pid != null && pid.matches("\\d+")) {
            sb.append("if kill -0 ").append(pid).append(" 2>/dev/null; then ")
              .append("kill -15 ").append(pid).append(" 2>/dev/null || true; ")
              .append("for i in 1 2 3 4 5 6; do kill -0 ").append(pid).append(" 2>/dev/null || break; sleep 0.3; done; ")
              .append("kill -0 ").append(pid).append(" 2>/dev/null && kill -9 ").append(pid).append(" 2>/dev/null || true; ")
              .append("fi; ");
        }
        sb.append("rm -f \"$PIDF\"; ");
        sb.append("[ -d \"$(dirname \"$LOGF\")\" ] && echo \"[").append(now)
          .append("] [ConnectSphere] 已停止 ").append(escapeDoubleQuotes(app.getName())).append("\" >> \"$LOGF\" || true");
        return sb.toString();
    }

    private ProcInfo matchProcess(ManagedApp app,
                                  String recordedPid,
                                  List<ProcInfo> procs,
                                  Map<String, ProcInfo> procByPid) {
        String path = app.getPath().trim();
        String base = basename(path);

        // 1. Check recorded PID file first
        if (recordedPid != null && procByPid.containsKey(recordedPid)) {
            ProcInfo p = procByPid.get(recordedPid);
            if (!p.args.contains("ps -eo")) {
                return p;
            }
        }

        // 2. Category-specific accurate process matching
        switch (app.getCategory()) {
            case JAR -> {
                for (ProcInfo p : procs) {
                    if (p.args.contains("java") && (p.args.contains(path) || p.args.contains(" " + base) || p.args.endsWith("/" + base))) {
                        return p;
                    }
                }
            }
            case SHELL -> {
                for (ProcInfo p : procs) {
                    if ((p.args.contains("sh ") || p.args.contains("bash ")) && (p.args.contains(path) || p.args.contains(base))) {
                        return p;
                    }
                }
            }
            case PYTHON -> {
                for (ProcInfo p : procs) {
                    if (p.args.contains("python") && (p.args.contains(path) || p.args.contains(base))) {
                        return p;
                    }
                }
            }
            case REDIS -> {
                for (ProcInfo p : procs) {
                    if (p.args.contains("redis-server")) {
                        return p;
                    }
                }
            }
            case MYSQL -> {
                for (ProcInfo p : procs) {
                    if (p.args.contains("mysqld") || p.args.contains("mariadbd")) {
                        if (!p.args.contains("mysqld_safe")) {
                            return p;
                        }
                    }
                }
            }
            case NGINX -> {
                ProcInfo master = null;
                long totalNginxRss = 0;
                for (ProcInfo p : procs) {
                    if (p.args.contains("nginx: master process") || p.args.startsWith("nginx:") || p.args.endsWith("/nginx")) {
                        totalNginxRss += p.rssKb;
                        if (master == null || p.args.contains("master process")) {
                            master = p;
                        }
                    } else if (p.args.contains("nginx: worker process")) {
                        totalNginxRss += p.rssKb;
                    }
                }
                if (master != null) {
                    return new ProcInfo(master.pid, totalNginxRss > 0 ? totalNginxRss : master.rssKb, master.args);
                }
            }
        }
        return null;
    }

    private ManagedApp findRequiredApp(SshProfile server, String appId) {
        return server.getManagedApps().stream()
                .filter(a -> a.getId().equals(appId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("未找到指定的程序或服务条目"));
    }

    private String resolveLogFileExpr(ManagedApp app) {
        if (app.getLogPath() != null && !app.getLogPath().isBlank()) {
            return shellQuote(app.getLogPath().trim());
        }
        return "\"$HOME/.connectsphere/logs/" + sanitizeId(app.getId()) + ".log\"";
    }

    private static String sanitizeId(String id) {
        return id.replaceAll("[^a-zA-Z0-9_-]", "");
    }

    private static String dirname(String path) {
        if (path == null || path.isEmpty()) return ".";
        int idx = path.lastIndexOf('/');
        if (idx < 0) return ".";
        if (idx == 0) return "/";
        return path.substring(0, idx);
    }

    private static String basename(String path) {
        if (path == null || path.isEmpty()) return "";
        int idx = path.lastIndexOf('/');
        return idx >= 0 ? path.substring(idx + 1) : path;
    }

    public static String shellQuote(String s) {
        if (s == null) return "''";
        return "'" + s.replace("'", "'\"'\"'") + "'";
    }

    private static String escapeDoubleQuotes(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$").replace("`", "\\`");
    }

    public static String formatRssKb(long rssKb) {
        if (rssKb < 1024) {
            return rssKb + " KB";
        }
        double mb = rssKb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.ROOT, "%.1f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.ROOT, "%.2f GB", gb);
    }

    private void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
