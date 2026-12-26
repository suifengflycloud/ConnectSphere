import type {
  ApiResponse,
  DirectoryListing,
  ManagedAppForm,
  ManagedAppStatus,
  ServerStatus,
  SshProfileForm,
  SshProfileView,
} from '../types/api';

async function request<T>(url: string, options?: RequestInit): Promise<T> {
  const res = await fetch(url, {
    headers: {
      ...(options?.body instanceof FormData ? {} : { 'Content-Type': 'application/json' }),
      ...(options?.headers || {}),
    },
    ...options,
  });

  const json = (await res.json()) as ApiResponse<T>;
  if (!res.ok || !json.success) {
    throw new Error(json.message || `请求失败 (${res.status})`);
  }
  return json.data;
}

export const api = {
  // Servers & Vault
  listServers: () => request<SshProfileView[]>('/api/servers'),

  createServer: (payload: SshProfileForm) =>
    request<SshProfileView>('/api/servers', {
      method: 'POST',
      body: JSON.stringify(payload),
    }),

  updateServer: (id: string, payload: SshProfileForm) =>
    request<SshProfileView>(`/api/servers/${encodeURIComponent(id)}`, {
      method: 'PUT',
      body: JSON.stringify(payload),
    }),

  deleteServer: (id: string) =>
    request<void>(`/api/servers/${encodeURIComponent(id)}`, {
      method: 'DELETE',
    }),

  connectServer: (id: string, credentials?: { password?: string; privateKey?: string; passphrase?: string }) =>
    request<SshProfileView>(`/api/servers/${encodeURIComponent(id)}/connect`, {
      method: 'POST',
      body: JSON.stringify(credentials || {}),
    }),

  disconnectServer: (id: string) =>
    request<SshProfileView>(`/api/servers/${encodeURIComponent(id)}/disconnect`, {
      method: 'POST',
    }),

  exportVault: async (password: string): Promise<void> => {
    const res = await fetch('/api/vault/export', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ password }),
    });
    if (!res.ok) {
      let msg = '导出配置失败';
      try {
        const err = await res.json();
        msg = err.message || msg;
      } catch {
        // ignore
      }
      throw new Error(msg);
    }
    const blob = await res.blob();
    const disposition = res.headers.get('Content-Disposition') || '';
    const match = disposition.match(/filename="([^"]+)"/);
    const filename = match ? match[1] : 'connectsphere-backup.csphere';
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  },

  importVault: (file: File, password: string, replaceAll = false) => {
    const form = new FormData();
    form.append('file', file);
    form.append('password', password);
    form.append('replaceAll', String(replaceAll));
    return request<{ importedCount: number }>('/api/vault/import', {
      method: 'POST',
      body: form,
    });
  },

  // Categorized Programs / Scripts / Services
  listApps: (serverId: string, autoDiscover = true) =>
    request<ManagedAppStatus[]>(
      `/api/servers/${encodeURIComponent(serverId)}/apps?autoDiscover=${autoDiscover}`
    ),

  saveApp: (serverId: string, app: ManagedAppForm) =>
    request<ManagedAppStatus>(`/api/servers/${encodeURIComponent(serverId)}/apps`, {
      method: 'POST',
      body: JSON.stringify(app),
    }),

  updateApp: (serverId: string, appId: string, app: ManagedAppForm) =>
    request<ManagedAppStatus>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/${encodeURIComponent(appId)}`,
      {
        method: 'PUT',
        body: JSON.stringify(app),
      }
    ),

  deleteApp: (serverId: string, appId: string) =>
    request<void>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/${encodeURIComponent(appId)}`,
      { method: 'DELETE' }
    ),

  discoverApps: (serverId: string) =>
    request<{ discoveredCount: number; apps: ManagedAppStatus[] }>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/discover`,
      { method: 'POST' }
    ),

  startApp: (serverId: string, appId: string, mode: 'BACKGROUND' | 'FOREGROUND', args?: string) =>
    request<{ mode: string; command?: string; sentToTerminal?: boolean; status?: ManagedAppStatus; alreadyRunning?: boolean }>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/${encodeURIComponent(appId)}/start`,
      {
        method: 'POST',
        body: JSON.stringify({ mode, ...(args !== undefined ? { args } : {}) }),
      }
    ),

  stopApp: (serverId: string, appId: string) =>
    request<ManagedAppStatus>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/${encodeURIComponent(appId)}/stop`,
      { method: 'POST' }
    ),

  restartApp: (serverId: string, appId: string) =>
    request<ManagedAppStatus>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/${encodeURIComponent(appId)}/restart`,
      { method: 'POST' }
    ),

  getAppLogs: (serverId: string, appId: string, lines = 250, keyword = '') =>
    request<string[]>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/${encodeURIComponent(appId)}/logs?lines=${lines}&keyword=${encodeURIComponent(keyword)}`
    ),

  clearAppLogs: (serverId: string, appId: string) =>
    request<void>(
      `/api/servers/${encodeURIComponent(serverId)}/apps/${encodeURIComponent(appId)}/logs/clear`,
      { method: 'POST' }
    ),

  // SFTP Remote File Management & Online Editor
  listFiles: (serverId: string, path?: string) =>
    request<DirectoryListing>(
      `/api/servers/${encodeURIComponent(serverId)}/files${path ? `?path=${encodeURIComponent(path)}` : ''}`
    ),

  uploadFile: (serverId: string, path: string, file: File) => {
    const form = new FormData();
    form.append('path', path);
    form.append('file', file);
    return request<{ remotePath: string; runnableCategory: string }>(
      `/api/servers/${encodeURIComponent(serverId)}/files/upload`,
      {
        method: 'POST',
        body: form,
      }
    );
  },

  downloadFileUrl: (serverId: string, path: string) =>
    `/api/servers/${encodeURIComponent(serverId)}/files/download?path=${encodeURIComponent(path)}`,

  readFileContent: (serverId: string, path: string) =>
    request<{ path: string; content: string }>(
      `/api/servers/${encodeURIComponent(serverId)}/files/content?path=${encodeURIComponent(path)}`
    ),

  saveFileContent: (serverId: string, path: string, content: string) =>
    request<void>(`/api/servers/${encodeURIComponent(serverId)}/files/content`, {
      method: 'PUT',
      body: JSON.stringify({ path, content }),
    }),

  createDirectory: (serverId: string, path: string) =>
    request<void>(`/api/servers/${encodeURIComponent(serverId)}/files/mkdir`, {
      method: 'POST',
      body: JSON.stringify({ path }),
    }),

  deleteFile: (serverId: string, path: string) =>
    request<void>(
      `/api/servers/${encodeURIComponent(serverId)}/files?path=${encodeURIComponent(path)}`,
      { method: 'DELETE' }
    ),

  // Server Status
  getServerStatus: (serverId: string) =>
    request<ServerStatus>(`/api/servers/${encodeURIComponent(serverId)}/status`),
};
