package com.connectsphere.model;

public class ManagedAppStatusDto {

    private String id;
    private AppCategory category;
    private String name;
    private String path;
    private String args;
    private String logPath;
    private String pid;
    private String memory;
    private boolean running;

    public static ManagedAppStatusDto from(ManagedApp app, boolean running, String pid, String memory) {
        ManagedAppStatusDto dto = new ManagedAppStatusDto();
        dto.setId(app.getId());
        dto.setCategory(app.getCategory());
        dto.setName(app.getName());
        dto.setPath(app.getPath());
        dto.setArgs(app.getArgs());
        dto.setLogPath(app.getLogPath());
        dto.setRunning(running);
        dto.setPid(running && pid != null ? pid : "--");
        dto.setMemory(running && memory != null ? memory : "--");
        return dto;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public AppCategory getCategory() {
        return category;
    }

    public void setCategory(AppCategory category) {
        this.category = category;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getArgs() {
        return args;
    }

    public void setArgs(String args) {
        this.args = args;
    }

    public String getLogPath() {
        return logPath;
    }

    public void setLogPath(String logPath) {
        this.logPath = logPath;
    }

    public String getPid() {
        return pid;
    }

    public void setPid(String pid) {
        this.pid = pid;
    }

    public String getMemory() {
        return memory;
    }

    public void setMemory(String memory) {
        this.memory = memory;
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }
}
