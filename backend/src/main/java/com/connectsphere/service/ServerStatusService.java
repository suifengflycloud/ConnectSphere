package com.connectsphere.service;

import com.connectsphere.model.ServerStatusDto;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ServerStatusService {

    private static final String NOT_INSTALLED = "未安装";

    private static final String PROBE_SCRIPT = """
            export PATH="$PATH:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:/usr/local/nginx/sbin:/usr/local/mysql/bin:/usr/local/redis/bin"
            [ -f /etc/profile ] && . /etc/profile >/dev/null 2>&1 || true
            [ -f ~/.bash_profile ] && . ~/.bash_profile >/dev/null 2>&1 || true
            [ -f ~/.bashrc ] && . ~/.bashrc >/dev/null 2>&1 || true

            # 1. CPU sampling over 200ms from /proc/stat
            CPU1=$(grep '^cpu ' /proc/stat 2>/dev/null || true)
            sleep 0.2
            CPU2=$(grep '^cpu ' /proc/stat 2>/dev/null || true)
            echo "CPU1:$CPU1"
            echo "CPU2:$CPU2"

            # 2. Memory from /proc/meminfo (in kB)
            MEM_TOTAL=$(awk '/^MemTotal:/ {print $2}' /proc/meminfo 2>/dev/null || echo 0)
            MEM_AVAIL=$(awk '/^MemAvailable:/ {print $2}' /proc/meminfo 2>/dev/null || echo "")
            if [ -z "$MEM_AVAIL" ]; then
              MEM_AVAIL=$(awk '/^MemFree:/ {f=$2} /^Buffers:/ {b=$2} /^Cached:/ {c=$2} END {print f+b+c}' /proc/meminfo 2>/dev/null || echo 0)
            fi
            echo "MEM:$MEM_TOTAL:$MEM_AVAIL"

            # 3. Disk remaining space on root / (in 1K blocks, POSIX format)
            DISK_LINE=$(df -kP / 2>/dev/null | awk 'NR==2 {print $2 ":" $4}')
            echo "DISK:$DISK_LINE"

            # 4. OS Version
            OS_VER=""
            if [ -f /etc/os-release ]; then
              OS_VER=$(. /etc/os-release && echo "$PRETTY_NAME")
            elif [ -f /etc/redhat-release ]; then
              OS_VER=$(cat /etc/redhat-release)
            fi
            KERNEL=$(uname -sr 2>/dev/null || true)
            ARCH=$(uname -m 2>/dev/null || true)
            echo "OS:${OS_VER} (${KERNEL} ${ARCH})"

            # 5. JDK Version
            JAVA_BIN=$(command -v java 2>/dev/null || ([ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/java" ] && echo "$JAVA_HOME/bin/java") || ls /usr/lib/jvm/*/bin/java 2>/dev/null | head -n 1 || true)
            if [ -n "$JAVA_BIN" ] && [ -x "$JAVA_BIN" ]; then
              echo "JDK:$("$JAVA_BIN" -version 2>&1 | head -n 1)"
            else
              echo "JDK:NONE"
            fi

            # 6. Python Version
            PY_BIN=$(command -v python3 2>/dev/null || command -v python 2>/dev/null || true)
            if [ -n "$PY_BIN" ] && [ -x "$PY_BIN" ]; then
              echo "PYTHON:$("$PY_BIN" --version 2>&1 | head -n 1)"
            else
              echo "PYTHON:NONE"
            fi

            # 7. Redis Version
            REDIS_BIN=$(command -v redis-server 2>/dev/null || ([ -x /usr/bin/redis-server ] && echo /usr/bin/redis-server) || ([ -x /usr/local/bin/redis-server ] && echo /usr/local/bin/redis-server) || true)
            if [ -n "$REDIS_BIN" ] && [ -x "$REDIS_BIN" ]; then
              echo "REDIS:$("$REDIS_BIN" --version 2>&1 | head -n 1)"
            else
              echo "REDIS:NONE"
            fi

            # 8. Nginx Version
            NGINX_BIN=$(command -v nginx 2>/dev/null || ([ -x /usr/sbin/nginx ] && echo /usr/sbin/nginx) || ([ -x /usr/local/nginx/sbin/nginx ] && echo /usr/local/nginx/sbin/nginx) || true)
            if [ -n "$NGINX_BIN" ] && [ -x "$NGINX_BIN" ]; then
              echo "NGINX:$("$NGINX_BIN" -v 2>&1 | head -n 1)"
            else
              echo "NGINX:NONE"
            fi

            # 9. MySQL Version
            MYSQL_BIN=$(command -v mysqld 2>/dev/null || command -v mysql 2>/dev/null || ([ -x /usr/sbin/mysqld ] && echo /usr/sbin/mysqld) || ([ -x /usr/local/mysql/bin/mysqld ] && echo /usr/local/mysql/bin/mysqld) || ([ -x /usr/local/mysql/bin/mysql ] && echo /usr/local/mysql/bin/mysql) || true)
            if [ -n "$MYSQL_BIN" ] && [ -x "$MYSQL_BIN" ]; then
              echo "MYSQL:$("$MYSQL_BIN" --version 2>&1 | head -n 1)"
            else
              echo "MYSQL:NONE"
            fi
            """;

    private final SshSessionManager sshSessionManager;

    public ServerStatusService(SshSessionManager sshSessionManager) {
        this.sshSessionManager = sshSessionManager;
    }

    public ServerStatusDto inspectServerStatus(String serverId) {
        SshSessionManager.ExecResult res = sshSessionManager.exec(serverId, PROBE_SCRIPT, 20);
        Map<String, String> kv = new HashMap<>();
        for (String raw : res.stdout().split("\r?\n")) {
            int idx = raw.indexOf(':');
            if (idx > 0) {
                String key = raw.substring(0, idx).trim();
                String val = raw.substring(idx + 1).trim();
                kv.put(key, val);
            }
        }

        ServerStatusDto dto = new ServerStatusDto();

        // CPU
        double cpuPct = computeCpuUsage(kv.get("CPU1"), kv.get("CPU2"));
        dto.setCpuUsageValue(Math.round(cpuPct * 10.0) / 10.0);
        dto.setCpuUsage(String.format(Locale.ROOT, "%.1f%%", cpuPct));

        // Memory
        String memStr = kv.getOrDefault("MEM", "0:0");
        String[] memParts = memStr.split(":");
        long totalKb = parseLongSafe(memParts.length > 0 ? memParts[0] : "0");
        long availKb = parseLongSafe(memParts.length > 1 ? memParts[1] : "0");
        dto.setFreeMemory(formatKbToHuman(availKb));
        dto.setTotalMemory(formatKbToHuman(totalKb));
        if (totalKb > 0) {
            double usedPct = ((double) (totalKb - availKb) / totalKb) * 100.0;
            dto.setMemoryUsedPercent(Math.max(0, Math.min(100, Math.round(usedPct * 10.0) / 10.0)));
        }

        // Disk
        String diskStr = kv.getOrDefault("DISK", "0:0");
        String[] diskParts = diskStr.split(":");
        long diskTotalKb = parseLongSafe(diskParts.length > 0 ? diskParts[0] : "0");
        long diskAvailKb = parseLongSafe(diskParts.length > 1 ? diskParts[1] : "0");
        dto.setDiskFree(formatKbToHuman(diskAvailKb));
        dto.setDiskTotal(formatKbToHuman(diskTotalKb));
        if (diskTotalKb > 0) {
            double diskUsedPct = ((double) (diskTotalKb - diskAvailKb) / diskTotalKb) * 100.0;
            dto.setDiskUsedPercent(Math.max(0, Math.min(100, Math.round(diskUsedPct * 10.0) / 10.0)));
        }

        // OS
        String os = kv.getOrDefault("OS", "").trim();
        dto.setOsVersion(os.isEmpty() || "()".equals(os) ? "Linux" : os);

        // Environment & Service Versions (Rule: show version if installed, otherwise "未安装")
        dto.setJdkVersion(cleanJdkVersion(kv.get("JDK")));
        dto.setPythonVersion(cleanVersion(kv.get("PYTHON"), Pattern.compile("(?i)python\\s+([0-9][0-9A-Za-z._+-]*)")));
        dto.setRedisVersion(cleanVersion(kv.get("REDIS"), Pattern.compile("v=([0-9][0-9A-Za-z._+-]*)|([0-9]+\\.[0-9]+\\.[0-9]+)")));
        dto.setNginxVersion(cleanVersion(kv.get("NGINX"), Pattern.compile("nginx/([0-9][0-9A-Za-z._+-]*)")));
        dto.setMysqlVersion(cleanMysqlVersion(kv.get("MYSQL")));

        return dto;
    }

    private double computeCpuUsage(String cpu1, String cpu2) {
        long[] s1 = parseProcStatCpu(cpu1);
        long[] s2 = parseProcStatCpu(cpu2);
        if (s1 == null || s2 == null) {
            return 0.0;
        }
        long totalDelta = s2[0] - s1[0];
        long idleDelta = s2[1] - s1[1];
        if (totalDelta <= 0) {
            return 0.0;
        }
        double busy = (double) (totalDelta - idleDelta) / totalDelta * 100.0;
        return Math.max(0.0, Math.min(100.0, busy));
    }

    private long[] parseProcStatCpu(String line) {
        if (line == null || line.isBlank()) return null;
        String[] parts = line.trim().split("\\s+");
        if (parts.length < 5) return null;
        long total = 0;
        long idle = 0;
        for (int i = 1; i < parts.length; i++) {
            long val = parseLongSafe(parts[i]);
            total += val;
            if (i == 4 || i == 5) { // idle + iowait
                idle += val;
            }
        }
        return new long[]{total, idle};
    }

    private String cleanJdkVersion(String raw) {
        if (raw == null || raw.isBlank() || "NONE".equals(raw)) {
            return NOT_INSTALLED;
        }
        Matcher m = Pattern.compile("\"([^\"]+)\"").matcher(raw);
        if (m.find()) {
            String ver = m.group(1);
            if (raw.toLowerCase(Locale.ROOT).contains("openjdk")) {
                return "OpenJDK " + ver;
            }
            return ver;
        }
        return raw;
    }

    private String cleanMysqlVersion(String raw) {
        if (raw == null || raw.isBlank() || "NONE".equals(raw)) {
            return NOT_INSTALLED;
        }
        Matcher m = Pattern.compile("(?i)(?:Ver|Distrib)\\s+([0-9]+\\.[0-9]+\\.[0-9A-Za-z._+-]*)").matcher(raw);
        if (m.find()) {
            String ver = m.group(1);
            if (raw.toLowerCase(Locale.ROOT).contains("mariadb")) {
                return "MariaDB " + ver;
            }
            return ver;
        }
        Matcher fallback = Pattern.compile("([0-9]+\\.[0-9]+\\.[0-9]+)").matcher(raw);
        if (fallback.find()) {
            return fallback.group(1);
        }
        return raw;
    }

    private String cleanVersion(String raw, Pattern pattern) {
        if (raw == null || raw.isBlank() || "NONE".equals(raw)) {
            return NOT_INSTALLED;
        }
        Matcher m = pattern.matcher(raw);
        if (m.find()) {
            for (int i = 1; i <= m.groupCount(); i++) {
                if (m.group(i) != null && !m.group(i).isBlank()) {
                    return m.group(i);
                }
            }
        }
        return raw;
    }

    private long parseLongSafe(String s) {
        if (s == null) return 0L;
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private String formatKbToHuman(long kb) {
        if (kb <= 0) return "0 MB";
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.ROOT, "%.0f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.ROOT, "%.2f GB", gb);
    }
}
