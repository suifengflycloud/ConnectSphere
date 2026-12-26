<template>
  <div style="display: flex; flex-direction: column; gap: 18px;">
    <!-- Card 1: Server Core Information -->
    <div class="card">
      <div class="card-header">
        <h3 class="card-title">服务器信息</h3>
        <button class="btn btn-sm" :disabled="loading" @click="fetchStatus">
          {{ loading ? '检测中...' : '刷新状态' }}
        </button>
      </div>

      <div v-if="loading && !status" class="empty-state">
        正在采集远程服务器硬件与系统信息...
      </div>

      <div v-else-if="status" class="metrics-grid">
        <div class="metric-box">
          <div class="metric-label">剩余运行内存</div>
          <div class="metric-value">{{ status.freeMemory }}</div>
          <div class="progress-track">
            <div class="progress-fill" :style="{ width: status.memoryUsedPercent + '%' }"></div>
          </div>
          <div class="metric-sub">总内存 {{ status.totalMemory }}（已用 {{ status.memoryUsedPercent }}%）</div>
        </div>

        <div class="metric-box">
          <div class="metric-label">CPU 使用率</div>
          <div class="metric-value">{{ status.cpuUsage }}</div>
          <div class="progress-track">
            <div class="progress-fill" :style="{ width: status.cpuUsageValue + '%' }"></div>
          </div>
          <div class="metric-sub">实时 CPU 负载采样</div>
        </div>

        <div class="metric-box">
          <div class="metric-label">磁盘剩余空间</div>
          <div class="metric-value">{{ status.diskFree }}</div>
          <div class="progress-track">
            <div class="progress-fill" :style="{ width: status.diskUsedPercent + '%' }"></div>
          </div>
          <div class="metric-sub">总空间 {{ status.diskTotal }}（已用 {{ status.diskUsedPercent }}%）</div>
        </div>

        <div class="metric-box">
          <div class="metric-label">服务器系统版本</div>
          <div class="metric-value os-text">{{ status.osVersion }}</div>
          <div class="metric-sub">操作系统与内核架构</div>
        </div>
      </div>
    </div>

    <!-- Card 2: Environment & Service Versions -->
    <div class="card">
      <div class="card-header">
        <h3 class="card-title">环境 / 服务版本</h3>
      </div>

      <div v-if="loading && !status" class="empty-state">
        正在检测已安装环境版本...
      </div>

      <div v-else-if="status" class="versions-grid">
        <div v-for="item in versionItems" :key="item.label" class="version-card">
          <span class="version-name">{{ item.label }}</span>
          <span
            class="version-tag"
            :class="item.value === '未安装' ? 'missing' : 'installed'"
          >
            {{ item.value }}
          </span>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { api } from '../api/client';
import type { ServerStatus } from '../types/api';

const props = defineProps<{
  serverId: string;
  connected: boolean;
}>();

const emit = defineEmits<{
  (e: 'notify', payload: { type: 'success' | 'error'; message: string }): void;
}>();

const status = ref<ServerStatus | null>(null);
const loading = ref(false);

const versionItems = computed(() => {
  if (!status.value) return [];
  return [
    { label: 'JDK 版本', value: status.value.jdkVersion || '未安装' },
    { label: 'Python 版本', value: status.value.pythonVersion || '未安装' },
    { label: 'Redis 版本', value: status.value.redisVersion || '未安装' },
    { label: 'Nginx 版本', value: status.value.nginxVersion || '未安装' },
    { label: 'MySQL 版本', value: status.value.mysqlVersion || '未安装' },
  ];
});

async function fetchStatus() {
  if (!props.serverId || !props.connected) return;
  loading.value = true;
  try {
    status.value = await api.getServerStatus(props.serverId);
  } catch (err: any) {
    emit('notify', { type: 'error', message: err.message || '采集服务器状态失败' });
  } finally {
    loading.value = false;
  }
}

watch(
  () => [props.serverId, props.connected],
  ([newId, isConn]) => {
    status.value = null;
    if (newId && isConn) {
      fetchStatus();
    }
  }
);

onMounted(() => {
  if (props.serverId && props.connected) {
    fetchStatus();
  }
});
</script>
