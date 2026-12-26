<template>
  <div class="card terminal-card">
    <div class="card-header">
      <div style="display: flex; align-items: center; gap: 10px;">
        <span class="status-dot" :class="{ online: wsConnected }"></span>
        <h3 class="card-title">
          SSH 交互终端 —
          <span class="mono text-muted" style="font-weight: 500;">
            {{ username }}@{{ host }}
          </span>
        </h3>
        <span class="text-muted" style="font-size: 12px;">
          （支持 Tab 键命令与目录自动补全、Ctrl+C 中断）
        </span>
      </div>
      <div class="action-group">
        <button class="btn btn-sm" @click="reconnect">重新连接终端</button>
        <button class="btn btn-sm" @click="clearScreen">清屏</button>
      </div>
    </div>

    <div ref="termContainer" class="xterm-wrapper" @click="focusTerminal"></div>
  </div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch, nextTick } from 'vue';
import { Terminal } from '@xterm/xterm';
import { FitAddon } from '@xterm/addon-fit';
import '@xterm/xterm/css/xterm.css';

const props = defineProps<{
  serverId: string;
  host: string;
  username: string;
  connected: boolean;
  visible: boolean;
}>();

const termContainer = ref<HTMLElement | null>(null);
const wsConnected = ref(false);

let term: Terminal | null = null;
let fitAddon: FitAddon | null = null;
let ws: WebSocket | null = null;
let resizeObserver: ResizeObserver | null = null;
let pingTimer: number | null = null;
let pendingCommands: string[] = [];
let activeBoundServerId = '';

function initXterm() {
  if (!termContainer.value || term) return;

  term = new Terminal({
    cursorBlink: true,
    fontSize: 13,
    lineHeight: 1.35,
    fontFamily: '"JetBrains Mono", "SFMono-Regular", Menlo, Monaco, Consolas, "Liberation Mono", monospace',
    theme: {
      background: '#0b1120',
      foreground: '#e2e8f0',
      cursor: '#38bdf8',
      selectionBackground: 'rgba(56, 189, 248, 0.28)',
    },
    scrollback: 5000,
    convertEol: false,
  });

  fitAddon = new FitAddon();
  term.loadAddon(fitAddon);
  term.open(termContainer.value);

  // Prevent browser Tab focus ring from stealing Tab key so bash/zsh Tab completion works 100% natively
  term.attachCustomKeyEventHandler((ev: KeyboardEvent) => {
    if (ev.key === 'Tab') {
      ev.stopPropagation();
    }
    return true;
  });

  term.onData((data: string) => {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: 'input', data }));
    }
  });

  term.onResize(({ cols, rows }) => {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: 'resize', cols, rows }));
    }
  });

  resizeObserver = new ResizeObserver(() => {
    if (props.visible && fitAddon) {
      try {
        fitAddon.fit();
      } catch {
        // ignore when hidden
      }
    }
  });
  resizeObserver.observe(termContainer.value);
}

function connectWebSocket() {
  if (!props.serverId || !props.connected) return;
  initXterm();
  closeWebSocket();

  if (fitAddon && props.visible) {
    try {
      fitAddon.fit();
    } catch {
      // ignore
    }
  }

  const cols = term?.cols || 120;
  const rows = term?.rows || 32;
  const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  const wsUrl = `${proto}//${window.location.host}/ws/terminal?serverId=${encodeURIComponent(
    props.serverId
  )}&cols=${cols}&rows=${rows}`;

  activeBoundServerId = props.serverId;
  ws = new WebSocket(wsUrl);

  ws.onopen = () => {
    wsConnected.value = true;
    if (props.visible) {
      nextTick(() => {
        fitAddon?.fit();
        term?.focus();
      });
    }
    if (pendingCommands.length > 0) {
      const cmds = [...pendingCommands];
      pendingCommands = [];
      setTimeout(() => {
        for (const cmd of cmds) {
          sendRawInput(cmd.endsWith('\n') ? cmd : cmd + '\n');
        }
      }, 250);
    }
  };

  ws.onmessage = (event) => {
    try {
      const msg = JSON.parse(event.data);
      if (msg.type === 'output' && term) {
        term.write(msg.data);
      } else if (msg.type === 'error' && term) {
        term.writeln(`\r\n\x1b[31m[终端错误] ${msg.data}\x1b[0m`);
      }
    } catch {
      term?.write(event.data);
    }
  };

  ws.onclose = () => {
    wsConnected.value = false;
  };

  ws.onerror = () => {
    wsConnected.value = false;
  };

  pingTimer = window.setInterval(() => {
    if (ws && ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify({ type: 'ping' }));
    }
  }, 25000);
}

function closeWebSocket() {
  if (pingTimer !== null) {
    clearInterval(pingTimer);
    pingTimer = null;
  }
  if (ws) {
    try {
      ws.close();
    } catch {
      // ignore
    }
    ws = null;
  }
  wsConnected.value = false;
}

function sendRawInput(data: string) {
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify({ type: 'input', data }));
  }
}

function executeCommand(command: string, alreadySentByBackend = false) {
  initXterm();
  if (!ws || ws.readyState !== WebSocket.OPEN || activeBoundServerId !== props.serverId) {
    if (!alreadySentByBackend) {
      pendingCommands.push(command);
    }
    connectWebSocket();
  } else if (!alreadySentByBackend) {
    sendRawInput(command.endsWith('\n') ? command : command + '\n');
  }
  nextTick(() => {
    fitAddon?.fit();
    term?.focus();
  });
}

function reconnect() {
  term?.reset();
  connectWebSocket();
}

function clearScreen() {
  term?.clear();
  term?.focus();
}

function focusTerminal() {
  term?.focus();
}

watch(
  () => [props.serverId, props.connected],
  ([newId, isConn]) => {
    if (newId && isConn) {
      if (activeBoundServerId !== newId || !wsConnected.value) {
        term?.reset();
        connectWebSocket();
      }
    } else {
      closeWebSocket();
    }
  }
);

watch(
  () => props.visible,
  (isVisible) => {
    if (isVisible) {
      initXterm();
      if (props.connected && (!ws || ws.readyState !== WebSocket.OPEN || activeBoundServerId !== props.serverId)) {
        connectWebSocket();
      }
      nextTick(() => {
        setTimeout(() => {
          fitAddon?.fit();
          term?.focus();
        }, 40);
      });
    }
  }
);

onMounted(() => {
  initXterm();
  if (props.connected && props.serverId) {
    connectWebSocket();
  }
});

onBeforeUnmount(() => {
  closeWebSocket();
  resizeObserver?.disconnect();
  term?.dispose();
  term = null;
});

defineExpose({
  executeCommand,
  focusTerminal,
});
</script>

<style scoped>
.terminal-card {
  display: flex;
  flex-direction: column;
}

.xterm-wrapper {
  background: #0b1120;
  padding: 10px 14px;
  height: calc(100vh - 175px);
  min-height: 440px;
  width: 100%;
}
</style>
