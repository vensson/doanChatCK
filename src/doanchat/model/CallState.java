package doanchat.model;

/**
 * Represents the lifecycle state of a P2P UDP voice call.
 */
public enum CallState {
    IDLE("Sẵn sàng"),
    CALLING("Đang gọi..."),
    RINGING("Có cuộc gọi đến..."),
    IN_CALL("Đang trong cuộc gọi"),
    ENDED("Đã kết thúc");

    private final String displayLabel;

    CallState(String displayLabel) {
        this.displayLabel = displayLabel;
    }

    public String getDisplayLabel() {
        return displayLabel;
    }
}

