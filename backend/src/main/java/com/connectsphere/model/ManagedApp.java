package com.connectsphere.model;

public class ManagedApp {

    private String id;
    private AppCategory category;
    private String name;
    private String path;
    private String args;
    private String logPath;

    public ManagedApp() {
    }

    public ManagedApp(String id, AppCategory category, String name, String path, String args, String logPath) {
        this.id = id;
        this.category = category;
        this.name = name;
        this.path = path;
        this.args = args;
        this.logPath = logPath;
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
}
