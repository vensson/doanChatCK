package doanchat.network;

import doanchat.model.CallType;
import doanchat.model.ChatMessage;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Base64;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Predicate;

/**
 * Direct P2P TCP ServerSocket listener for 1-1 text messages, P2P Mesh group messages,
 * resumable P2P file transfers, and voice/video call signaling.
 * Enforces blocked-user rejection at the socket boundary.
 */
public class P2PMessageListener {

    public interface P2PEventListener {
        void onDirectMessageReceived(ChatMessage message);
        void onGroupMessageReceived(String groupId, ChatMessage message);
        void onMessageRecalled(String msgId, String senderId, String groupIdOrEmpty);
        void onFileReceiveStarted(String transferId, String senderDisplayName, String fileName, long totalSize);
        void onFileReceiveProgress(String transferId, long receivedBytes, long totalSize);
        void onFileReceiveCompleted(String transferId, String groupIdOrEmpty, ChatMessage fileMessage);
        void onFileReceiveFailed(String transferId, String reason);
        void onIncomingCall(String callerId, String callerDisplayName, String callerIp,
                            int callerTcpPort, int audioUdpPort, int videoUdpPort, CallType callType);
        void onCallAccepted(String calleeId, String calleeDisplayName, String calleeIp,
                            int audioUdpPort, int videoUdpPort, CallType callType);
        void onCallRejected(String calleeId, String reason);
        void onCallEnded(String peerId);
    }

    private final String localUserId;
    private final int requestedPort;
    private final P2PEventListener listener;
    private volatile Predicate<String> blockedChecker = id -> false;

    private final ExecutorService workerPool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "P2PMessageListener-Worker");
        t.setDaemon(true);
        return t;
    });

    private ServerSocket serverSocket;
    private volatile boolean running;

    public P2PMessageListener(String localUserId, int requestedPort, P2PEventListener listener) {
        this.localUserId = localUserId;
        this.requestedPort = requestedPort;
        this.listener = listener;
    }

    public void setBlockedChecker(Predicate<String> blockedChecker) {
        this.blockedChecker = blockedChecker != null ? blockedChecker : id -> false;
    }

    public int start() throws IOException {
        serverSocket = new ServerSocket(requestedPort, 50, InetAddress.getByName("0.0.0.0"));
        running = true;

        Thread acceptThread = new Thread(this::acceptLoop, "P2PMessageListener-Accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        return serverSocket.getLocalPort();
    }

    public int getActualPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : requestedPort;
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket peerSocket = serverSocket.accept();
                workerPool.submit(() -> handlePeerConnection(peerSocket));
            } catch (IOException ex) {
                if (!running) {
                    break;
                }
            }
        }
    }

    private void handlePeerConnection(Socket socket) {
        String remoteHostIp = socket.getInetAddress().getHostAddress();
        try (socket;
             DataInputStream in = new DataInputStream(socket.getInputStream());
             DataOutputStream out = new DataOutputStream(socket.getOutputStream())) {

            String header = in.readUTF();
            if (header == null || header.isBlank() || listener == null) {
                return;
            }
            String[] parts = header.split("\\|", -1);
            String type = parts[0].trim().toUpperCase();

            switch (type) {
                case "MSG" -> {
                    if (parts.length < 6) return;
                    String msgId = parts[1];
                    String senderId = parts[2];
                    if (isBlocked(senderId)) return;
                    String senderName = decodeB64(parts[3]);
                    long ts = parseLong(parts[4], System.currentTimeMillis());
                    String content = decodeB64(parts[5]);
                    ChatMessage msg = ChatMessage.text(msgId, senderId.toLowerCase(), senderId, senderName, content, ts, true);
                    listener.onDirectMessageReceived(msg);
                }
                case "GMSG" -> {
                    if (parts.length < 7) return;
                    String msgId = parts[1];
                    String groupId = parts[2];
                    String senderId = parts[3];
                    if (isBlocked(senderId)) return;
                    String senderName = decodeB64(parts[4]);
                    long ts = parseLong(parts[5], System.currentTimeMillis());
                    String content = decodeB64(parts[6]);
                    ChatMessage msg = ChatMessage.text(msgId, groupId.toLowerCase(), senderId, senderName, content, ts, true);
                    listener.onGroupMessageReceived(groupId, msg);
                }
                case "RECALL" -> {
                    if (parts.length < 4) return;
                    String msgId = parts[1];
                    String senderId = parts[2];
                    if (isBlocked(senderId)) return;
                    String groupId = parts[3];
                    listener.onMessageRecalled(msgId, senderId, groupId);
                }
                case "FILE" -> handleIncomingFile(parts, in, out);
                case "CALL_REQ" -> {
                    if (parts.length < 8) return;
                    String callerId = parts[1];
                    if (isBlocked(callerId)) return;
                    String callerName = decodeB64(parts[2]);
                    String callerIp = (remoteHostIp != null && !remoteHostIp.isBlank() && !remoteHostIp.equals("0.0.0.0"))
                            ? remoteHostIp : parts[3];
                    int callerTcp = Integer.parseInt(parts[4]);
                    int audioUdp = Integer.parseInt(parts[5]);
                    int videoUdp = Integer.parseInt(parts[6]);
                    CallType callType = CallType.valueOf(parts[7]);
                    listener.onIncomingCall(callerId, callerName, callerIp, callerTcp, audioUdp, videoUdp, callType);
                }
                case "CALL_ACCEPT" -> {
                    if (parts.length < 7) return;
                    String calleeId = parts[1];
                    if (isBlocked(calleeId)) return;
                    String calleeName = decodeB64(parts[2]);
                    String calleeIp = (remoteHostIp != null && !remoteHostIp.isBlank() && !remoteHostIp.equals("0.0.0.0"))
                            ? remoteHostIp : parts[3];
                    int audioUdp = Integer.parseInt(parts[4]);
                    int videoUdp = Integer.parseInt(parts[5]);
                    CallType callType = CallType.valueOf(parts[6]);
                    listener.onCallAccepted(calleeId, calleeName, calleeIp, audioUdp, videoUdp, callType);
                }
                case "CALL_REJECT" -> {
                    if (parts.length < 3) return;
                    String calleeId = parts[1];
                    if (isBlocked(calleeId)) return;
                    String reason = decodeB64(parts[2]);
                    listener.onCallRejected(calleeId, reason);
                }
                case "CALL_END" -> {
                    if (parts.length < 2) return;
                    String peerId = parts[1];
                    listener.onCallEnded(peerId);
                }
                default -> {
                    // Ignore unknown frame
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void handleIncomingFile(String[] parts, DataInputStream in, DataOutputStream out) throws IOException {
        if (parts.length < 7) {
            out.writeUTF("REJECT|Sai cú pháp truyền file");
            out.flush();
            return;
        }
        String transferId = parts[1];
        String senderId = parts[2];
        if (isBlocked(senderId)) {
            out.writeUTF("REJECT|Người nhận đã chặn bạn");
            out.flush();
            return;
        }
        String senderName = decodeB64(parts[3]);
        String groupId = parts[4];
        String rawFileName = decodeB64(parts[5]);
        String safeFileName = Paths.get(rawFileName).getFileName().toString().replaceAll("[\\\\/:*?\"<>|]", "_");
        long totalSize = parseLong(parts[6], 0L);

        String safeUserDir = localUserId.replaceAll("[^a-zA-Z0-9_-]", "_");
        Path downloadDir = Paths.get("data", "downloads", safeUserDir);
        Files.createDirectories(downloadDir);

        Path partPath = downloadDir.resolve(safeFileName + ".part");
        long resumeOffset = 0L;
        if (Files.isRegularFile(partPath)) {
            long existingLen = Files.size(partPath);
            if (existingLen > 0 && existingLen < totalSize) {
                resumeOffset = existingLen;
            } else if (existingLen >= totalSize) {
                Files.deleteIfExists(partPath);
            }
        }

        out.writeUTF("ACCEPT|" + resumeOffset);
        out.flush();

        listener.onFileReceiveStarted(transferId, senderName, safeFileName, totalSize);

        long received = resumeOffset;
        byte[] buffer = new byte[16 * 1024];
        try (RandomAccessFile raf = new RandomAccessFile(partPath.toFile(), "rw")) {
            raf.seek(resumeOffset);
            while (received < totalSize) {
                int toRead = (int) Math.min(buffer.length, totalSize - received);
                int read = in.read(buffer, 0, toRead);
                if (read == -1) {
                    listener.onFileReceiveFailed(transferId, "Truyền file bị gián đoạn (có thể tiếp tục/Resume khi gửi lại).");
                    return;
                }
                raf.write(buffer, 0, read);
                received += read;
                listener.onFileReceiveProgress(transferId, received, totalSize);
            }
        } catch (IOException ex) {
            listener.onFileReceiveFailed(transferId, "Lỗi nhận file: " + ex.getMessage());
            return;
        }

        Path finalPath = resolveUniqueTarget(downloadDir, safeFileName);
        Files.move(partPath, finalPath, StandardCopyOption.REPLACE_EXISTING);

        String convKey = (groupId != null && !groupId.isBlank()) ? groupId.toLowerCase() : senderId.toLowerCase();
        ChatMessage fileMsg = ChatMessage.file(
                transferId,
                convKey,
                senderId,
                senderName,
                finalPath.getFileName().toString(),
                totalSize,
                finalPath.toAbsolutePath().toString(),
                System.currentTimeMillis(),
                true
        );
        listener.onFileReceiveCompleted(transferId, groupId, fileMsg);
    }

    private Path resolveUniqueTarget(Path dir, String fileName) {
        Path candidate = dir.resolve(fileName);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String ext = dot > 0 ? fileName.substring(dot) : "";
        int idx = 1;
        while (Files.exists(candidate)) {
            candidate = dir.resolve(base + "_" + idx + ext);
            idx++;
        }
        return candidate;
    }

    private boolean isBlocked(String senderId) {
        return senderId != null && blockedChecker.test(senderId.toLowerCase());
    }

    private static String decodeB64(String b64) {
        if (b64 == null || b64.isEmpty()) return "";
        return new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
    }

    private static long parseLong(String s, long fallback) {
        try {
            return Long.parseLong(s.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    public void stop() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        workerPool.shutdownNow();
    }
}

