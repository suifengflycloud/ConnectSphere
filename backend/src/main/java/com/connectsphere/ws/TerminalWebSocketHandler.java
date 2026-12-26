package com.connectsphere.ws;

import com.connectsphere.service.SshSessionManager;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jcraft.jsch.ChannelShell;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
public class TerminalWebSocketHandler extends TextWebSocketHandler {

    private static class TerminalContext {
        final String serverId;
        final ChannelShell shell;
        final OutputStream shellIn;
        final InputStream shellOut;

        TerminalContext(String serverId, ChannelShell shell, OutputStream shellIn, InputStream shellOut) {
            this.serverId = serverId;
            this.shell = shell;
            this.shellIn = shellIn;
            this.shellOut = shellOut;
        }
    }

    private final SshSessionManager sshSessionManager;
    private final ObjectMapper objectMapper;
    private final Map<String, TerminalContext> contexts = new ConcurrentHashMap<>();
    private final ExecutorService readerPool = Executors.newCachedThreadPool();

    public TerminalWebSocketHandler(SshSessionManager sshSessionManager, ObjectMapper objectMapper) {
        this.sshSessionManager = sshSessionManager;
        this.objectMapper = objectMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Map<String, String> params = parseQuery(session.getUri());
        String serverId = params.get("serverId");
        int cols = parseIntOrDefault(params.get("cols"), 120);
        int rows = parseIntOrDefault(params.get("rows"), 32);

        if (serverId == null || serverId.isBlank()) {
            sendJson(session, "error", "缺少 serverId 参数");
            session.close(CloseStatus.BAD_DATA);
            return;
        }

        try {
            ChannelShell shell = sshSessionManager.openShell(serverId, cols, rows);
            InputStream shellOut = shell.getInputStream();
            OutputStream shellIn = shell.getOutputStream();
            shell.connect(10_000);

            TerminalContext ctx = new TerminalContext(serverId, shell, shellIn, shellOut);
            contexts.put(session.getId(), ctx);

            readerPool.submit(() -> streamShellOutput(session, ctx));
        } catch (Exception e) {
            sendJson(session, "error", "无法连接终端: " + e.getMessage());
            session.close(CloseStatus.SERVER_ERROR);
        }
    }

    private void streamShellOutput(WebSocketSession wsSession, TerminalContext ctx) {
        byte[] buffer = new byte[4096];
        try {
            int read;
            while (wsSession.isOpen() && (read = ctx.shellOut.read(buffer)) != -1) {
                if (read > 0) {
                    String chunk = new String(buffer, 0, read, StandardCharsets.UTF_8);
                    sendJson(wsSession, "output", chunk);
                }
            }
        } catch (Exception ignored) {
        } finally {
            cleanup(wsSession.getId());
            try {
                if (wsSession.isOpen()) {
                    wsSession.close();
                }
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        TerminalContext ctx = contexts.get(session.getId());
        if (ctx == null || !ctx.shell.isConnected()) {
            return;
        }
        JsonNode node = objectMapper.readTree(message.getPayload());
        String type = node.path("type").asText("");

        if ("input".equals(type)) {
            String data = node.path("data").asText("");
            if (!data.isEmpty()) {
                synchronized (ctx.shellIn) {
                    ctx.shellIn.write(data.getBytes(StandardCharsets.UTF_8));
                    ctx.shellIn.flush();
                }
            }
        } else if ("resize".equals(type)) {
            int cols = node.path("cols").asInt(120);
            int rows = node.path("rows").asInt(32);
            if (cols > 0 && rows > 0) {
                ctx.shell.setPtySize(cols, rows, 0, 0);
            }
        } else if ("ping".equals(type)) {
            sendJson(session, "pong", "");
        }
    }

    public boolean sendCommandToActiveTerminal(String serverId, String command) {
        for (Map.Entry<String, TerminalContext> entry : contexts.entrySet()) {
            TerminalContext ctx = entry.getValue();
            if (serverId.equals(ctx.serverId) && ctx.shell.isConnected()) {
                try {
                    synchronized (ctx.shellIn) {
                        String line = command.endsWith("\n") ? command : command + "\n";
                        ctx.shellIn.write(line.getBytes(StandardCharsets.UTF_8));
                        ctx.shellIn.flush();
                    }
                    return true;
                } catch (Exception ignored) {
                }
            }
        }
        return false;
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        cleanup(session.getId());
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        cleanup(session.getId());
    }

    private void cleanup(String wsId) {
        TerminalContext ctx = contexts.remove(wsId);
        if (ctx != null) {
            try {
                ctx.shellIn.close();
            } catch (Exception ignored) {
            }
            try {
                ctx.shellOut.close();
            } catch (Exception ignored) {
            }
            if (ctx.shell.isConnected()) {
                ctx.shell.disconnect();
            }
        }
    }

    private void sendJson(WebSocketSession session, String type, String data) {
        if (!session.isOpen()) {
            return;
        }
        try {
            Map<String, String> payload = new HashMap<>();
            payload.put("type", type);
            payload.put("data", data);
            String json = objectMapper.writeValueAsString(payload);
            synchronized (session) {
                if (session.isOpen()) {
                    session.sendMessage(new TextMessage(json));
                }
            }
        } catch (Exception ignored) {
        }
    }

    private Map<String, String> parseQuery(URI uri) {
        Map<String, String> map = new HashMap<>();
        if (uri == null || uri.getRawQuery() == null) {
            return map;
        }
        for (String pair : uri.getRawQuery().split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private int parseIntOrDefault(String val, int def) {
        if (val == null) return def;
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
