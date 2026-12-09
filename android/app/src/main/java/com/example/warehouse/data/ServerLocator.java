package com.example.warehouse.data;

import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/**
 * Finds a server to talk to without the user doing anything.
 *
 * Tried in order:
 *   1. the server we used last time, if it still answers
 *   2. the hosted central server, whenever the phone has internet
 *   3. a workstation on the same Wi-Fi, found by UDP broadcast
 *
 * This only looks for an address. Nothing here can read or change warehouse
 * data: that needs the signed-in user's session token. If all three fail the
 * app stays offline and keeps queueing writes, which is why none of this throws.
 */
public final class ServerLocator {
    private static final int REPLY_BUFFER = 512;

    public record Endpoint(String url, String source) {
    }

    private ServerLocator() {
    }

    /** Runs network calls, so never call this from the main thread. */
    public static Endpoint discover(RemoteWarehouseClient remote) {
        Endpoint saved = trySaved(remote);
        if (saved != null) {
            return saved;
        }
        Endpoint cloud = tryCloud();
        if (cloud != null) {
            return cloud;
        }
        return SyncConfig.lanDiscoveryEnabled() ? tryLan() : null;
    }

    private static Endpoint trySaved(RemoteWarehouseClient remote) {
        String url = remote.getServerUrl().trim();
        if (url.isEmpty()) {
            return null;
        }
        return RemoteWarehouseClient.isServerThere(url)
                ? new Endpoint(url, "last used server")
                : null;
    }

    private static Endpoint tryCloud() {
        if (!SyncConfig.hasCloudServer()) {
            return null;
        }
        String url = SyncConfig.cloudBaseUrl().trim();
        return RemoteWarehouseClient.isServerThere(url)
                ? new Endpoint(url, "central cloud server")
                : null;
    }

    /**
     * Shouts on the local network and waits for a workstation to answer.
     * The reply carries the server's address, so nothing is set up by hand.
     */
    private static Endpoint tryLan() {
        byte[] probe = (SyncConfig.DISCOVERY_REQUEST_PREFIX + SyncConfig.PAIRING_KEY)
                .getBytes(StandardCharsets.UTF_8);

        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            socket.setSoTimeout(SyncConfig.DISCOVERY_TIMEOUT_MS);

            for (InetAddress target : broadcastTargets()) {
                try {
                    socket.send(new DatagramPacket(probe, probe.length, target, SyncConfig.DISCOVERY_PORT));
                } catch (Exception ignored) {
                    // Some interfaces refuse broadcasts; the others may still work.
                }
            }

            long deadline = System.currentTimeMillis() + SyncConfig.DISCOVERY_TIMEOUT_MS;
            byte[] buffer = new byte[REPLY_BUFFER];
            while (System.currentTimeMillis() < deadline) {
                var reply = new DatagramPacket(buffer, buffer.length);
                socket.receive(reply);
                String text = new String(reply.getData(), reply.getOffset(),
                        reply.getLength(), StandardCharsets.UTF_8).trim();
                Endpoint found = parseReply(text);
                if (found != null) {
                    return found;
                }
            }
        } catch (Exception ignored) {
            // Timeout or no network: caller falls back to offline mode.
        }
        return null;
    }

    private static Endpoint parseReply(String text) {
        try {
            JSONObject obj = new JSONObject(text);
            String url = obj.optString("u", "").trim();
            if (url.isEmpty()) {
                return null;
            }
            return RemoteWarehouseClient.isServerThere(url)
                    ? new Endpoint(url, "workstation on this Wi-Fi")
                    : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 255.255.255.255 is blocked on some Wi-Fi networks, so also target each
     * interface's own broadcast address.
     */
    private static List<InetAddress> broadcastTargets() {
        var targets = new ArrayList<InetAddress>();
        try {
            targets.add(InetAddress.getByName("255.255.255.255"));
        } catch (Exception ignored) {
        }
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                for (InterfaceAddress addr : iface.getInterfaceAddresses()) {
                    InetAddress broadcast = addr.getBroadcast();
                    if (broadcast != null) {
                        targets.add(broadcast);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return targets;
    }
}
