package doanchat.model;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Represents a 1-1 or Group P2P chat message, supporting text, file attachments, and system notices.
 */
public class ChatMessage {

    public enum MessageType {
        TEXT, FILE, SYSTEM
    }

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");

    private final String id;
    private final MessageType type;
    private final String conversationKey;   // Peer @userId or Group ID
    private final String senderUserId;
    private final String senderDisplayName;
    private final String content;
    private final String fileName;
    private final long fileSize;
    private final String localFilePath;
    private final long timestampMillis;
    private final boolean incoming;

    public ChatMessage(MessageType type,
                       String conversationKey,
                       String senderUserId,
                       String senderDisplayName,
                       String content,
                       String fileName,
                       long fileSize,
                       String localFilePath,
                       long timestampMillis,
                       boolean incoming) {
        this.id = UUID.randomUUID().toString();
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
    }

    public static ChatMessage text(String conversationKey, String senderUserId, String senderDisplayName,
                                   String content, long timestampMillis, boolean incoming) {
        return new ChatMessage(MessageType.TEXT, conversationKey, senderUserId, senderDisplayName,
                content, null, 0L, null, timestampMillis, incoming);
    }

    public static ChatMessage file(String conversationKey, String senderUserId, String senderDisplayName,
                                   String fileName, long fileSize, String localFilePath,
                                   long timestampMillis, boolean incoming) {
        return new ChatMessage(MessageType.FILE, conversationKey, senderUserId, senderDisplayName,
                "Đã gửi tệp: " + fileName, fileName, fileSize, localFilePath, timestampMillis, incoming);
    }

    public static ChatMessage systemNotice(String conversationKey, String notice) {
        return new ChatMessage(MessageType.SYSTEM, conversationKey, "SYSTEM", "Hệ thống",
                notice, null, 0L, null, System.currentTimeMillis(), true);
    }

    public String getId() {
        return id;
    }

    public MessageType getType() {
        return type;
    }

    public String getConversationKey() {
        return conversationKey;
    }

    public String getSenderUserId() {
        return senderUserId;
    }

    public String getSenderDisplayName() {
        return senderDisplayName;
    }

    public String getContent() {
        return content;
    }

    public String getFileName() {
        return fileName;
    }

    public long getFileSize() {
        return fileSize;
    }

    public String getLocalFilePath() {
        return localFilePath;
    }

    public long getTimestampMillis() {
        return timestampMillis;
    }

    public boolean isIncoming() {
        return incoming;
    }

    public boolean isSystemNotice() {
        return type == MessageType.SYSTEM;
    }

    public boolean isFileMessage() {
        return type == MessageType.FILE;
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
