<template>
  <div class="app-shell">
    <!-- Toast Notification -->
    <div v-if="toast" class="toast" :class="toast.type">
      <span>{{ toast.message }}</span>
      <button class="btn btn-sm" style="padding: 1px 6px;" @click="toast = null">×</button>
    </div>

    <!-- Left Sidebar: SSH Connections & Local Encrypted Config Import/Export -->
    <aside class="sidebar">
      <div style="display: flex; flex-direction: column; min-height: 0; flex: 1;">
        <div class="brand-bar">
          <div class="brand-logo">CS</div>
          <span class="brand-name">ConnectSphere</span>
          <span class="brand-tag">v1.0</span>
        </div>

        <div class="sidebar-body">
          <button class="btn btn-primary btn-block" @click="openNewConnectionModal">
            <span>＋</span>
            <span>新建连接</span>
          </button>

          <div class="section-caption">已保存连接</div>

          <div v-if="servers.length === 0" class="empty-state" style="padding: 24px 8px;">
            暂无服务器连接，请点击上方「新建连接」或底部「导入配置」
          </div>

          <div v-else class="server-list">
            <div
              v-for="srv in servers"
              :key="srv.id"
              class="server-item"
              :class="{ active: activeServerId === srv.id }"
              @click="selectServer(srv)"
            >
              <div class="server-item-main">
                <span class="status-dot" :class="{ online: srv.connected }"></span>
                <div class="server-item-text">
                  <div class="server-item-name">{{ srv.name }}</div>
                  <div class="server-item-host">{{ srv.host }}</div>
                </div>
              </div>
              <div class="server-item-right">
                <span
                  class="badge"
                  :class="srv.connected ? 'badge-running' : 'badge-stopped'"
                  style="padding: 1px 7px; font-size: 11px;"
                >
                  {{ srv.connected ? '已连接' : '未连接' }}
                </span>
              </div>
            </div>
          </div>
        </div>
      </div>

      <div class="sidebar-footer">
        <button class="btn btn-sm" @click="openImportModal">导入配置</button>
        <button class="btn btn-sm" @click="openExportModal">导出配置</button>
      </div>
    </aside>

    <!-- Main Workspace -->
    <main class="workspace">
      <template v-if="activeServer">
        <!-- Top Bar: Server Info + 4 Main Tabs -->
        <header class="topbar">
          <div class="topbar-server">
            <h1 class="topbar-title">{{ activeServer.name }} ({{ activeServer.host }})</h1>
            <span
              class="badge"
              :class="activeServer.connected ? 'badge-running' : 'badge-stopped'"
            >
              <span class="badge-dot"></span>
              {{ connectingServer ? '连接中...' : activeServer.connected ? '已连接' : '未连接' }}
            </span>

            <button
              v-if="!activeServer.connected"
              class="btn btn-primary btn-sm"
              :disabled="connectingServer"
              @click="connectActiveServer"
            >
              连接
            </button>
            <button
              v-else
              class="btn btn-sm"
              @click="disconnectActiveServer"
            >
              断开
            </button>
            <button class="btn btn-sm" @click="openEditConnectionModal(activeServer)">
              编辑
            </button>
            <button class="btn btn-sm text-muted" @click="deleteActiveServer">
              删除
            </button>
          </div>

          <!-- 4 Main Navigation Tabs (Exact Order: 程序与脚本维护 | 远程文件管理 | SSH 终端 | 服务器状态) -->
          <nav class="main-nav">
            <button
              class="main-nav-tab"
              :class="{ active: mainTab === 'apps' }"
              @click="mainTab = 'apps'"
            >
              程序与脚本维护
            </button>
            <button
              class="main-nav-tab"
              :class="{ active: mainTab === 'files' }"
              @click="mainTab = 'files'"
            >
              远程文件管理
            </button>
            <button
              class="main-nav-tab"
              :class="{ active: mainTab === 'terminal' }"
              @click="mainTab = 'terminal'"
            >
              SSH 终端
            </button>
            <button
              class="main-nav-tab"
              :class="{ active: mainTab === 'status' }"
              @click="mainTab = 'status'"
            >
              服务器状态
            </button>
          </nav>
        </header>

        <!-- Disconnected Prompt -->
        <div v-if="!activeServer.connected" class="workspace-content">
          <div class="card empty-state" style="padding: 64px 24px;">
            <div style="font-size: 15px; font-weight: 600; color: var(--text-primary); margin-bottom: 8px;">
              当前未连接到 {{ activeServer.name }} ({{ activeServer.host }}:{{ activeServer.port }})
            </div>
            <div style="margin-bottom: 18px;">
              点击下方按钮建立并保持 SSH 长连接，即可管理程序服务、浏览编辑远程文件或使用终端。
            </div>
            <button
              class="btn btn-primary"
              :disabled="connectingServer"
              @click="connectActiveServer"
            >
              {{ connectingServer ? '正在建立 SSH 连接...' : '立即连接服务器' }}
            </button>
          </div>
        </div>

        <!-- Connected Workspace Views -->
        <div v-else class="workspace-content">
          <!-- TAB 1: Program, Script & Service Maintenance -->
          <div
            v-show="mainTab === 'apps'"
            style="display: flex; flex-direction: column; gap: 18px;"
          >
            <!-- Upper Card: 6 Categorized Tabs & Table -->
            <div class="card">
              <div class="subtab-bar">
                <div class="subtab-list">
                  <button
                    v-for="cat in categories"
                    :key="cat.key"
                    class="subtab-btn"
                    :class="{ active: activeCategory === cat.key }"
                    @click="switchCategory(cat.key)"
                  >
                    {{ cat.label }} ({{ countByCategory(cat.key) }})
                  </button>
                </div>

                <div class="subtab-actions">
                  <button
                    class="btn btn-sm"
                    :disabled="discoveringApps"
                    @click="runDiscoverApps"
                  >
                    {{ discoveringApps ? '扫描中...' : '扫描识别服务' }}
                  </button>
                  <button
                    class="btn btn-sm"
                    :disabled="loadingApps"
                    @click="loadApps(false)"
                  >
                    刷新
                  </button>
                  <button class="btn btn-sm btn-primary-outline" @click="openAddAppModal">
                    ＋ 添加{{ currentCategoryLabel }}
                  </button>
                </div>
              </div>

              <div class="table-wrap">
                <table class="data-table">
                  <thead>
                    <!-- JAR / Redis / MySQL / Nginx exact columns: 【名称、路径、PID、占用内存、状态、操作】 -->
                    <tr v-if="showsMemoryColumn">
                      <th>名称</th>
                      <th>路径</th>
                      <th>PID</th>
                      <th>占用内存</th>
                      <th>状态</th>
                      <th style="text-align: right;">操作</th>
                    </tr>
                    <!-- Shell / Python exact columns: 【名称、路径、PID、状态、操作】 -->
                    <tr v-else>
                      <th>名称</th>
                      <th>路径</th>
                      <th>PID</th>
                      <th>状态</th>
                      <th style="text-align: right;">操作</th>
                    </tr>
                  </thead>
                  <tbody>
                    <tr v-if="loadingApps && filteredApps.length === 0">
                      <td :colspan="showsMemoryColumn ? 6 : 5" class="empty-state">
                        正在加载并检测运行状态...
                      </td>
                    </tr>
                    <tr v-else-if="filteredApps.length === 0">
                      <td :colspan="showsMemoryColumn ? 6 : 5" class="empty-state">
                        当前分类暂无条目，可点击右上角「＋ 添加{{ currentCategoryLabel }}」或「扫描识别服务」
                      </td>
                    </tr>
                    <tr v-for="item in filteredApps" :key="item.id">
                      <td style="font-weight: 600;">{{ item.name }}</td>
                      <td class="mono text-muted">{{ item.path }}</td>
                      <td class="mono">{{ item.running ? item.pid : '--' }}</td>
                      <td v-if="showsMemoryColumn" class="mono">
                        {{ item.running ? item.memory : '--' }}
                      </td>
                      <td>
                        <span
                          class="badge"
                          :class="item.running ? 'badge-running' : 'badge-stopped'"
                        >
                          <span class="badge-dot"></span>
                          {{ item.running ? '运行中' : '已停止' }}
                        </span>
                      </td>
                      <td style="text-align: right;">
                        <div class="action-group">
                          <template v-if="item.running">
                            <button
                              class="btn btn-sm btn-danger-outline"
                              :disabled="busyAppId === item.id"
                              @click="handleStopApp(item)"
                            >
                              停止
                            </button>
                            <button
                              class="btn btn-sm"
                              :disabled="busyAppId === item.id"
                              @click="handleRestartApp(item)"
                            >
                              重启
                            </button>
                          </template>
                          <template v-else>
                            <button
                              class="btn btn-sm btn-primary-outline"
                              :disabled="busyAppId === item.id"
                              @click="openLaunchModal(item)"
                            >
                              一键启动
                            </button>
                          </template>
                          <button
                            class="btn btn-sm"
                            :class="{ 'btn-primary-outline': activeLogAppId === item.id }"
                            @click="selectLogApp(item)"
                          >
                            查看日志
                          </button>
                          <button
                            class="btn btn-sm text-muted"
                            title="从维护列表移除"
                            @click="handleDeleteApp(item)"
                          >
                            移除
                          </button>
                        </div>
                      </td>
                    </tr>
                  </tbody>
                </table>
              </div>
            </div>

            <!-- Lower Card: Categorized Log Viewer -->
            <div class="card">
              <div class="card-header">
                <div style="display: flex; align-items: center; gap: 12px; flex-wrap: wrap; min-width: 0;">
                  <h3 class="card-title">可视化分类日志</h3>
                  <div class="log-pill-bar">
                    <button
                      v-for="item in logCandidateApps"
                      :key="item.id"
                      class="log-pill"
                      :class="{ active: activeLogAppId === item.id }"
                      @click="selectLogApp(item)"
                    >
                      {{ item.name }}
                    </button>
                    <span v-if="logCandidateApps.length === 0" class="text-muted" style="font-size: 12px;">
                      （添加程序后按程序名称独立归类日志）
                    </span>
                  </div>
                </div>

                <div class="action-group">
                  <input
                    v-model="logKeyword"
                    type="text"
                    class="input input-sm"
                    placeholder="搜索日志关键字..."
                    style="width: 190px;"
                    @keyup.enter="fetchLogs"
                  />
                  <button
                    class="btn btn-sm"
                    :disabled="!activeLogAppId || loadingLogs"
                    @click="fetchLogs"
                  >
                    刷新日志
                  </button>
                  <button
                    class="btn btn-sm"
                    :disabled="!activeLogAppId"
                    @click="handleClearLogs"
                  >
                    清空日志
                  </button>
                </div>
              </div>

              <div ref="logConsoleRef" class="log-console">
                <div v-if="!activeLogAppId" class="log-line info">
                  请选择或点击上方列表中的「查看日志」，日志将严格按对应程序归类展示。
                </div>
                <div v-else-if="logLines.length === 0" class="log-line info">
                  未匹配到相关日志内容。
                </div>
                <div
                  v-for="(line, idx) in logLines"
                  :key="idx"
                  class="log-line"
                  :class="classifyLogLine(line)"
                >{{ line }}</div>
              </div>
            </div>
          </div>

          <!-- TAB 2: Remote File Management & Online Editing -->
          <FileManagerPanel
            v-show="mainTab === 'files'"
            :server-id="activeServer.id"
            :connected="activeServer.connected"
            @notify="showNotify"
            @quick-run="handleQuickRunFromFile"
          />

          <!-- TAB 3: SSH Interactive Terminal (Kept mounted via v-show so session & Tab completion stay live) -->
          <SshTerminalPanel
            v-show="mainTab === 'terminal'"
            ref="terminalRef"
            :server-id="activeServer.id"
            :host="activeServer.host"
            :username="activeServer.username"
            :connected="activeServer.connected"
            :visible="mainTab === 'terminal'"
          />

          <!-- TAB 4: Server Status (Placed right after SSH Terminal) -->
          <ServerStatusPanel
            v-if="mainTab === 'status'"
            :server-id="activeServer.id"
            :connected="activeServer.connected"
            @notify="showNotify"
          />
        </div>
      </template>

      <!-- Empty Welcome Screen when no server exists -->
      <div v-else class="workspace-content" style="justify-content: center; align-items: center;">
        <div class="card empty-state" style="max-width: 480px; width: 100%; padding: 48px 32px;">
          <div style="font-size: 17px; font-weight: 700; color: var(--text-primary); margin-bottom: 10px;">
            欢迎使用 ConnectSphere
          </div>
          <div style="margin-bottom: 22px; line-height: 1.6;">
            简洁高效的远程 SSH 服务器连接工具。支持本地加密记住账号密码、跨电脑配置导入导出、远程文件编辑以及 JAR / 脚本 / Redis / MySQL / Nginx 一键启停管理。
          </div>
          <div style="display: flex; justify-content: center; gap: 10px;">
            <button class="btn btn-primary" @click="openNewConnectionModal">＋ 新建 SSH 连接</button>
            <button class="btn" @click="openImportModal">导入已有配置</button>
          </div>
        </div>
      </div>
    </main>

    <!-- MODAL 1: Create / Edit SSH Server Connection -->
    <div v-if="showConnModal" class="modal-backdrop" @click.self="showConnModal = false">
      <div class="modal-card">
        <div class="modal-header">
          <h3 class="modal-title">{{ connForm.id ? '编辑 SSH 连接' : '新建 SSH 连接' }}</h3>
          <button class="btn btn-sm" @click="showConnModal = false">关闭</button>
        </div>
        <div class="modal-body">
          <div class="form-field">
            <label class="form-label">连接名称</label>
            <input v-model="connForm.name" type="text" class="input" placeholder="例如：生产服务器-华东" />
          </div>

          <div class="form-row-2">
            <div class="form-field">
              <label class="form-label">服务器 IP / 域名</label>
              <input v-model="connForm.host" type="text" class="input mono" placeholder="例如：10.0.1.12" />
            </div>
            <div class="form-field">
              <label class="form-label">SSH 端口</label>
              <input v-model.number="connForm.port" type="number" class="input mono" placeholder="22" />
            </div>
          </div>

          <div class="form-field">
            <label class="form-label">用户名</label>
            <input v-model="connForm.username" type="text" class="input mono" placeholder="root" />
          </div>

          <div class="form-field">
            <label class="form-label">认证方式</label>
            <select v-model="connForm.authType" class="input">
              <option value="PASSWORD">密码认证</option>
              <option value="PRIVATE_KEY">SSH 私钥认证</option>
            </select>
          </div>

          <div v-if="connForm.authType === 'PASSWORD'" class="form-field">
            <label class="form-label">
              SSH 密码
              <span v-if="connForm.id" class="text-muted" style="font-weight: 400;">（留空则保持原已保存密码）</span>
            </label>
            <input
              v-model="connForm.password"
              type="password"
              class="input"
              placeholder="输入服务器登录密码"
            />
          </div>

          <template v-else>
            <div class="form-field">
              <label class="form-label">SSH 私钥内容</label>
              <textarea
                v-model="connForm.privateKey"
                rows="4"
                class="input mono"
                placeholder="-----BEGIN OPENSSH PRIVATE KEY-----"
              ></textarea>
            </div>
            <div class="form-field">
              <label class="form-label">私钥口令（Passphrase，无则留空）</label>
              <input v-model="connForm.passphrase" type="password" class="input" />
            </div>
          </template>

          <label style="display: flex; align-items: center; gap: 8px; font-size: 13px; cursor: pointer; padding-top: 4px;">
            <input v-model="connForm.rememberCredential" type="checkbox" />
            <span>在本地记住用户名和密码（AES-256-GCM 加密存储在本地）</span>
          </label>
        </div>
        <div class="modal-footer">
          <button class="btn" @click="showConnModal = false">取消</button>
          <button class="btn btn-primary" :disabled="savingConn" @click="submitConnection(true)">
            {{ savingConn ? '连接中...' : '保存并连接' }}
          </button>
        </div>
      </div>
    </div>

    <!-- MODAL 2: Temporary Password Prompt (when rememberCredential = false) -->
    <div v-if="showTempAuthModal" class="modal-backdrop" @click.self="showTempAuthModal = false">
      <div class="modal-card">
        <div class="modal-header">
          <h3 class="modal-title">输入登录密码</h3>
          <button class="btn btn-sm" @click="showTempAuthModal = false">关闭</button>
        </div>
        <div class="modal-body">
          <div class="form-field">
            <label class="form-label">该连接未保存本地密码，请输入本次连接密码：</label>
            <input
              v-model="tempPassword"
              type="password"
              class="input"
              placeholder="输入 SSH 密码"
              @keyup.enter="confirmTempConnect"
            />
          </div>
        </div>
        <div class="modal-footer">
          <button class="btn" @click="showTempAuthModal = false">取消</button>
          <button class="btn btn-primary" @click="confirmTempConnect">连接</button>
        </div>
      </div>
    </div>

    <!-- MODAL 3: Add / Register Program, Script or Service -->
    <div v-if="showAddAppModal" class="modal-backdrop" @click.self="showAddAppModal = false">
      <div class="modal-card">
        <div class="modal-header">
          <h3 class="modal-title">添加程序 / 脚本 / 服务</h3>
          <button class="btn btn-sm" @click="showAddAppModal = false">关闭</button>
        </div>
        <div class="modal-body">
          <div class="form-field">
            <label class="form-label">所属分类</label>
            <select v-model="appForm.category" class="input" @change="applyCategoryDefaults">
              <option v-for="c in categories" :key="c.key" :value="c.key">
                {{ c.label }}
              </option>
            </select>
          </div>
          <div class="form-field">
            <label class="form-label">名称</label>
            <input v-model="appForm.name" type="text" class="input" :placeholder="categoryNamePlaceholder" />
          </div>
          <div class="form-field">
            <label class="form-label">服务器路径</label>
            <input v-model="appForm.path" type="text" class="input mono" :placeholder="categoryPathPlaceholder" />
          </div>
          <div class="form-field">
            <label class="form-label">启动附加参数（可选）</label>
            <input
              v-model="appForm.args"
              type="text"
              class="input mono"
              placeholder="例如：-Xms256m -Xmx512m 或配置文件参数"
            />
          </div>
        </div>
        <div class="modal-footer">
          <button class="btn" @click="showAddAppModal = false">取消</button>
          <button class="btn btn-primary" @click="submitAddApp">保存添加</button>
        </div>
      </div>
    </div>

    <!-- MODAL 4: Launch Mode Chooser (Background Silent vs Current Terminal Window) -->
    <div v-if="showLaunchModal && launchingApp" class="modal-backdrop" @click.self="showLaunchModal = false">
      <div class="modal-card">
        <div class="modal-header">
          <h3 class="modal-title">一键启动 — {{ launchingApp.name }}</h3>
          <button class="btn btn-sm" @click="showLaunchModal = false">关闭</button>
        </div>
        <div class="modal-body">
          <div style="font-size: 12px; color: var(--text-muted);">
            目标路径：<span class="mono" style="color: var(--text-primary);">{{ launchingApp.path }}</span>
          </div>
          <div class="form-field">
            <label class="form-label">启动附加参数（可选，自动记忆）</label>
            <input
              v-model="launchArgs"
              type="text"
              class="input mono"
              placeholder="如 JVM 参数 -Xmx512m、脚本参数或配置文件路径"
            />
          </div>
          <div style="font-size: 12px; color: var(--text-muted);">
            请选择本次启动方式：
          </div>
          <div style="display: grid; grid-template-columns: 1fr 1fr; gap: 10px;">
            <button
              class="btn btn-primary"
              :disabled="busyAppId === launchingApp.id"
              @click="confirmLaunch('BACKGROUND')"
            >
              后台静默启动
            </button>
            <button
              class="btn"
              :disabled="busyAppId === launchingApp.id"
              @click="confirmLaunch('FOREGROUND')"
            >
              当前终端窗口启动
            </button>
          </div>
        </div>
      </div>
    </div>

    <!-- MODAL 5: Export Encrypted Configuration -->
    <div v-if="showExportModal" class="modal-backdrop" @click.self="showExportModal = false">
      <div class="modal-card">
        <div class="modal-header">
          <h3 class="modal-title">导出本地连接配置</h3>
          <button class="btn btn-sm" @click="showExportModal = false">关闭</button>
        </div>
        <div class="modal-body">
          <div style="font-size: 13px; color: var(--text-secondary); line-height: 1.55;">
            将本机保存的所有 SSH 连接、账号密码及维护列表加密导出为 <span class="mono">.csphere</span> 文件，可在换电脑后一键导入恢复。
          </div>
          <div class="form-field">
            <label class="form-label">设置导出文件加密密码（至少 4 位）</label>
            <input
              v-model="exportPassword"
              type="password"
              class="input"
              placeholder="输入保护密码（导入时需验证此密码）"
              @keyup.enter="submitExport"
            />
          </div>
        </div>
        <div class="modal-footer">
          <button class="btn" @click="showExportModal = false">取消</button>
          <button class="btn btn-primary" @click="submitExport">加密并导出</button>
        </div>
      </div>
    </div>

    <!-- MODAL 6: Import Encrypted Configuration -->
    <div v-if="showImportModal" class="modal-backdrop" @click.self="showImportModal = false">
      <div class="modal-card">
        <div class="modal-header">
          <h3 class="modal-title">导入连接配置文件</h3>
          <button class="btn btn-sm" @click="showImportModal = false">关闭</button>
        </div>
        <div class="modal-body">
          <div style="font-size: 13px; color: var(--text-secondary); line-height: 1.55;">
            选择从旧电脑导出的 <span class="mono">.csphere</span> 加密配置文件并输入当时的保护密码，即可恢复以前的服务器连接。
          </div>
          <div class="form-field">
            <label class="form-label">选择备份文件</label>
            <input type="file" accept=".csphere,.json" class="input" @change="onImportFileChange" />
          </div>
          <div class="form-field">
            <label class="form-label">备份文件保护密码</label>
            <input
              v-model="importPassword"
              type="password"
              class="input"
              placeholder="输入导出时设置的密码"
              @keyup.enter="submitImport"
            />
          </div>
        </div>
        <div class="modal-footer">
          <button class="btn" @click="showImportModal = false">取消</button>
          <button class="btn btn-primary" @click="submitImport">解密并恢复连接</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref } from 'vue';
import { api } from './api/client';
import type {
  AppCategory,
  ManagedAppForm,
  ManagedAppStatus,
  SshProfileForm,
  SshProfileView,
} from './types/api';
import SshTerminalPanel from './components/SshTerminalPanel.vue';
import FileManagerPanel from './components/FileManagerPanel.vue';
import ServerStatusPanel from './components/ServerStatusPanel.vue';

const categories: { key: AppCategory; label: string }[] = [
  { key: 'JAR', label: 'JAR 程序' },
  { key: 'SHELL', label: 'Shell 脚本' },
  { key: 'PYTHON', label: 'Python 脚本' },
  { key: 'REDIS', label: 'Redis' },
  { key: 'MYSQL', label: 'MySQL' },
  { key: 'NGINX', label: 'Nginx' },
];

const servers = ref<SshProfileView[]>([]);
const activeServerId = ref('');
const mainTab = ref<'apps' | 'files' | 'terminal' | 'status'>('apps');
const activeCategory = ref<AppCategory>('JAR');

const connectingServer = ref(false);
const apps = ref<ManagedAppStatus[]>([]);
const loadingApps = ref(false);
const discoveringApps = ref(false);
const busyAppId = ref('');

// Categorized logs state
const activeLogAppId = ref('');
const logLines = ref<string[]>([]);
const logKeyword = ref('');
const loadingLogs = ref(false);
const logConsoleRef = ref<HTMLElement | null>(null);

// Terminal ref
const terminalRef = ref<InstanceType<typeof SshTerminalPanel> | null>(null);

// Toast
const toast = ref<{ type: 'success' | 'error'; message: string } | null>(null);
let toastTimer: number | null = null;

// Modals
const showConnModal = ref(false);
const savingConn = ref(false);
const connForm = ref<SshProfileForm>({
  name: '',
  host: '',
  port: 22,
  username: 'root',
  authType: 'PASSWORD',
  password: '',
  privateKey: '',
  passphrase: '',
  rememberCredential: true,
});

const showTempAuthModal = ref(false);
const tempPassword = ref('');

const showAddAppModal = ref(false);
const appForm = ref<ManagedAppForm>({
  category: 'JAR',
  name: '',
  path: '',
  args: '',
});

const showLaunchModal = ref(false);
const launchingApp = ref<ManagedAppStatus | null>(null);
const launchArgs = ref('');

const showExportModal = ref(false);
const exportPassword = ref('');

const showImportModal = ref(false);
const importFile = ref<File | null>(null);
const importPassword = ref('');

const activeServer = computed(() =>
  servers.value.find((s) => s.id === activeServerId.value) || null
);

// Exact table header rule: JAR, REDIS, MYSQL, NGINX show 【名称、路径、PID、占用内存、状态、操作】;
// SHELL and PYTHON show ONLY 【名称、路径、PID、状态、操作】.
const showsMemoryColumn = computed(() =>
  ['JAR', 'REDIS', 'MYSQL', 'NGINX'].includes(activeCategory.value)
);

const currentCategoryLabel = computed(
  () => categories.find((c) => c.key === activeCategory.value)?.label || '程序'
);

const filteredApps = computed(() =>
  apps.value.filter((a) => a.category === activeCategory.value)
);

const logCandidateApps = computed(() => filteredApps.value);

const categoryNamePlaceholder = computed(() => {
  switch (activeCategory.value) {
    case 'JAR':
      return '例如：order-service.jar';
    case 'SHELL':
      return '例如：deploy.sh';
    case 'PYTHON':
      return '例如：sync_data.py';
    case 'REDIS':
      return '例如：Redis 服务';
    case 'MYSQL':
      return '例如：MySQL 服务';
    case 'NGINX':
      return '例如：Nginx 服务';
  }
});

const categoryPathPlaceholder = computed(() => {
  switch (activeCategory.value) {
    case 'JAR':
      return '例如：/opt/apps/order-service.jar';
    case 'SHELL':
      return '例如：/opt/scripts/deploy.sh';
    case 'PYTHON':
      return '例如：/opt/scripts/sync_data.py';
    case 'REDIS':
      return '例如：/usr/bin/redis-server 或 /etc/redis/redis.conf';
    case 'MYSQL':
      return '例如：/usr/sbin/mysqld';
    case 'NGINX':
      return '例如：/usr/sbin/nginx';
  }
});

function showNotify(payload: { type: 'success' | 'error'; message: string }) {
  toast.value = payload;
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = window.setTimeout(() => {
    toast.value = null;
  }, 4200);
}

function countByCategory(cat: AppCategory): number {
  return apps.value.filter((a) => a.category === cat).length;
}

async function refreshServers() {
  try {
    servers.value = await api.listServers();
    if (!activeServerId.value && servers.value.length > 0) {
      await selectServer(servers.value[0]);
    }
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '加载连接列表失败' });
  }
}

async function selectServer(srv: SshProfileView) {
  const changed = activeServerId.value !== srv.id;
  activeServerId.value = srv.id;
  if (changed) {
    apps.value = [];
    activeLogAppId.value = '';
    logLines.value = [];
  }
  if (!srv.connected) {
    if (srv.hasSavedCredential) {
      await connectActiveServer();
    }
  } else if (changed || apps.value.length === 0) {
    await loadApps(true);
  }
}

async function connectActiveServer() {
  const srv = activeServer.value;
  if (!srv) return;
  if (!srv.hasSavedCredential) {
    tempPassword.value = '';
    showTempAuthModal.value = true;
    return;
  }
  connectingServer.value = true;
  try {
    const updated = await api.connectServer(srv.id);
    replaceServerInList(updated);
    showNotify({ type: 'success', message: `已连接 ${updated.name} (${updated.host})` });
    await loadApps(true);
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || 'SSH 连接失败' });
  } finally {
    connectingServer.value = false;
  }
}

async function confirmTempConnect() {
  const srv = activeServer.value;
  if (!srv) return;
  showTempAuthModal.value = false;
  connectingServer.value = true;
  try {
    const updated = await api.connectServer(srv.id, { password: tempPassword.value });
    replaceServerInList(updated);
    showNotify({ type: 'success', message: `已连接 ${updated.name}` });
    await loadApps(true);
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || 'SSH 连接失败' });
  } finally {
    connectingServer.value = false;
    tempPassword.value = '';
  }
}

async function disconnectActiveServer() {
  const srv = activeServer.value;
  if (!srv) return;
  try {
    const updated = await api.disconnectServer(srv.id);
    replaceServerInList(updated);
    showNotify({ type: 'success', message: `已断开 ${updated.name}` });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '断开连接失败' });
  }
}

function replaceServerInList(updated: SshProfileView) {
  const idx = servers.value.findIndex((s) => s.id === updated.id);
  if (idx >= 0) {
    servers.value[idx] = updated;
  } else {
    servers.value.push(updated);
  }
}

function openNewConnectionModal() {
  connForm.value = {
    name: '',
    host: '',
    port: 22,
    username: 'root',
    authType: 'PASSWORD',
    password: '',
    privateKey: '',
    passphrase: '',
    rememberCredential: true,
  };
  showConnModal.value = true;
}

function openEditConnectionModal(srv: SshProfileView) {
  connForm.value = {
    id: srv.id,
    name: srv.name,
    host: srv.host,
    port: srv.port,
    username: srv.username,
    authType: srv.authType,
    password: '',
    privateKey: '',
    passphrase: '',
    rememberCredential: srv.rememberCredential,
  };
  showConnModal.value = true;
}

async function submitConnection(connectNow: boolean) {
  savingConn.value = true;
  try {
    const payload: SshProfileForm = { ...connForm.value, connectNow };
    const saved = payload.id
      ? await api.updateServer(payload.id, payload)
      : await api.createServer(payload);
    replaceServerInList(saved);
    activeServerId.value = saved.id;
    showConnModal.value = false;
    showNotify({
      type: 'success',
      message: saved.connected ? `已保存并连接 ${saved.name}` : `已保存连接配置 ${saved.name}`,
    });
    if (saved.connected) {
      await loadApps(true);
    }
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '保存或连接失败' });
  } finally {
    savingConn.value = false;
  }
}

async function deleteActiveServer() {
  const srv = activeServer.value;
  if (!srv) return;
  if (!window.confirm(`确定要删除服务器连接 "${srv.name} (${srv.host})" 吗？`)) {
    return;
  }
  try {
    await api.deleteServer(srv.id);
    servers.value = servers.value.filter((s) => s.id !== srv.id);
    activeServerId.value = servers.value[0]?.id || '';
    apps.value = [];
    if (activeServer.value?.connected) {
      await loadApps(true);
    }
    showNotify({ type: 'success', message: '已删除连接配置' });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '删除失败' });
  }
}

// Program & Service Maintenance
async function loadApps(autoDiscover = false) {
  const srv = activeServer.value;
  if (!srv || !srv.connected) return;
  loadingApps.value = true;
  try {
    apps.value = await api.listApps(srv.id, autoDiscover);
    syncActiveLogSelection();
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '加载维护列表失败' });
  } finally {
    loadingApps.value = false;
  }
}

async function runDiscoverApps() {
  const srv = activeServer.value;
  if (!srv || !srv.connected) return;
  discoveringApps.value = true;
  try {
    const res = await api.discoverApps(srv.id);
    apps.value = res.apps;
    syncActiveLogSelection();
    showNotify({
      type: 'success',
      message: `扫描完成，当前共维护 ${res.apps.length} 个程序/服务`,
    });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '自动扫描失败' });
  } finally {
    discoveringApps.value = false;
  }
}

function switchCategory(cat: AppCategory) {
  activeCategory.value = cat;
  syncActiveLogSelection();
}

function syncActiveLogSelection() {
  const list = filteredApps.value;
  if (list.length === 0) {
    activeLogAppId.value = '';
    logLines.value = [];
    return;
  }
  if (!list.some((a) => a.id === activeLogAppId.value)) {
    activeLogAppId.value = list[0].id;
    fetchLogs();
  }
}

function openAddAppModal() {
  appForm.value = {
    category: activeCategory.value,
    name: '',
    path: '',
    args: '',
  };
  applyCategoryDefaults();
  showAddAppModal.value = true;
}

function applyCategoryDefaults() {
  if (appForm.value.category === 'REDIS' && !appForm.value.name) {
    appForm.value.name = 'Redis 服务';
    appForm.value.path = '/usr/bin/redis-server';
  } else if (appForm.value.category === 'MYSQL' && !appForm.value.name) {
    appForm.value.name = 'MySQL 服务';
    appForm.value.path = '/usr/sbin/mysqld';
  } else if (appForm.value.category === 'NGINX' && !appForm.value.name) {
    appForm.value.name = 'Nginx 服务';
    appForm.value.path = '/usr/sbin/nginx';
  }
}

async function submitAddApp() {
  const srv = activeServer.value;
  if (!srv) return;
  try {
    const saved = await api.saveApp(srv.id, appForm.value);
    showAddAppModal.value = false;
    activeCategory.value = saved.category;
    await loadApps(false);
    showNotify({ type: 'success', message: `已添加 ${saved.name}` });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '添加失败' });
  }
}

function openLaunchModal(item: ManagedAppStatus) {
  launchingApp.value = item;
  launchArgs.value = item.args || '';
  showLaunchModal.value = true;
}

async function confirmLaunch(mode: 'BACKGROUND' | 'FOREGROUND') {
  const srv = activeServer.value;
  const target = launchingApp.value;
  if (!srv || !target) return;

  busyAppId.value = target.id;
  showLaunchModal.value = false;

  try {
    const res = await api.startApp(srv.id, target.id, mode, launchArgs.value);
    if (mode === 'FOREGROUND' && res.command) {
      mainTab.value = 'terminal';
      nextTick(() => {
        terminalRef.value?.executeCommand(res.command!, Boolean(res.sentToTerminal));
      });
      showNotify({ type: 'success', message: `已在当前终端窗口执行启动：${target.name}` });
    } else {
      await loadApps(false);
      activeLogAppId.value = target.id;
      await fetchLogs();
      showNotify({
        type: 'success',
        message: res.status?.running
          ? `${target.name} 已在后台启动 (PID: ${res.status.pid})`
          : `已发送启动命令：${target.name}，请查看下方分类日志`,
      });
    }
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '启动失败' });
  } finally {
    busyAppId.value = '';
  }
}

async function handleStopApp(item: ManagedAppStatus) {
  const srv = activeServer.value;
  if (!srv) return;
  busyAppId.value = item.id;
  try {
    await api.stopApp(srv.id, item.id);
    await loadApps(false);
    if (activeLogAppId.value === item.id) {
      await fetchLogs();
    }
    showNotify({ type: 'success', message: `已停止 ${item.name}` });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '停止失败' });
  } finally {
    busyAppId.value = '';
  }
}

async function handleRestartApp(item: ManagedAppStatus) {
  const srv = activeServer.value;
  if (!srv) return;
  busyAppId.value = item.id;
  try {
    const updated = await api.restartApp(srv.id, item.id);
    await loadApps(false);
    activeLogAppId.value = item.id;
    await fetchLogs();
    showNotify({
      type: 'success',
      message: `${item.name} 已重启${updated.running ? ` (新 PID: ${updated.pid})` : ''}`,
    });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '重启失败' });
  } finally {
    busyAppId.value = '';
  }
}

async function handleDeleteApp(item: ManagedAppStatus) {
  const srv = activeServer.value;
  if (!srv) return;
  if (!window.confirm(`确定将 "${item.name}" 从维护列表中移除吗？（不会删除服务器源文件）`)) {
    return;
  }
  try {
    await api.deleteApp(srv.id, item.id);
    await loadApps(false);
    showNotify({ type: 'success', message: `已移除 ${item.name}` });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '移除失败' });
  }
}

async function handleQuickRunFromFile(payload: {
  name: string;
  path: string;
  category: AppCategory;
}) {
  const srv = activeServer.value;
  if (!srv) return;
  try {
    const saved = await api.saveApp(srv.id, {
      category: payload.category,
      name: payload.name,
      path: payload.path,
    });
    mainTab.value = 'apps';
    activeCategory.value = payload.category;
    await loadApps(false);
    const target = apps.value.find((a) => a.id === saved.id) || {
      ...saved,
      pid: '--',
      memory: '--',
      running: false,
    };
    openLaunchModal(target);
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '纳管程序失败' });
  }
}

// Logs
function selectLogApp(item: ManagedAppStatus) {
  activeLogAppId.value = item.id;
  fetchLogs();
}

async function fetchLogs() {
  const srv = activeServer.value;
  if (!srv || !srv.connected || !activeLogAppId.value) return;
  loadingLogs.value = true;
  try {
    logLines.value = await api.getAppLogs(srv.id, activeLogAppId.value, 250, logKeyword.value);
    nextTick(() => {
      if (logConsoleRef.value) {
        logConsoleRef.value.scrollTop = logConsoleRef.value.scrollHeight;
      }
    });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '读取日志失败' });
  } finally {
    loadingLogs.value = false;
  }
}

async function handleClearLogs() {
  const srv = activeServer.value;
  if (!srv || !activeLogAppId.value) return;
  try {
    await api.clearAppLogs(srv.id, activeLogAppId.value);
    await fetchLogs();
    showNotify({ type: 'success', message: '当前程序日志已清空' });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '清空日志失败' });
  }
}

function classifyLogLine(line: string): string {
  const upper = line.toUpperCase();
  if (upper.includes('ERROR') || upper.includes('EXCEPTION') || upper.includes('FAILED')) {
    return 'err';
  }
  if (upper.includes('WARN')) {
    return 'warn';
  }
  return 'info';
}

// Vault Import / Export
function openExportModal() {
  exportPassword.value = '';
  showExportModal.value = true;
}

async function submitExport() {
  try {
    await api.exportVault(exportPassword.value);
    showExportModal.value = false;
    exportPassword.value = '';
    showNotify({ type: 'success', message: '加密配置文件已导出下载' });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '导出配置失败' });
  }
}

function openImportModal() {
  importFile.value = null;
  importPassword.value = '';
  showImportModal.value = true;
}

function onImportFileChange(e: Event) {
  const input = e.target as HTMLInputElement;
  importFile.value = input.files?.[0] || null;
}

async function submitImport() {
  if (!importFile.value) {
    showNotify({ type: 'error', message: '请先选择 .csphere 备份文件' });
    return;
  }
  try {
    const res = await api.importVault(importFile.value, importPassword.value, false);
    showImportModal.value = false;
    importPassword.value = '';
    await refreshServers();
    showNotify({
      type: 'success',
      message: `导入成功，已恢复 ${res.importedCount} 台服务器连接配置`,
    });
  } catch (err: any) {
    showNotify({ type: 'error', message: err.message || '导入解密失败' });
  }
}

onMounted(() => {
  refreshServers();
});
</script>
