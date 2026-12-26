package com.connectsphere.model;

public class SshProfileViewDto {

    private String id;
    private String name;
    private String host;
    private int port;
    private String username;
    private String authType;
    private boolean rememberCredential;
    private boolean hasSavedCredential;
    private boolean connected;

    public static SshProfileViewDto from(SshProfile p, boolean connected) {
        SshProfileViewDto dto = new SshProfileViewDto();
        dto.setId(p.getId());
        dto.setName(p.getName());
        dto.setHost(p.getHost());
        dto.setPort(p.getPort());
        dto.setUsername(p.getUsername());
        dto.setAuthType(p.getAuthType());
        dto.setRememberCredential(p.isRememberCredential());
        boolean saved = (p.getPassword() != null && !p.getPassword().isEmpty())
                || (p.getPrivateKey() != null && !p.getPrivateKey().isEmpty());
        dto.setHasSavedCredential(saved);
        dto.setConnected(connected);
        return dto;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getAuthType() {
        return authType;
    }

    public void setAuthType(String authType) {
        this.authType = authType;
    }

    public boolean isRememberCredential() {
        return rememberCredential;
    }

    public void setRememberCredential(boolean rememberCredential) {
        this.rememberCredential = rememberCredential;
    }

    public boolean isHasSavedCredential() {
        return hasSavedCredential;
    }

    public void setHasSavedCredential(boolean hasSavedCredential) {
        this.hasSavedCredential = hasSavedCredential;
    }

    public boolean isConnected() {
        return connected;
    }

    public void setConnected(boolean connected) {
        this.connected = connected;
    }
}
