package com.connectsphere.model;

public class ServerStatusDto {

    private String freeMemory;
    private String totalMemory;
    private double memoryUsedPercent;
    private String cpuUsage;
    private double cpuUsageValue;
    private String diskFree;
    private String diskTotal;
    private double diskUsedPercent;
    private String osVersion;

    private String jdkVersion;
    private String pythonVersion;
    private String redisVersion;
    private String nginxVersion;
    private String mysqlVersion;

    public String getFreeMemory() {
        return freeMemory;
    }

    public void setFreeMemory(String freeMemory) {
        this.freeMemory = freeMemory;
    }

    public String getTotalMemory() {
        return totalMemory;
    }

    public void setTotalMemory(String totalMemory) {
        this.totalMemory = totalMemory;
    }

    public double getMemoryUsedPercent() {
        return memoryUsedPercent;
    }

    public void setMemoryUsedPercent(double memoryUsedPercent) {
        this.memoryUsedPercent = memoryUsedPercent;
    }

    public String getCpuUsage() {
        return cpuUsage;
    }

    public void setCpuUsage(String cpuUsage) {
        this.cpuUsage = cpuUsage;
    }

    public double getCpuUsageValue() {
        return cpuUsageValue;
    }

    public void setCpuUsageValue(double cpuUsageValue) {
        this.cpuUsageValue = cpuUsageValue;
    }

    public String getDiskFree() {
        return diskFree;
    }

    public void setDiskFree(String diskFree) {
        this.diskFree = diskFree;
    }

    public String getDiskTotal() {
        return diskTotal;
    }

    public void setDiskTotal(String diskTotal) {
        this.diskTotal = diskTotal;
    }

    public double getDiskUsedPercent() {
        return diskUsedPercent;
    }

    public void setDiskUsedPercent(double diskUsedPercent) {
        this.diskUsedPercent = diskUsedPercent;
    }

    public String getOsVersion() {
        return osVersion;
    }

    public void setOsVersion(String osVersion) {
        this.osVersion = osVersion;
    }

    public String getJdkVersion() {
        return jdkVersion;
    }

    public void setJdkVersion(String jdkVersion) {
        this.jdkVersion = jdkVersion;
    }

    public String getPythonVersion() {
        return pythonVersion;
    }

    public void setPythonVersion(String pythonVersion) {
        this.pythonVersion = pythonVersion;
    }

    public String getRedisVersion() {
        return redisVersion;
    }

    public void setRedisVersion(String redisVersion) {
        this.redisVersion = redisVersion;
    }

    public String getNginxVersion() {
        return nginxVersion;
    }

    public void setNginxVersion(String nginxVersion) {
        this.nginxVersion = nginxVersion;
    }

    public String getMysqlVersion() {
        return mysqlVersion;
    }

    public void setMysqlVersion(String mysqlVersion) {
        this.mysqlVersion = mysqlVersion;
    }
}
