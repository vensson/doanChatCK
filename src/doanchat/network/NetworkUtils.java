package doanchat.network;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.Locale;

/**
 * Utility methods for LAN IPv4 auto-detection, dynamic TCP/UDP port allocation,
 * and SHA-256 password hashing.
 */
public final class NetworkUtils {

    private NetworkUtils() {
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest((input == null ? "" : input).getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String detectLanIpAddress() {
        String bestCandidate = null;
        String fallbackSiteLocal = null;

        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface nif = interfaces.nextElement();
                if (!nif.isUp() || nif.isLoopback() || nif.isVirtual()) {
                    continue;
                }
                String displayName = nif.getDisplayName() != null
                        ? nif.getDisplayName().toLowerCase(Locale.ROOT)
                        : "";
                String name = nif.getName() != null
                        ? nif.getName().toLowerCase(Locale.ROOT)
                        : "";
                boolean looksVirtual = displayName.contains("vmware")
                        || displayName.contains("virtualbox")
                        || displayName.contains("vbox")
                        || displayName.contains("hyper-v")
                        || displayName.contains("vethernet")
                        || displayName.contains("docker")
                        || displayName.contains("tailscale")
                        || displayName.contains("zerotier")
                        || displayName.contains("radmin")
                        || name.contains("docker")
                        || name.contains("virbr");

                Enumeration<InetAddress> addresses = nif.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress() || addr.isLinkLocalAddress()) {
                        continue;
                    }
                    String ip = addr.getHostAddress();
                    if (addr.isSiteLocalAddress()) {
                        if (!looksVirtual) {
                            if (bestCandidate == null || ip.startsWith("192.168.")) {
                                bestCandidate = ip;
                            }
                        } else if (fallbackSiteLocal == null) {
                            fallbackSiteLocal = ip;
                        }
                    }
                }
            }
        } catch (SocketException ignored) {
        }

        if (bestCandidate != null) {
            return bestCandidate;
        }
        if (fallbackSiteLocal != null) {
            return fallbackSiteLocal;
        }
        try {
            String hostIp = InetAddress.getLocalHost().getHostAddress();
            if (hostIp != null && !hostIp.isBlank()) {
                return hostIp;
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    public static int findFreeTcpPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }

    public static int findFreeUdpPort() throws IOException {
        try (DatagramSocket socket = new DatagramSocket(0)) {
            socket.setReuseAddress(true);
            return socket.getLocalPort();
        }
    }
}
