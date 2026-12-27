const { app, BrowserWindow, dialog, shell } = require('electron');
const { spawn, spawnSync } = require('child_process');
const path = require('path');
const fs = require('fs');
const net = require('net');
const http = require('http');

let mainWindow = null;
let backendProcess = null;
let backendPort = 18080;
let isQuitting = false;
const startupLogs = [];

// Ensure single desktop instance
const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
    }
  });
}

function resolveBundledPaths() {
  const isWin = process.platform === 'win32';
  const javaBinName = isWin ? 'java.exe' : 'java';

  if (app.isPackaged) {
    const jreHome = path.join(process.resourcesPath, 'jre');
    const javaExe = path.join(jreHome, 'bin', javaBinName);
    const jarPath = path.join(process.resourcesPath, 'backend', 'connectsphere.jar');
    return { jreHome, javaExe, jarPath };
  }

  // Local development fallback
  const localJreHome = path.join(__dirname, 'bundle', 'jre');
  const localJavaExe = path.join(localJreHome, 'bin', javaBinName);
  const devJar = fs.existsSync(path.join(__dirname, 'bundle', 'backend', 'connectsphere.jar'))
    ? path.join(__dirname, 'bundle', 'backend', 'connectsphere.jar')
    : path.join(__dirname, '..', 'backend', 'target', 'connectsphere.jar');

  return {
    jreHome: fs.existsSync(localJreHome) ? localJreHome : '',
    javaExe: fs.existsSync(localJavaExe) ? localJavaExe : javaBinName,
    jarPath: devJar,
  };
}

function findAvailablePort(preferredPort) {
  return new Promise((resolve, reject) => {
    const tryListen = (portToTry) => {
      const srv = net.createServer();
      srv.unref();
      srv.on('error', () => {
        if (portToTry !== 0) {
          tryListen(0);
        } else {
          reject(new Error('无法分配本地监听端口'));
        }
      });
      srv.listen(portToTry, '127.0.0.1', () => {
        const assigned = srv.address().port;
        srv.close(() => resolve(assigned));
      });
    };
    tryListen(preferredPort);
  });
}

function startEmbeddedBackend(port) {
  const { jreHome, javaExe, jarPath } = resolveBundledPaths();

  if (!fs.existsSync(jarPath)) {
    throw new Error(`未找到内置后端程序包: ${jarPath}`);
  }
  if (app.isPackaged && !fs.existsSync(javaExe)) {
    throw new Error(`未找到内置 Java 运行环境: ${javaExe}`);
  }

  // Shield embedded JRE from any conflicting JAVA_HOME / JAVA_TOOL_OPTIONS on user's machine
  const cleanEnv = { ...process.env };
  if (jreHome) {
    cleanEnv.JAVA_HOME = jreHome;
  }
  delete cleanEnv._JAVA_OPTIONS;
  delete cleanEnv.JAVA_TOOL_OPTIONS;
  delete cleanEnv.JDK_JAVA_OPTIONS;
  delete cleanEnv.CLASSPATH;

  const args = [
    '-Dfile.encoding=UTF-8',
    '-Xms64m',
    '-Xmx512m',
    '-jar',
    jarPath,
    '--server.address=127.0.0.1',
    `--server.port=${port}`,
  ];

  backendProcess = spawn(javaExe, args, {
    env: cleanEnv,
    windowsHide: true,
    stdio: ['ignore', 'pipe', 'pipe'],
  });

  const appendLog = (chunk) => {
    const text = chunk.toString('utf8');
    startupLogs.push(text);
    if (startupLogs.length > 40) startupLogs.shift();
  };

  backendProcess.stdout.on('data', appendLog);
  backendProcess.stderr.on('data', appendLog);

  backendProcess.on('exit', (code) => {
    backendProcess = null;
    if (!isQuitting && code !== 0) {
      dialog.showErrorBox(
        'ConnectSphere 本地服务异常退出',
        `内置后端进程已退出 (code=${code})。\n\n诊断日志:\n${startupLogs.join('').slice(-800)}`
      );
      app.quit();
    }
  });
}

function waitForBackendReady(port, timeoutMs = 35000) {
  const start = Date.now();
  return new Promise((resolve, reject) => {
    const check = () => {
      if (!backendProcess && !isQuitting) {
        return reject(new Error('内置后端进程启动失败:\n' + startupLogs.join('').slice(-600)));
      }
      const req = http.get(`http://127.0.0.1:${port}/api/servers`, (res) => {
        res.resume();
        if (res.statusCode === 200) {
          resolve();
        } else {
          retry();
        }
      });
      req.on('error', retry);
      req.setTimeout(1000, () => {
        req.destroy();
        retry();
      });
    };

    const retry = () => {
      if (Date.now() - start > timeoutMs) {
        reject(new Error('等待内置后端启动超时'));
      } else {
        setTimeout(check, 160);
      }
    };

    check();
  });
}

function stopEmbeddedBackend() {
  if (!backendProcess || !backendProcess.pid) return;
  const pid = backendProcess.pid;
  backendProcess = null;

  try {
    if (process.platform === 'win32') {
      spawnSync('taskkill', ['/PID', String(pid), '/T', '/F'], {
        windowsHide: true,
        stdio: 'ignore',
      });
    } else {
      process.kill(pid, 'SIGTERM');
    }
  } catch {
    // Process already exited
  }
}

async function createMainWindow() {
  mainWindow = new BrowserWindow({
    width: 1380,
    height: 860,
    minWidth: 1024,
    minHeight: 680,
    title: 'ConnectSphere',
    icon: path.join(__dirname, 'icon.ico'),
    autoHideMenuBar: true,
    backgroundColor: '#f5f7fa',
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false,
    },
  });

  mainWindow.setMenuBarVisibility(false);
  await mainWindow.loadFile(path.join(__dirname, 'splash.html'));

  // Open external links in system browser if any
  mainWindow.webContents.setWindowOpenHandler(({ url }) => {
    if (url.startsWith('http://127.0.0.1:')) {
      return { action: 'allow' };
    }
    shell.openExternal(url);
    return { action: 'deny' };
  });

  try {
    backendPort = await findAvailablePort(18080);
    startEmbeddedBackend(backendPort);
    await waitForBackendReady(backendPort);
    if (mainWindow && !mainWindow.isDestroyed()) {
      await mainWindow.loadURL(`http://127.0.0.1:${backendPort}`);
    }
  } catch (err) {
    dialog.showErrorBox('ConnectSphere 启动失败', err.message || String(err));
    isQuitting = true;
    stopEmbeddedBackend();
    app.quit();
  }
}

app.whenReady().then(() => {
  if (gotLock) {
    createMainWindow();
  }
});

app.on('before-quit', () => {
  isQuitting = true;
  stopEmbeddedBackend();
});

app.on('window-all-closed', () => {
  isQuitting = true;
  stopEmbeddedBackend();
  app.quit();
});
