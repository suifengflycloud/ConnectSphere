export type AppCategory = 'JAR' | 'SHELL' | 'PYTHON' | 'REDIS' | 'MYSQL' | 'NGINX';

export interface ApiResponse<T> {
  success: boolean;
  message: string;
  data: T;
}

export interface SshProfileView {
  id: string;
  name: string;
  host: string;
  port: number;
  username: string;
  authType: 'PASSWORD' | 'PRIVATE_KEY';
  rememberCredential: boolean;
  hasSavedCredential: boolean;
  connected: boolean;
}

export interface SshProfileForm {
  id?: string;
  name: string;
  host: string;
  port: number;
  username: string;
  authType: 'PASSWORD' | 'PRIVATE_KEY';
  password?: string;
  privateKey?: string;
  passphrase?: string;
  rememberCredential: boolean;
  connectNow?: boolean;
}

export interface ManagedAppStatus {
  id: string;
  category: AppCategory;
  name: string;
  path: string;
  args?: string;
  logPath?: string;
  pid: string;
  memory: string;
  running: boolean;
}

export interface ManagedAppForm {
  id?: string;
  category: AppCategory;
  name: string;
  path: string;
  args?: string;
  logPath?: string;
}

export interface RemoteFileItem {
  name: string;
  path: string;
  dir: boolean;
  size: number;
  sizeDisplay: string;
  modifiedTime: string;
  permissions: string;
  editable: boolean;
  runnableCategory?: AppCategory | null;
}

export interface DirectoryListing {
  currentPath: string;
  parentPath: string;
  items: RemoteFileItem[];
}

export interface ServerStatus {
  freeMemory: string;
  totalMemory: string;
  memoryUsedPercent: number;
  cpuUsage: string;
  cpuUsageValue: number;
  diskFree: string;
  diskTotal: string;
  diskUsedPercent: number;
  osVersion: string;
  jdkVersion: string;
  pythonVersion: string;
  redisVersion: string;
  nginxVersion: string;
  mysqlVersion: string;
}
