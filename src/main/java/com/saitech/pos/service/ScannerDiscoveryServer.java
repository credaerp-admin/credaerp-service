package com.saitech.pos.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * UDP broadcast server for LAN auto-discovery of the CredaERP desktop.
 *
 * <p>Behaviour:</p>
 * <ul>
 *   <li>Broadcasts the endpoint-only discovery payload every 5 s to 255.255.255.255:9091.</li>
 *   <li>Listens on UDP port 9091 for {@code DISCOVER} packets from phones and replies directly.</li>
 * </ul>
 *
 * <p>The Flutter mobile app listens on UDP 9091 and parses the broadcast payload to
 * auto-fill the connection form without exposing the pairing PIN on the LAN. The
 * PIN is supplied through the QR pairing flow or entered manually.</p>
 */
public class ScannerDiscoveryServer {

    private static final Logger logger = LoggerFactory.getLogger(ScannerDiscoveryServer.class);
    private static final int    UDP_PORT            = 9091;
    private static final int    WS_PORT             = 9090;
    private static final int    BROADCAST_INTERVAL  = 5;   // seconds
    private static final String DISCOVER_REQUEST    = "DISCOVER";
    private static final String PAYLOAD_PREFIX      = "AROGYA_POS_DISCOVERY:";

    private final AtomicBoolean running = new AtomicBoolean(false);

    private ScheduledExecutorService broadcastScheduler;
    private Thread listenThread;
    private DatagramSocket listenSocket;

    public ScannerDiscoveryServer(String pairingPin) {
    }

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    public void start() {
        if (!running.compareAndSet(false, true)) {
            logger.warn("ScannerDiscoveryServer already running");
            return;
        }

        // Periodic broadcast thread
        broadcastScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "ScannerDiscovery-Broadcast");
            t.setDaemon(true);
            return t;
        });
        broadcastScheduler.scheduleAtFixedRate(
                this::broadcastPresence, 0, BROADCAST_INTERVAL, TimeUnit.SECONDS);

        // Listen thread (respond to DISCOVER probes from phones)
        listenThread = new Thread(this::listenLoop, "ScannerDiscovery-Listen");
        listenThread.setDaemon(true);
        listenThread.start();

        logger.info("ScannerDiscoveryServer started (UDP port {})", UDP_PORT);
    }

    public void stop() {
        running.set(false);
        if (broadcastScheduler != null) {
            broadcastScheduler.shutdownNow();
            broadcastScheduler = null;
        }
        if (listenSocket != null && !listenSocket.isClosed()) {
            listenSocket.close();
        }
        logger.info("ScannerDiscoveryServer stopped");
    }

    // ── Broadcast ─────────────────────────────────────────────────────────────

    private void broadcastPresence() {
        String localIp = getLocalIp();
        if (localIp == null) return;

        String message = discoveryPayload(localIp);
        byte[] data = message.getBytes(StandardCharsets.UTF_8);

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            DatagramPacket packet = new DatagramPacket(
                    data, data.length, InetAddress.getByName("255.255.255.255"), UDP_PORT);
            socket.send(packet);
            logger.trace("Discovery broadcast: {}", message);
        } catch (Exception e) {
            logger.debug("Discovery broadcast error: {}", e.getMessage());
        }
    }

    // ── Listen Loop ───────────────────────────────────────────────────────────

    private void listenLoop() {
        try {
            listenSocket = new DatagramSocket(UDP_PORT);
            listenSocket.setSoTimeout(3000);
            byte[] buf = new byte[256];

            while (running.get()) {
                try {
                    DatagramPacket packet = new DatagramPacket(buf, buf.length);
                    listenSocket.receive(packet);
                    String received = new String(
                            packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8).trim();

                    if (DISCOVER_REQUEST.equals(received)) {
                        String localIp = getLocalIp();
                        if (localIp != null) {
                            String reply = discoveryPayload(localIp);
                            byte[] replyData = reply.getBytes(StandardCharsets.UTF_8);
                            DatagramPacket replyPacket = new DatagramPacket(
                                    replyData, replyData.length, packet.getAddress(), packet.getPort());
                            listenSocket.send(replyPacket);
                            logger.info("Replied to DISCOVER from {}", packet.getAddress().getHostAddress());
                        }
                    }
                } catch (java.net.SocketTimeoutException ignored) {
                    // Normal 3-second timeout — loop again to check running flag
                } catch (Exception e) {
                    if (running.get()) logger.warn("Discovery listen error: {}", e.getMessage());
                }
            }
        } catch (SocketException e) {
            if (running.get()) logger.error("Discovery listen socket failed", e);
        }
    }

    private String discoveryPayload(String localIp) {
        return PAYLOAD_PREFIX + localIp + ":" + WS_PORT;
    }

    // ── Utility ───────────────────────────────────────────────────────────────

    /**
     * Returns the most likely reachable private IPv4 LAN address.
     *
     * macOS and Windows machines commonly have VPN, Docker, VMware and
     * virtual adapter addresses in addition to the Wi-Fi/Ethernet address.
     * Returning the first interface made the QR code point at an unreachable
     * adapter, even though the WebSocket server itself was healthy.
     */
    public static String getLocalIp() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            List<AddressCandidate> candidates = new ArrayList<>();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (ni.isLoopback() || !ni.isUp()) continue;
                Enumeration<InetAddress> addresses = ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (addr instanceof java.net.Inet4Address
                            && !addr.isLoopbackAddress()
                            && !addr.isLinkLocalAddress()) {
                        String ip = addr.getHostAddress();
                        int score = privateAddressScore(ip);
                        String name = ni.getName().toLowerCase(java.util.Locale.ROOT);
                        if (name.contains("utun") || name.contains("tun")
                                || name.contains("tap") || name.contains("docker")
                                || name.contains("vmnet") || name.contains("vbox")) {
                            score -= 100;
                        }
                        candidates.add(new AddressCandidate(ip, score));
                    }
                }
            }
            return candidates.stream()
                    .max(Comparator.comparingInt(AddressCandidate::score))
                    .map(AddressCandidate::ip)
                    .orElse(null);
        } catch (SocketException e) {
            logger.warn("Could not determine local IP: {}", e.getMessage());
        }
        return null;
    }

    private static int privateAddressScore(String ip) {
        if (ip.startsWith("192.168.")) return 40;
        if (ip.startsWith("10.")) return 30;
        if (ip.matches("172\\.(1[6-9]|2[0-9]|3[0-1])\\..*")) return 20;
        return 0;
    }

    private record AddressCandidate(String ip, int score) {}
}
