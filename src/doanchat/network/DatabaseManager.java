package doanchat.network;

import doanchat.model.AccountCredentials;
import doanchat.model.ChatMessage;
import doanchat.model.GroupChat;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * JDBC Database Manager for HelloChat backed by MySQL / MariaDB (XAMPP).
 * Auto-creates database 'hellochat_db' and all tables, stores salted PBKDF2-HMAC-SHA256
 * encrypted passwords, friends, friend requests, blocked users, groups, and chat messages.
 */
public class DatabaseManager {

    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 3306;
    public static final String DEFAULT_DB_NAME = "hellochat_db";
    public static final String DEFAULT_USER = "root";
    public static final String DEFAULT_PASS = "";

    private static final int PBKDF2_ITERATIONS = 65536;
    private static final int PBKDF2_KEY_BITS = 256;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final String host;
    private final int port;
    private final String dbName;
    private final String dbUser;
    private final String dbPass;

    public DatabaseManager() {
        this(DEFAULT_HOST, DEFAULT_PORT, DEFAULT_DB_NAME, DEFAULT_USER, DEFAULT_PASS);
    }

    public DatabaseManager(String host, int port, String dbName, String dbUser, String dbPass) {
        this.host = host;
        this.port = port;
        this.dbName = dbName;
        this.dbUser = dbUser;
        this.dbPass = dbPass;
    }

    public String getDbDisplayInfo() {
        return "MySQL " + host + ":" + port + "/" + dbName;
    }

    /**
     * Connects to MySQL server, creates hellochat_db if missing, and initializes all tables.
     */
    public void initializeDatabase() throws SQLException {
        String serverUrl = "jdbc:mysql://" + host + ":" + port
                + "/?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true&useSSL=false";
        try (Connection conn = DriverManager.getConnection(serverUrl, dbUser, dbPass);
             Statement st = conn.createStatement()) {
            st.executeUpdate("CREATE DATABASE IF NOT EXISTS `" + dbName + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }

        try (Connection conn = getConnection(); Statement st = conn.createStatement()) {
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS users (
                    user_id VARCHAR(32) NOT NULL PRIMARY KEY,
                    display_name VARCHAR(80) NOT NULL,
                    password_hash VARCHAR(200) NOT NULL,
                    created_at BIGINT NOT NULL
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS friends (
                    user_id VARCHAR(32) NOT NULL,
                    friend_id VARCHAR(32) NOT NULL,
                    created_at BIGINT NOT NULL,
                    PRIMARY KEY (user_id, friend_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS friend_requests (
                    sender_id VARCHAR(32) NOT NULL,
                    receiver_id VARCHAR(32) NOT NULL,
                    created_at BIGINT NOT NULL,
                    PRIMARY KEY (sender_id, receiver_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS blocked_users (
                    blocker_id VARCHAR(32) NOT NULL,
                    blocked_id VARCHAR(32) NOT NULL,
                    created_at BIGINT NOT NULL,
                    PRIMARY KEY (blocker_id, blocked_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS chat_groups (
                    group_id VARCHAR(32) NOT NULL PRIMARY KEY,
                    group_name VARCHAR(120) NOT NULL,
                    creator_id VARCHAR(32) NOT NULL,
                    created_at BIGINT NOT NULL
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS group_members (
                    group_id VARCHAR(32) NOT NULL,
                    user_id VARCHAR(32) NOT NULL,
                    PRIMARY KEY (group_id, user_id)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """);
            st.executeUpdate("""
                CREATE TABLE IF NOT EXISTS messages (
                    msg_id VARCHAR(64) NOT NULL PRIMARY KEY,
                    conversation_type VARCHAR(16) NOT NULL,
                    group_id VARCHAR(32) NULL,
                    sender_id VARCHAR(32) NOT NULL,
                    sender_name VARCHAR(80) NOT NULL,
                    receiver_id VARCHAR(32) NULL,
                    msg_type VARCHAR(16) NOT NULL,
                    content TEXT NOT NULL,
                    file_name VARCHAR(255) NULL,
                    file_size BIGINT NOT NULL DEFAULT 0,
                    recalled TINYINT(1) NOT NULL DEFAULT 0,
                    timestamp_ms BIGINT NOT NULL,
                    INDEX idx_msg_direct (sender_id, receiver_id, timestamp_ms),
                    INDEX idx_msg_group (group_id, timestamp_ms)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
            """);
        }
    }

    public Connection getConnection() throws SQLException {
        String url = "jdbc:mysql://" + host + ":" + port + "/" + dbName
                + "?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true&useSSL=false";
        return DriverManager.getConnection(url, dbUser, dbPass);
    }

    // ==================== Salted PBKDF2-HMAC-SHA256 Password Hashing ====================

    /**
     * Encrypts an incoming password (or client-side SHA-256 digest) with a unique random 16-byte salt
     * using PBKDF2WithHmacSHA256 (65,536 iterations) before storing in MySQL.
     */
    public static String hashPasswordSalted(String rawOrSha256Input) {
        try {
            byte[] salt = new byte[16];
            SECURE_RANDOM.nextBytes(salt);
            PBEKeySpec spec = new PBEKeySpec(rawOrSha256Input.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS);
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            byte[] derived = skf.generateSecret(spec).getEncoded();
            return "pbkdf2$" + Base64.getEncoder().encodeToString(salt) + "$" + Base64.getEncoder().encodeToString(derived);
        } catch (Exception ex) {
            throw new IllegalStateException("PBKDF2 hashing failed", ex);
        }
    }

    public static boolean verifyPassword(String rawOrSha256Input, String storedHash) {
        if (rawOrSha256Input == null || storedHash == null) return false;
        if (storedHash.startsWith("pbkdf2$")) {
            String[] parts = storedHash.split("\\$");
            if (parts.length != 3) return false;
            try {
                byte[] salt = Base64.getDecoder().decode(parts[1]);
                byte[] expected = Base64.getDecoder().decode(parts[2]);
                PBEKeySpec spec = new PBEKeySpec(rawOrSha256Input.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS);
                SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
                byte[] actual = skf.generateSecret(spec).getEncoded();
                if (actual.length != expected.length) return false;
                int diff = 0;
                for (int i = 0; i < actual.length; i++) diff |= actual[i] ^ expected[i];
                return diff == 0;
            } catch (Exception ex) {
                return false;
            }
        }
        return storedHash.equalsIgnoreCase(rawOrSha256Input);
    }

    // ==================== Users CRUD ====================

    public Map<String, AccountCredentials> loadAllUsers() throws SQLException {
        Map<String, AccountCredentials> map = new LinkedHashMap<>();
        String sql = "SELECT user_id, display_name, password_hash, created_at FROM users";
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                AccountCredentials acc = new AccountCredentials(
                        rs.getString("user_id"),
                        rs.getString("display_name"),
                        rs.getString("password_hash"),
                        rs.getLong("created_at")
                );
                map.put(acc.getCanonicalKey(), acc);
            }
        }
        return map;
    }

    public void insertUser(AccountCredentials acc) throws SQLException {
        String sql = "INSERT INTO users (user_id, display_name, password_hash, created_at) VALUES (?, ?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, acc.getUserId());
            ps.setString(2, acc.getDisplayName());
            ps.setString(3, acc.getPasswordHash());
            ps.setLong(4, acc.getCreatedAtMillis());
            ps.executeUpdate();
        }
    }

    public void updateUserPassword(String userId, String saltedPasswordHash) throws SQLException {
        String sql = "UPDATE users SET password_hash = ? WHERE LOWER(user_id) = LOWER(?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, saltedPasswordHash);
            ps.setString(2, userId);
            ps.executeUpdate();
        }
    }

    public void deleteUserCascade(String userId) throws SQLException {
        String key = userId.toLowerCase();
        try (Connection conn = getConnection()) {
            execDelete(conn, "DELETE FROM users WHERE LOWER(user_id) = ?", key);
            execDelete(conn, "DELETE FROM friends WHERE LOWER(user_id) = ? OR LOWER(friend_id) = ?", key, key);
            execDelete(conn, "DELETE FROM friend_requests WHERE LOWER(sender_id) = ? OR LOWER(receiver_id) = ?", key, key);
            execDelete(conn, "DELETE FROM blocked_users WHERE LOWER(blocker_id) = ? OR LOWER(blocked_id) = ?", key, key);
            execDelete(conn, "DELETE FROM group_members WHERE LOWER(user_id) = ?", key);
        }
    }

    // ==================== Friends, Requests & Blocks ====================

    public Map<String, Set<String>> loadAllFriends() throws SQLException {
        Map<String, Set<String>> map = new HashMap<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT user_id, friend_id FROM friends");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.computeIfAbsent(rs.getString(1).toLowerCase(), k -> new HashSet<>())
                        .add(rs.getString(2).toLowerCase());
            }
        }
        return map;
    }

    public void addMutualFriends(String u1, String u2) throws SQLException {
        String sql = "INSERT IGNORE INTO friends (user_id, friend_id, created_at) VALUES (?, ?, ?)";
        long now = System.currentTimeMillis();
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, u1.toLowerCase()); ps.setString(2, u2.toLowerCase()); ps.setLong(3, now);
            ps.addBatch();
            ps.setString(1, u2.toLowerCase()); ps.setString(2, u1.toLowerCase()); ps.setLong(3, now);
            ps.addBatch();
            ps.executeBatch();
        }
    }

    public void removeMutualFriends(String u1, String u2) throws SQLException {
        try (Connection conn = getConnection()) {
            execDelete(conn, "DELETE FROM friends WHERE (user_id = ? AND friend_id = ?) OR (user_id = ? AND friend_id = ?)",
                    u1.toLowerCase(), u2.toLowerCase(), u2.toLowerCase(), u1.toLowerCase());
        }
    }

    public Map<String, Set<String>> loadAllIncomingFriendRequests() throws SQLException {
        Map<String, Set<String>> map = new HashMap<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT sender_id, receiver_id FROM friend_requests");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.computeIfAbsent(rs.getString("receiver_id").toLowerCase(), k -> new HashSet<>())
                        .add(rs.getString("sender_id").toLowerCase());
            }
        }
        return map;
    }

    public void insertFriendRequest(String senderId, String receiverId) throws SQLException {
        String sql = "INSERT IGNORE INTO friend_requests (sender_id, receiver_id, created_at) VALUES (?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, senderId.toLowerCase());
            ps.setString(2, receiverId.toLowerCase());
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    public void deleteFriendRequest(String senderId, String receiverId) throws SQLException {
        try (Connection conn = getConnection()) {
            execDelete(conn, "DELETE FROM friend_requests WHERE sender_id = ? AND receiver_id = ?",
                    senderId.toLowerCase(), receiverId.toLowerCase());
        }
    }

    public Map<String, Set<String>> loadAllBlockedUsers() throws SQLException {
        Map<String, Set<String>> map = new HashMap<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT blocker_id, blocked_id FROM blocked_users");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.computeIfAbsent(rs.getString("blocker_id").toLowerCase(), k -> new HashSet<>())
                        .add(rs.getString("blocked_id").toLowerCase());
            }
        }
        return map;
    }

    public void insertBlock(String blockerId, String blockedId) throws SQLException {
        String sql = "INSERT IGNORE INTO blocked_users (blocker_id, blocked_id, created_at) VALUES (?, ?, ?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, blockerId.toLowerCase());
            ps.setString(2, blockedId.toLowerCase());
            ps.setLong(3, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    public void deleteBlock(String blockerId, String blockedId) throws SQLException {
        try (Connection conn = getConnection()) {
            execDelete(conn, "DELETE FROM blocked_users WHERE blocker_id = ? AND blocked_id = ?",
                    blockerId.toLowerCase(), blockedId.toLowerCase());
        }
    }

    // ==================== Groups ====================

    public Map<String, GroupChat> loadAllGroups() throws SQLException {
        Map<String, GroupChat> groups = new LinkedHashMap<>();
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT group_id, group_name, creator_id FROM chat_groups");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String gid = rs.getString("group_id");
                groups.put(gid, new GroupChat(gid, rs.getString("group_name"), rs.getString("creator_id"), List.of()));
            }
        }
        try (Connection conn = getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT group_id, user_id FROM group_members");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                GroupChat g = groups.get(rs.getString("group_id"));
                if (g != null) g.addMember(rs.getString("user_id"));
            }
        }
        return groups;
    }

    public void insertGroup(GroupChat group) throws SQLException {
        try (Connection conn = getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO chat_groups (group_id, group_name, creator_id, created_at) VALUES (?, ?, ?, ?)")) {
                ps.setString(1, group.getGroupId());
                ps.setString(2, group.getGroupName());
                ps.setString(3, group.getCreatorUserId());
                ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT IGNORE INTO group_members (group_id, user_id) VALUES (?, ?)")) {
                for (String member : group.getMemberUserIds()) {
                    ps.setString(1, group.getGroupId());
                    ps.setString(2, member);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
    }

    // ==================== Messages & Recall History ====================

    public void saveMessage(String msgId, String conversationType, String groupId,
                            String senderId, String senderName, String receiverId,
                            String msgType, String content, String fileName, long fileSize,
                            long timestampMs) throws SQLException {
        String sql = """
            INSERT IGNORE INTO messages
            (msg_id, conversation_type, group_id, sender_id, sender_name, receiver_id, msg_type, content, file_name, file_size, recalled, timestamp_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?)
        """;
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, msgId);
            ps.setString(2, conversationType);
            ps.setString(3, (groupId == null || groupId.isBlank()) ? null : groupId);
            ps.setString(4, senderId);
            ps.setString(5, senderName);
            ps.setString(6, (receiverId == null || receiverId.isBlank()) ? null : receiverId);
            ps.setString(7, msgType);
            ps.setString(8, content);
            ps.setString(9, (fileName == null || fileName.isBlank()) ? null : fileName);
            ps.setLong(10, fileSize);
            ps.setLong(11, timestampMs);
            ps.executeUpdate();
        }
    }

    public void markMessageRecalled(String msgId, String requesterUserId) throws SQLException {
        String sql = "UPDATE messages SET recalled = 1, content = 'Tin nhắn đã được thu hồi', file_name = NULL, file_size = 0 "
                + "WHERE msg_id = ? AND LOWER(sender_id) = LOWER(?)";
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, msgId);
            ps.setString(2, requesterUserId);
            ps.executeUpdate();
        }
    }

    /**
     * Loads all direct and group messages visible to the specified user, ordered chronologically.
     */
    public List<ChatMessage> loadMessagesForUser(String userId, Set<String> memberGroupIds) throws SQLException {
        List<ChatMessage> results = new ArrayList<>();
        String userKey = userId.toLowerCase();

        // 1. Direct messages where user is sender or receiver
        String directSql = """
            SELECT msg_id, sender_id, sender_name, receiver_id, msg_type, content, file_name, file_size, recalled, timestamp_ms
            FROM messages
            WHERE conversation_type = 'DIRECT' AND (LOWER(sender_id) = ? OR LOWER(receiver_id) = ?)
            ORDER BY timestamp_ms ASC
        """;
        try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(directSql)) {
            ps.setString(1, userKey);
            ps.setString(2, userKey);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String senderId = rs.getString("sender_id");
                    String receiverId = rs.getString("receiver_id");
                    boolean incoming = !senderId.equalsIgnoreCase(userId);
                    String convKey = incoming ? senderId.toLowerCase() : receiverId.toLowerCase();
                    results.add(mapRowToChatMessage(rs, convKey, incoming));
                }
            }
        }

        // 2. Group messages for groups the user belongs to
        if (memberGroupIds != null && !memberGroupIds.isEmpty()) {
            String placeholders = String.join(",", memberGroupIds.stream().map(g -> "?").toList());
            String groupSql = "SELECT msg_id, group_id, sender_id, sender_name, msg_type, content, file_name, file_size, recalled, timestamp_ms "
                    + "FROM messages WHERE conversation_type = 'GROUP' AND group_id IN (" + placeholders + ") ORDER BY timestamp_ms ASC";
            try (Connection conn = getConnection(); PreparedStatement ps = conn.prepareStatement(groupSql)) {
                int idx = 1;
                for (String gid : memberGroupIds) ps.setString(idx++, gid);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String senderId = rs.getString("sender_id");
                        String gid = rs.getString("group_id");
                        boolean incoming = !senderId.equalsIgnoreCase(userId);
                        results.add(mapRowToChatMessage(rs, gid.toLowerCase(), incoming));
                    }
                }
            }
        }

        results.sort((a, b) -> Long.compare(a.getTimestampMillis(), b.getTimestampMillis()));
        return results;
    }

    private ChatMessage mapRowToChatMessage(ResultSet rs, String convKey, boolean incoming) throws SQLException {
        String msgId = rs.getString("msg_id");
        String senderId = rs.getString("sender_id");
        String senderName = rs.getString("sender_name");
        String msgTypeStr = rs.getString("msg_type");
        String content = rs.getString("content");
        String fileName = rs.getString("file_name");
        long fileSize = rs.getLong("file_size");
        boolean recalled = rs.getInt("recalled") == 1;
        long ts = rs.getLong("timestamp_ms");

        ChatMessage.MessageType type = "FILE".equalsIgnoreCase(msgTypeStr)
                ? ChatMessage.MessageType.FILE
                : ChatMessage.MessageType.TEXT;
        ChatMessage msg = new ChatMessage(msgId, type, convKey, senderId, senderName,
                content, fileName, fileSize, null, ts, incoming);
        if (recalled) {
            msg.markRecalled();
        }
        return msg;
    }

    private void execDelete(Connection conn, String sql, String... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setString(i + 1, params[i]);
            }
            ps.executeUpdate();
        }
    }
}

