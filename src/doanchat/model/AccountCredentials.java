package doanchat.model;

import java.io.Serial;
import java.io.Serializable;
import java.util.regex.Pattern;

/**
 * Persistent user account record stored by CentralServer in data/accounts.dat.
 * Enforces unique @username handle format and SHA-256 password hashing.
 */
public class AccountCredentials implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public static final Pattern USER_ID_PATTERN = Pattern.compile("^@[a-zA-Z0-9_]{3,24}$");

    private final String userId;        // Canonical handle e.g. @nguyenvana
    private String displayName;         // Unicode Vietnamese display name
    private String passwordHash;        // SHA-256 hex string
    private final long createdAtMillis;

    public AccountCredentials(String userId, String displayName, String passwordHash) {
        this(userId, displayName, passwordHash, System.currentTimeMillis());
    }

    public AccountCredentials(String userId, String displayName, String passwordHash, long createdAtMillis) {
        this.userId = normalizeUserId(userId);
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.createdAtMillis = createdAtMillis;
    }

    public static String normalizeUserId(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (!trimmed.startsWith("@") && !trimmed.isEmpty()) {
            trimmed = "@" + trimmed;
        }
        return trimmed;
    }

    public static boolean isValidUserId(String raw) {
        if (raw == null) {
            return false;
        }
        return USER_ID_PATTERN.matcher(raw.trim()).matches();
    }

    public String getUserId() {
        return userId;
    }

    public String getCanonicalKey() {
        return userId.toLowerCase();
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public long getCreatedAtMillis() {
        return createdAtMillis;
    }
}

