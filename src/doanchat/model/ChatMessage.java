package doanchat.model;

import java.io.Serial;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Serializable 1-1 or Group P2P chat message supporting text, file attachments,
 * system notices, persistent local history, and message recall (unsend).
 */
public class ChatMessage implements Serializable {

    @Serial
    private static final long serialVersionUID = 2L;

    public enum MessageType {
        TEXT, FILE, SYSTEM
    }

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    private final String id;
    private final MessageType type;
    private final String conversationKey;
    private final String senderUserId;
    private final String senderDisplayName;
    private String content;
    private String fileName;
    private long fileSize;
    private String localFilePath;
    private final long timestampMillis;
    private final boolean incoming;
    private boolean recalled;

    public ChatMessage(String id,
                       MessageType type,
                       String conversationKey,
                       String senderUserId,
                       String senderDisplayName,
                       String content,
                       String fileName,
                       long fileSize,
                       String localFilePath,
                       long timestampMillis,
                       boolean incoming) {
        this.id = (id != null && !id.isBlank()) ? id : UUID.randomUUID().toString();
        this.type = type;
        this.conversationKey = conversationKey;
        this.senderUserId = senderUserId;
        this.senderDisplayName = senderDisplayName;
        this.content = content != null ? content : "";
        this.fileName = fileName;
        this.fileSize = fileSize;
        this.localFilePath = localFilePath;
        this.timestampMillis = timestampMillis;
        this.incoming = incoming;
        this.recalled = false;
    }

    public static ChatMessage text(String id, String conversationKey, String senderUserId, String senderDisplayName,
                                   String content, long timestampMillis, boolean incoming) {
        return new ChatMessage(id, MessageType.TEXT, conversationKey, senderUserId, senderDisplayName,
                content, null, 0L, null, timestampMillis, incoming);
    }

    public static ChatMessage text(String conversationKey, String senderUserId, String senderDisplayName,
                                   String content, long timestampMillis, boolean incoming) {
        return text(UUID.randomUUID().toString(), conversationKey, senderUserId, senderDisplayName,
                content, timestampMillis, incoming);
    }

    public static ChatMessage file(String id, String conversationKey, String senderUserId, String senderDisplayName,
                                   String fileName, long fileSize, String localFilePath,
                                   long timestampMillis, boolean incoming) {
        return new ChatMessage(id, MessageType.FILE, conversationKey, senderUserId, senderDisplayName,
                "Đã gửi tệp: " + fileName, fileName, fileSize, localFilePath, timestampMillis, incoming);
    }

    public static ChatMessage file(String conversationKey, String senderUserId, String senderDisplayName,
                                   String fileName, long fileSize, String localFilePath,
                                   long timestampMillis, boolean incoming) {
        return file(UUID.randomUUID().toString(), conversationKey, senderUserId, senderDisplayName,
                fileName, fileSize, localFilePath, timestampMillis, incoming);
    }

    public static ChatMessage systemNotice(String conversationKey, String notice) {
        return new ChatMessage(UUID.randomUUID().toString(), MessageType.SYSTEM, conversationKey, "SYSTEM", "Hệ thống",
                notice, null, 0L, null, System.currentTimeMillis(), true);
    }

    public String getId() { return id; }
    public MessageType getType() { return type; }
    public String getConversationKey() { return conversationKey; }
    public String getSenderUserId() { return senderUserId; }
    public String getSenderDisplayName() { return senderDisplayName; }
    public String getContent() { return recalled ? "Tin nhắn đã được thu hồi" : content; }
    public String getFileName() { return fileName; }
    public long getFileSize() { return fileSize; }
    public String getLocalFilePath() { return recalled ? null : localFilePath; }
    public long getTimestampMillis() { return timestampMillis; }
    public boolean isIncoming() { return incoming; }
    public boolean isSystemNotice() { return type == MessageType.SYSTEM; }
    public boolean isFileMessage() { return type == MessageType.FILE && !recalled; }
    public boolean isRecalled() { return recalled; }

    public void markRecalled() {
        this.recalled = true;
        this.content = "Tin nhắn đã được thu hồi";
        this.fileName = null;
        this.fileSize = 0L;
        this.localFilePath = null;
    }

    public String getFormattedTime() {
        LocalDateTime dt = LocalDateTime.ofInstant(
                Instant.ofEpochMilli(timestampMillis),
                ZoneId.systemDefault()
        );
        return TIME_FORMATTER.format(dt);
    }

    public static String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format("%.2f MB", bytes / (1024.0 * 1024.0));
        return String.format("%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }
}
