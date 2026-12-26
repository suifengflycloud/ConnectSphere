package com.connectsphere.model;

import java.util.ArrayList;
import java.util.List;

public class SshProfile {

    private String id;
    private String name;
    private String host;
    private int port = 22;
    private String username;
    private String authType = "PASSWORD"; // PASSWORD or PRIVATE_KEY
    private String password;
    private String privateKey;
    private String passphrase;
    private boolean rememberCredential = true;
    private List<ManagedApp> managedApps = new ArrayList<>();

    public SshProfile() {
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

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getPrivateKey() {
        return privateKey;
    }

    public void setPrivateKey(String privateKey) {
        this.privateKey = privateKey;
    }

    public String getPassphrase() {
        return passphrase;
    }

    public void setPassphrase(String passphrase) {
        this.passphrase = passphrase;
    }

    public boolean isRememberCredential() {
        return rememberCredential;
    }

    public void setRememberCredential(boolean rememberCredential) {
        this.rememberCredential = rememberCredential;
    }

    public List<ManagedApp> getManagedApps() {
        if (managedApps == null) {
            managedApps = new ArrayList<>();
        }
        return managedApps;
    }

    public void setManagedApps(List<ManagedApp> managedApps) {
        this.managedApps = managedApps != null ? managedApps : new ArrayList<>();
    }
}
