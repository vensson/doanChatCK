package doanchat.model;

import java.io.Serial;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Represents a P2P Mesh Group Chat registered on CentralServer.
 */
public class GroupChat implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String groupId;
    private String groupName;
    private final String creatorUserId;
    private final Set<String> memberUserIds = new LinkedHashSet<>();
    private transient int unreadCount;
    private transient String lastMessagePreview = "";

    public GroupChat(String groupId, String groupName, String creatorUserId, List<String> members) {
        this.groupId = groupId;
        this.groupName = groupName;
        this.creatorUserId = AccountCredentials.normalizeUserId(creatorUserId);
        if (members != null) {
            for (String m : members) {
                if (m != null && !m.isBlank()) {
                    this.memberUserIds.add(AccountCredentials.normalizeUserId(m));
                }
            }
        }
        this.memberUserIds.add(this.creatorUserId);
    }

    public String getGroupId() {
        return groupId;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public String getCreatorUserId() {
        return creatorUserId;
    }

    public List<String> getMemberUserIds() {
        return new ArrayList<>(memberUserIds);
    }

    public void addMember(String userId) {
        if (userId != null && !userId.isBlank()) {
            memberUserIds.add(AccountCredentials.normalizeUserId(userId));
        }
    }

    public boolean hasMember(String userId) {
        if (userId == null) return false;
        String target = AccountCredentials.normalizeUserId(userId);
        for (String m : memberUserIds) {
            if (m.equalsIgnoreCase(target)) {
                return true;
            }
        }
        return false;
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
        return lastMessagePreview != null ? lastMessagePreview : "";
    }

    public void setLastMessagePreview(String lastMessagePreview) {
        this.lastMessagePreview = lastMessagePreview != null ? lastMessagePreview : "";
    }

    public String serializeCompact() {
        String nameB64 = Base64.getEncoder().encodeToString(groupName.getBytes(StandardCharsets.UTF_8));
        String membersJoined = String.join("~", memberUserIds);
        return String.join(",", groupId, nameB64, creatorUserId, membersJoined);
    }

    public static GroupChat deserializeCompact(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String[] parts = token.split(",", -1);
        if (parts.length < 4) {
            return null;
        }
        try {
            String gid = parts[0].trim();
            String name = new String(Base64.getDecoder().decode(parts[1].trim()), StandardCharsets.UTF_8);
            String creator = parts[2].trim();
            List<String> members = new ArrayList<>();
            if (!parts[3].isBlank()) {
                for (String m : parts[3].split("~")) {
                    if (!m.isBlank()) {
                        members.add(m.trim());
                    }
                }
            }
            return new GroupChat(gid, name, creator, members);
        } catch (Exception ex) {
            return null;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof GroupChat other)) return false;
        return groupId.equalsIgnoreCase(other.groupId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(groupId.toLowerCase());
    }
}

