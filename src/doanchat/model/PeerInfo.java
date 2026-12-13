package doanchat.model;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * Represents a peer registered on the Central Registry Server.
 * Carries both identity (@userId, displayName) and P2P network endpoints (TCP, Audio UDP, Video UDP).
 */
public class PeerInfo {
    private final String userId;
    private String displayName;
    private String ipAddress;
    private int tcpPort;
    private int audioUdpPort;
    private int videoUdpPort;
    private boolean online;
    private long lastSeenMillis;
    private int unreadCount;
    private String lastMessagePreview;
    private boolean friend;
    private boolean friendRequestIncoming;
    private boolean friendRequestOutgoing;
    private boolean blockedByMe;

    public PeerInfo(String userId, String displayName, String ipAddress,
                    int tcpPort, int audioUdpPort, int videoUdpPort, boolean online) {
        this.userId = AccountCredentials.normalizeUserId(userId);
        this.displayName = displayName != null && !displayName.isBlank() ? displayName : this.userId;
        this.ipAddress = ipAddress != null ? ipAddress : "";
        this.tcpPort = tcpPort;
        this.audioUdpPort = audioUdpPort;
        this.videoUdpPort = videoUdpPort;
        this.online = online;
        this.lastSeenMillis = System.currentTimeMillis();
        this.unreadCount = 0;
        this.lastMessagePreview = "";
    }

    public String getUserId() {
        return userId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getIpAddress() {
        return ipAddress;
    }

    public void setIpAddress(String ipAddress) {
        this.ipAddress = ipAddress;
    }

    public int getTcpPort() {
        return tcpPort;
    }

    public void setTcpPort(int tcpPort) {
        this.tcpPort = tcpPort;
    }

    public int getAudioUdpPort() {
        return audioUdpPort;
    }

    public void setAudioUdpPort(int audioUdpPort) {
        this.audioUdpPort = audioUdpPort;
    }

    public int getVideoUdpPort() {
        return videoUdpPort;
    }

    public void setVideoUdpPort(int videoUdpPort) {
        this.videoUdpPort = videoUdpPort;
    }

    public boolean isOnline() {
        return online;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }

    public long getLastSeenMillis() {
        return lastSeenMillis;
    }

    public void touch() {
        this.lastSeenMillis = System.currentTimeMillis();
    }

    public int getUnreadCount() {
        return unreadCount;
    }

    public void setUnreadCount(int unreadCount) {
        this.unreadCount = Math.max(0, unreadCount);
    }

    public void incrementUnread() {
        this.unreadCount++;
    }

    public String getLastMessagePreview() {
        return lastMessagePreview;
    }

    public void setLastMessagePreview(String lastMessagePreview) {
        this.lastMessagePreview = lastMessagePreview != null ? lastMessagePreview : "";
    }

    public boolean isFriend() {
        return friend;
    }

    public void setFriend(boolean friend) {
        this.friend = friend;
    }

    public boolean isFriendRequestIncoming() {
        return friendRequestIncoming;
    }

    public void setFriendRequestIncoming(boolean friendRequestIncoming) {
        this.friendRequestIncoming = friendRequestIncoming;
    }

    public boolean isFriendRequestOutgoing() {
        return friendRequestOutgoing;
    }

    public void setFriendRequestOutgoing(boolean friendRequestOutgoing) {
        this.friendRequestOutgoing = friendRequestOutgoing;
    }

    public boolean isBlockedByMe() {
        return blockedByMe;
    }

    public void setBlockedByMe(boolean blockedByMe) {
        this.blockedByMe = blockedByMe;
    }

    public String serializeCompact() {
        String nameB64 = Base64.getEncoder().encodeToString(displayName.getBytes(StandardCharsets.UTF_8));
        return String.join(",",
                userId,
                nameB64,
                ipAddress,
                String.valueOf(tcpPort),
                String.valueOf(audioUdpPort),
                String.valueOf(videoUdpPort),
                online ? "1" : "0"
        );
    }

    public static PeerInfo deserializeCompact(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String[] parts = token.split(",", -1);
        if (parts.length < 7) {
            return null;
        }
        try {
            String uid = parts[0].trim();
            String name = new String(Base64.getDecoder().decode(parts[1].trim()), StandardCharsets.UTF_8);
            String ip = parts[2].trim();
            int tcp = Integer.parseInt(parts[3].trim());
            int audioUdp = Integer.parseInt(parts[4].trim());
            int videoUdp = Integer.parseInt(parts[5].trim());
            boolean isOnline = "1".equals(parts[6].trim());
            if (uid.isEmpty()) {
                return null;
            }
            return new PeerInfo(uid, name, ip, tcp, audioUdp, videoUdp, isOnline);
        } catch (Exception ex) {
            return null;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PeerInfo other)) return false;
        return userId.equalsIgnoreCase(other.userId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId.toLowerCase());
    }

    @Override
    public String toString() {
        return displayName + " (" + userId + ")";
    }
}
