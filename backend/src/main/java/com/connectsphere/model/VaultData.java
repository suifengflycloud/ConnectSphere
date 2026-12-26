package com.connectsphere.model;

import java.util.ArrayList;
import java.util.List;

public class VaultData {

    private int version = 1;
    private List<SshProfile> servers = new ArrayList<>();

    public int getVersion() {
        return version;
    }

    public void setVersion(int version) {
        this.version = version;
    }

    public List<SshProfile> getServers() {
        if (servers == null) {
            servers = new ArrayList<>();
        }
        return servers;
    }

    public void setServers(List<SshProfile> servers) {
        this.servers = servers != null ? servers : new ArrayList<>();
    }
}
