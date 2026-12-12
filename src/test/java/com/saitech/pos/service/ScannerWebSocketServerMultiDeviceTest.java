package com.saitech.pos.service;

import org.java_websocket.WebSocket;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class ScannerWebSocketServerMultiDeviceTest {

    private static final class FakeSocketState {
        final List<String> sentMessages = new ArrayList<>();
        final AtomicBoolean open = new AtomicBoolean(true);
    }

    private static WebSocket fakeWebSocket(FakeSocketState state) {
        return (WebSocket) Proxy.newProxyInstance(
                WebSocket.class.getClassLoader(),
                new Class<?>[]{WebSocket.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isOpen" -> state.open.get();
                    case "send" -> {
                        if (args != null && args.length > 0) {
                            state.sentMessages.add(String.valueOf(args[0]));
                        }
                        yield null;
                    }
                    case "close" -> {
                        state.open.set(false);
                        yield null;
                    }
                    case "getRemoteSocketAddress" -> InetSocketAddress.createUnresolved("127.0.0.1", 50000);
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "FakeWebSocket";
                    default -> null;
                });
    }

    @Test
    void testHybridRoutingDecisionMatrix() {
        assertTrue(ScannerWebSocketServer.shouldUseDesktopLiveMirror(true, 1, false),
                "1 device + POS Billing open + no active headless cart => 1:1 live mirror");
        assertFalse(ScannerWebSocketServer.shouldUseDesktopLiveMirror(false, 1, false),
                "POS Billing closed => headless mode");
        assertFalse(ScannerWebSocketServer.shouldUseDesktopLiveMirror(true, 2, false),
                "2+ devices connected => isolated multi-device mode");
        assertFalse(ScannerWebSocketServer.shouldUseDesktopLiveMirror(true, 1, true),
                "Device already has active headless cart => finish on headless session");
    }

    @Test
    void testMultiDevicePairingLimitReconnectAndTargetedSend() {
        ScannerWebSocketServer server = new ScannerWebSocketServer("4321");

        List<FakeSocketState> states = new ArrayList<>();
        for (int i = 1; i <= ScannerWebSocketServer.MAX_PAIRED_DEVICES; i++) {
            FakeSocketState state = new FakeSocketState();
            WebSocket ws = fakeWebSocket(state);
            server.onOpen(ws, null);
            server.onMessage(ws, "{\"type\":\"PAIR\",\"pin\":\"4321\",\"deviceId\":\"dev-" + i
                    + "\",\"deviceName\":\"Phone " + i + "\"}");
            states.add(state);
            assertTrue(state.sentMessages.stream().anyMatch(m -> m.contains("\"PAIR_OK\"")),
                    "Device " + i + " should pair successfully");
        }

        assertEquals(ScannerWebSocketServer.MAX_PAIRED_DEVICES, server.getConnectedDeviceCount());

        // 11th distinct device should be rejected with PAIR_REJECTED
        FakeSocketState extraState = new FakeSocketState();
        WebSocket extraWs = fakeWebSocket(extraState);
        server.onOpen(extraWs, null);
        server.onMessage(extraWs, "{\"type\":\"PAIR\",\"pin\":\"4321\",\"deviceId\":\"dev-11\",\"deviceName\":\"Phone 11\"}");
        assertTrue(extraState.sentMessages.stream().anyMatch(m -> m.contains("\"PAIR_REJECTED\"")));
        assertFalse(extraState.open.get());
        assertEquals(ScannerWebSocketServer.MAX_PAIRED_DEVICES, server.getConnectedDeviceCount());

        // Reconnecting existing device dev-1 should succeed and replace stale socket without increasing count
        FakeSocketState reconnectState = new FakeSocketState();
        WebSocket reconnectWs = fakeWebSocket(reconnectState);
        server.onOpen(reconnectWs, null);
        server.onMessage(reconnectWs, "{\"type\":\"PAIR\",\"pin\":\"4321\",\"deviceId\":\"dev-1\",\"deviceName\":\"Phone 1\"}");
        assertTrue(reconnectState.sentMessages.stream().anyMatch(m -> m.contains("\"PAIR_OK\"")));
        assertFalse(states.get(0).open.get(), "Old socket for dev-1 should be closed on reconnect");
        assertEquals(ScannerWebSocketServer.MAX_PAIRED_DEVICES, server.getConnectedDeviceCount());

        // sendToDevice routes only to dev-2
        states.forEach(s -> s.sentMessages.clear());
        reconnectState.sentMessages.clear();
        server.sendToDevice("dev-2", "{\"type\":\"CART_STATE\",\"items\":[]}");
        assertEquals(1, states.get(1).sentMessages.size());
        assertEquals(0, reconnectState.sentMessages.size());
        assertEquals(0, states.get(2).sentMessages.size());
    }
}
