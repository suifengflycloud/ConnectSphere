<template>
  <div class="files-grid" :style="{ gridTemplateColumns: editorOpen ? undefined : '1fr' }">
    <!-- Left Card: Remote Directory & File List -->
    <div class="card">
      <div class="card-header">
        <div class="path-nav">
          <button
            class="btn btn-sm"
            :disabled="loading || currentPath === '/'"
            title="返回上级目录"
            @click="navigateTo(parentPath)"
          >
            上级目录
          </button>

          <div class="breadcrumbs">
            <button class="crumb-btn" @click="navigateTo('/')">/</button>
            <template v-for="(seg, idx) in pathSegments" :key="seg.fullPath">
              <span v-if="idx > 0" class="crumb-sep">/</span>
              <button class="crumb-btn" @click="navigateTo(seg.fullPath)">
                {{ seg.name }}
              </button>
            </template>
          </div>
        </div>

        <div class="action-group">
          <form class="jump-form" @submit.prevent="navigateTo(pathInput)">
            <input
              v-model="pathInput"
              type="text"
              class="input input-sm mono"
              placeholder="输入远程路径回车跳转..."
              style="width: 190px;"
            />
          </form>

          <input
            ref="fileInputRef"
            type="file"
            style="display: none;"
            @change="handleFileSelected"
          />
          <button
            class="btn btn-primary btn-sm"
            :disabled="uploading"
            @click="triggerUpload"
          >
            {{ uploading ? '上传中...' : '上传文件' }}
          </button>
          <button class="btn btn-sm" @click="showMkdirModal = true">新建文件夹</button>
          <button class="btn btn-sm" :disabled="loading" @click="loadDirectory(currentPath)">
            刷新
          </button>
        </div>
      </div>

      <div class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>文件名称</th>
              <th>大小</th>
              <th>修改时间</th>
              <th style="text-align: right;">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-if="loading && items.length === 0">
              <td colspan="4" class="empty-state">正在读取远程目录...</td>
            </tr>
            <tr v-else-if="items.length === 0">
              <td colspan="4" class="empty-state">当前目录为空</td>
            </tr>
            <tr
              v-for="item in items"
              :key="item.path"
              :class="{ 'selected-row': editingPath === item.path }"
            >
              <td>
                <div
                  class="file-cell"
                  :class="{ clickable: item.dir || item.editable }"
                  @click="handleRowPrimaryClick(item)"
                >
                  <span class="file-icon">{{ item.dir ? '📁' : '📄' }}</span>
                  <span class="mono" :style="{ fontWeight: item.dir ? 600 : 400 }">
                    {{ item.dir ? item.name + '/' : item.name }}
                  </span>
                </div>
              </td>
              <td class="mono text-muted">{{ item.sizeDisplay }}</td>
              <td class="mono text-muted" style="font-size: 12px;">{{ item.modifiedTime }}</td>
              <td style="text-align: right;">
                <div class="action-group">
                  <button
                    v-if="item.dir"
                    class="btn btn-sm"
                    @click="navigateTo(item.path)"
                  >
                    打开
                  </button>
                  <a
                    v-if="!item.dir"
                    class="btn btn-sm"
                    style="text-decoration: none;"
                    :href="api.downloadFileUrl(serverId, item.path)"
                  >
                    下载
                  </a>
                  <button
                    v-if="item.editable"
                    class="btn btn-sm"
                    :class="{ 'btn-primary-outline': editingPath === item.path }"
                    @click="openEditor(item)"
                  >
                    编辑
                  </button>
                  <button
                    v-if="item.runnableCategory"
                    class="btn btn-primary-outline btn-sm"
                    @click="$emit('quick-run', { name: item.name, path: item.path, category: item.runnableCategory })"
                  >
                    {{ item.runnableCategory === 'JAR' ? '一键启动' : '一键执行' }}
                  </button>
                  <button
                    class="btn btn-sm text-muted"
                    @click="confirmDelete(item)"
                  >
                    删除
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <!-- Right Card: Online File Editor -->
    <div v-if="editorOpen" class="card editor-card">
      <div class="card-header">
        <div style="min-width: 0;">
          <h3 class="card-title mono" style="overflow: hidden; text-overflow: ellipsis;">
            {{ editingName }} <span class="text-muted" style="font-weight: 500; font-size: 12px;">(UTF-8)</span>
          </h3>
          <div class="mono text-muted" style="font-size: 12px; overflow: hidden; text-overflow: ellipsis;">
            {{ editingPath }}
          </div>
        </div>
        <div class="action-group">
          <button
            class="btn btn-primary btn-sm"
            :disabled="savingFile"
            @click="saveEditorContent"
          >
            {{ savingFile ? '保存中...' : '保存修改' }}
          </button>
          <button class="btn btn-sm" @click="closeEditor">关闭</button>
        </div>
      </div>

      <div class="editor-body">
        <div ref="gutterRef" class="line-gutter mono">
          <div v-for="n in lineCount" :key="n">{{ n }}</div>
        </div>
        <textarea
          ref="textareaRef"
          v-model="editorContent"
          class="code-textarea mono"
          spellcheck="false"
          @scroll="syncGutterScroll"
          @keydown="handleEditorKeydown"
        ></textarea>
      </div>
    </div>

    <!-- Modal: Create Folder -->
    <div v-if="showMkdirModal" class="modal-backdrop" @click.self="showMkdirModal = false">
      <div class="modal-card">
        <div class="modal-header">
          <h3 class="modal-title">新建远程文件夹</h3>
          <button class="btn btn-sm" @click="showMkdirModal = false">关闭</button>
        </div>
        <div class="modal-body">
          <div class="form-field">
            <label class="form-label">当前目录：{{ currentPath }}</label>
            <input
              v-model="newFolderName"
              type="text"
              class="input mono"
              placeholder="输入文件夹名称..."
              @keyup.enter="createFolder"
            />
          </div>
        </div>
        <div class="modal-footer">
          <button class="btn" @click="showMkdirModal = false">取消</button>
          <button class="btn btn-primary" @click="createFolder">创建</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { api } from '../api/client';
import type { AppCategory, RemoteFileItem } from '../types/api';

const props = defineProps<{
  serverId: string;
  connected: boolean;
}>();

const emit = defineEmits<{
  (e: 'notify', payload: { type: 'success' | 'error'; message: string }): void;
  (e: 'quick-run', payload: { name: string; path: string; category: AppCategory }): void;
}>();

const currentPath = ref('');
const parentPath = ref('/');
const pathInput = ref('');
const items = ref<RemoteFileItem[]>([]);
const loading = ref(false);
const uploading = ref(false);
const fileInputRef = ref<HTMLInputElement | null>(null);

// Editor state
const editorOpen = ref(false);
const editingPath = ref('');
const editingName = ref('');
const editorContent = ref('');
const savingFile = ref(false);
const gutterRef = ref<HTMLElement | null>(null);
const textareaRef = ref<HTMLTextAreaElement | null>(null);

// Mkdir state
const showMkdirModal = ref(false);
const newFolderName = ref('');

const pathSegments = computed(() => {
  if (!currentPath.value || currentPath.value === '/') return [];
  const parts = currentPath.value.split('/').filter(Boolean);
  let acc = '';
  return parts.map((name) => {
    acc += '/' + name;
    return { name, fullPath: acc };
  });
});

const lineCount = computed(() => {
  const count = editorContent.value.split('\n').length;
  return Math.max(count, 1);
});

async function loadDirectory(targetPath?: string) {
  if (!props.serverId || !props.connected) return;
  loading.value = true;
  try {
    const res = await api.listFiles(props.serverId, targetPath);
    currentPath.value = res.currentPath;
    parentPath.value = res.parentPath;
    pathInput.value = res.currentPath;
    items.value = res.items;
  } catch (err: any) {
    emit('notify', { type: 'error', message: err.message || '读取目录失败' });
  } finally {
    loading.value = false;
  }
}

function navigateTo(path: string) {
  if (!path) return;
  loadDirectory(path.trim());
}

function handleRowPrimaryClick(item: RemoteFileItem) {
  if (item.dir) {
    navigateTo(item.path);
  } else if (item.editable) {
    openEditor(item);
  }
}

async function openEditor(item: RemoteFileItem) {
  try {
    const res = await api.readFileContent(props.serverId, item.path);
    editingPath.value = item.path;
    editingName.value = item.name;
    editorContent.value = res.content;
    editorOpen.value = true;
  } catch (err: any) {
    emit('notify', { type: 'error', message: err.message || '打开文件失败' });
  }
}

async function saveEditorContent() {
  if (!editingPath.value) return;
  savingFile.value = true;
  try {
    await api.saveFileContent(props.serverId, editingPath.value, editorContent.value);
    emit('notify', { type: 'success', message: `已保存远程文件：${editingPath.value}` });
    loadDirectory(currentPath.value);
  } catch (err: any) {
    emit('notify', { type: 'error', message: err.message || '保存文件失败' });
  } finally {
    savingFile.value = false;
  }
}

function closeEditor() {
  editorOpen.value = false;
  editingPath.value = '';
}

function syncGutterScroll() {
  if (gutterRef.value && textareaRef.value) {
    gutterRef.value.scrollTop = textareaRef.value.scrollTop;
  }
}

function handleEditorKeydown(e: KeyboardEvent) {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
    e.preventDefault();
    saveEditorContent();
    return;
  }
  if (e.key === 'Tab') {
    e.preventDefault();
    const el = textareaRef.value;
    if (!el) return;
    const start = el.selectionStart;
    const end = el.selectionEnd;
    editorContent.value =
      editorContent.value.substring(0, start) + '  ' + editorContent.value.substring(end);
    requestAnimationFrame(() => {
      el.selectionStart = el.selectionEnd = start + 2;
    });
  }
}

function triggerUpload() {
  fileInputRef.value?.click();
}

async function handleFileSelected(e: Event) {
  const input = e.target as HTMLInputElement;
  const file = input.files?.[0];
  if (!file) return;
  uploading.value = true;
  try {
    const res = await api.uploadFile(props.serverId, currentPath.value, file);
    await loadDirectory(currentPath.value);
    if (res.runnableCategory) {
      emit('notify', {
        type: 'success',
        message: `上传成功：${file.name}（可直接点击右侧「一键启动/执行」）`,
      });
    } else {
      emit('notify', { type: 'success', message: `文件上传成功：${res.remotePath}` });
    }
  } catch (err: any) {
    emit('notify', { type: 'error', message: err.message || '文件上传失败' });
  } finally {
    uploading.value = false;
    input.value = '';
  }
}

async function createFolder() {
  const name = newFolderName.value.trim();
  if (!name) return;
  const target =
    currentPath.value === '/' ? `/${name}` : `${currentPath.value}/${name}`;
  try {
    await api.createDirectory(props.serverId, target);
    showMkdirModal.value = false;
    newFolderName.value = '';
    emit('notify', { type: 'success', message: `文件夹已创建：${target}` });
    loadDirectory(currentPath.value);
  } catch (err: any) {
    emit('notify', { type: 'error', message: err.message || '创建文件夹失败' });
  }
}

async function confirmDelete(item: RemoteFileItem) {
  if (!window.confirm(`确定要删除远程${item.dir ? '空目录' : '文件'} "${item.name}" 吗？`)) {
    return;
  }
  try {
    await api.deleteFile(props.serverId, item.path);
    if (editingPath.value === item.path) {
      closeEditor();
    }
    emit('notify', { type: 'success', message: `已删除：${item.name}` });
    loadDirectory(currentPath.value);
  } catch (err: any) {
    emit('notify', { type: 'error', message: err.message || '删除失败' });
  }
}

watch(
  () => [props.serverId, props.connected],
  ([newId, isConn]) => {
    closeEditor();
    currentPath.value = '';
    items.value = [];
    if (newId && isConn) {
      loadDirectory();
    }
  }
);

onMounted(() => {
  if (props.serverId && props.connected) {
    loadDirectory();
  }
});
</script>

<style scoped>
.path-nav {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  flex-wrap: wrap;
}

.breadcrumbs {
  display: flex;
  align-items: center;
  gap: 2px;
  font-family: var(--font-mono);
  font-size: 13px;
  overflow-x: auto;
}

.crumb-btn {
  background: var(--bg-subtle);
  border: 1px solid var(--border-color);
  border-radius: 4px;
  padding: 3px 8px;
  font-family: var(--font-mono);
  font-size: 12px;
  cursor: pointer;
  color: var(--text-primary);
}

.crumb-btn:hover {
  background: var(--primary-soft);
  color: var(--primary);
  border-color: #bfdbfe;
}

.crumb-sep {
  color: var(--text-muted);
  padding: 0 2px;
}

.jump-form {
  margin: 0;
}

.file-cell {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.file-cell.clickable {
  cursor: pointer;
}

.file-cell.clickable:hover span:last-child {
  color: var(--primary);
  text-decoration: underline;
}

.file-icon {
  font-size: 14px;
}

.selected-row {
  background: var(--primary-soft) !important;
}

.editor-card {
  display: flex;
  flex-direction: column;
}

.editor-body {
  display: flex;
  height: calc(100vh - 210px);
  min-height: 440px;
  background: #fafbfc;
}

.line-gutter {
  width: 48px;
  padding: 14px 8px;
  background: #f1f5f9;
  border-right: 1px solid var(--border-color);
  color: #94a3b8;
  font-size: 12px;
  line-height: 1.65;
  text-align: right;
  user-select: none;
  overflow: hidden;
  flex-shrink: 0;
}

.code-textarea {
  flex: 1;
  border: none;
  outline: none;
  resize: none;
  padding: 14px 16px;
  font-size: 12.5px;
  line-height: 1.65;
  color: #0f172a;
  background: #ffffff;
  white-space: pre;
  overflow: auto;
}
</style>
