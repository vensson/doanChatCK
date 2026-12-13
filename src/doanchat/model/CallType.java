package doanchat.model;

/**
 * Type of P2P real-time call session.
 */
public enum CallType {
    VOICE("Gọi thoại"),
    VIDEO("Gọi Video");

    private final String displayName;

    CallType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}

