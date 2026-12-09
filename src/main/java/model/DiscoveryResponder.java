package model;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Consumer;

/**
 * Answers UDP broadcasts from phones looking for a workstation on the same
 * Wi-Fi, so the Android app can connect without anyone scanning a QR code.
 *
 * A phone broadcasts "WM-DISCOVER:&lt;pairing key&gt;". If the key matches, this
 * replies with the server's URL. The key stops a random device on the network
 * from learning the address; it hands out no data, because the person on the
 * phone still has to sign in before the server will answer anything.
 */
public final class DiscoveryResponder {
    private static final int BUFFER_SIZE = 512;

    private final WarehouseHttpServer server;
    private final Consumer<String> logger;

    private volatile DatagramSocket socket;
    private volatile Thread worker;

    public DiscoveryResponder(WarehouseHttpServer server, Consumer<String> logger) {
        this.server = server;
        this.logger = logger;
    }

    public synchronized void start() {
        if (worker != null) {
            return;
        }
        try {
            socket = new DatagramSocket(SyncConfig.DISCOVERY_PORT);
            socket.setBroadcast(true);
        } catch (Exception e) {
            log("Auto-discovery unavailable: " + e.getMessage());
            socket = null;
            return;
        }
        worker = new Thread(this::listenLoop, "warehouse-discovery");
        worker.setDaemon(true);
        worker.start();
        log("Auto-discovery listening on UDP " + SyncConfig.DISCOVERY_PORT);
    }

    public synchronized void stop() {
        if (socket != null) {
            socket.close();
            socket = null;
        }
        worker = null;
    }

    public boolean isRunning() {
        return socket != null && !socket.isClosed();
    }

    private void listenLoop() {
        byte[] buffer = new byte[BUFFER_SIZE];
        while (true) {
            DatagramSocket active = socket;
            if (active == null || active.isClosed()) {
                return;
            }
            try {
                var packet = new DatagramPacket(buffer, buffer.length);
                active.receive(packet);
                String message = new String(packet.getData(), packet.getOffset(),
                        packet.getLength(), StandardCharsets.UTF_8).trim();
                handleProbe(active, packet.getAddress(), packet.getPort(), message);
            } catch (Exception e) {
                if (socket == null || socket.isClosed()) {
                    return;
                }
                log("Discovery error: " + e.getMessage());
            }
        }
    }

    private void handleProbe(DatagramSocket active, InetAddress from, int fromPort, String message) {
        if (!message.startsWith(SyncConfig.DISCOVERY_REQUEST_PREFIX)) {
            return;
        }
        String key = message.substring(SyncConfig.DISCOVERY_REQUEST_PREFIX.length()).trim();
        if (!SyncConfig.pairingKey().equals(key)) {
            log("Rejected discovery probe from " + from.getHostAddress() + " (wrong pairing key)");
            return;
        }
        if (!server.isRunning() || !server.isLanEnabled()) {
            return;
        }
        String url = "http://" + pickReplyIp(from) + ":" + server.getPort();
        String reply = "{\"u\":\"" + url + "\"}";
        try {
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            active.send(new DatagramPacket(bytes, bytes.length, from, fromPort));
            log("Pointed " + from.getHostAddress() + " at " + url + " (sign-in still required)");
        } catch (Exception e) {
            log("Could not answer " + from.getHostAddress() + ": " + e.getMessage());
        }
    }

    /**
     * A laptop on both Wi-Fi and Ethernet has several addresses. Reply with the
     * one on the phone's own network, otherwise the URL we hand back is unreachable.
     */
    private static String pickReplyIp(InetAddress requester) {
        List<String> candidates = WarehouseHttpServer.detectLanIpv4Addresses();
        if (candidates.isEmpty()) {
            return "127.0.0.1";
        }
        String askerPrefix = subnetPrefix(requester.getHostAddress());
        for (String ip : candidates) {
            if (subnetPrefix(ip).equals(askerPrefix)) {
                return ip;
            }
        }
        return candidates.get(0);
    }

    private static String subnetPrefix(String ipv4) {
        int lastDot = ipv4.lastIndexOf('.');
        return lastDot < 0 ? ipv4 : ipv4.substring(0, lastDot);
    }

    private void log(String message) {
        if (logger != null) {
            logger.accept(message);
        }
    }
}
