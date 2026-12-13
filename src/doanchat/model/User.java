package doanchat.model;

/**
 * Represents the currently authenticated local user and their P2P network endpoints.
 */
public class User {
    private final String userId;        // Unique @handle
    private final String displayName;   // Unicode display name
    private final String ipAddress;
    private final int tcpPort;
    private final int audioUdpPort;
    private final int videoUdpPort;
    private volatile boolean online;

    public User(String userId, String displayName, String ipAddress,
                int tcpPort, int audioUdpPort, int videoUdpPort) {
        this.userId = AccountCredentials.normalizeUserId(userId);
        this.displayName = displayName;
        this.ipAddress = ipAddress;
        this.tcpPort = tcpPort;
        this.audioUdpPort = audioUdpPort;
        this.videoUdpPort = videoUdpPort;
        this.online = true;
    }

    public String getUserId() {
        return userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public int getTcpPort() {
        return tcpPort;
    }

    public int getAudioUdpPort() {
        return audioUdpPort;
    }

    public int getVideoUdpPort() {
        return videoUdpPort;
    }

    public boolean isOnline() {
        return online;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }

    public PeerInfo toPeerInfo() {
        return new PeerInfo(userId, displayName, ipAddress, tcpPort, audioUdpPort, videoUdpPort, online);
    }

    @Override
    public String toString() {
        return displayName + " (" + userId + ") [" + ipAddress + ":" + tcpPort + "]";
    }
}
