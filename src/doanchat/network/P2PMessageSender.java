package doanchat.network;

import doanchat.model.CallType;
import doanchat.model.PeerInfo;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Direct P2P TCP sender for 1-1 chat, Mesh P2P group chat, resumable/cancellable file transfers,
 * and Voice/Video call signaling.
 */
public class P2PMessageSender {

    private static final int CONNECT_TIMEOUT_MS = 4000;

    public interface FileTransferProgressListener {
        void onStarted(String transferId, long resumeOffset, long totalSize);
        void onProgress(long sentBytes, long totalSize);
        void onCompleted(String transferId);
        void onCancelled(String transferId);
        void onFailed(String transferId, String reason);
    }

    public void sendDirectMessage(PeerInfo target, String msgId, String senderId, String senderDisplayName,
                                  String content, long timestampMillis) throws IOException {
        String header = String.join("|",
                "MSG",
                msgId,
                senderId,
                encodeB64(senderDisplayName),
                String.valueOf(timestampMillis),
                encodeB64(content)
        );
        sendControlFrame(target.getIpAddress(), target.getTcpPort(), header);
    }

    /**
     * P2P Mesh Group Chat: delivers the group message directly via TCP to every online member peer.
     * Returns the number of online peers that successfully received the message.
     */
    public int sendGroupMessage(List<PeerInfo> onlineMembers, String msgId, String groupId,
                                String senderId, String senderDisplayName,
                                String content, long timestampMillis) {
        String header = String.join("|",
                "GMSG",
                msgId,
                groupId,
                senderId,
                encodeB64(senderDisplayName),
                String.valueOf(timestampMillis),
                encodeB64(content)
        );
        int delivered = 0;
        for (PeerInfo member : onlineMembers) {
            if (!member.isOnline() || member.getTcpPort() <= 0) {
                continue;
            }
            try {
                sendControlFrame(member.getIpAddress(), member.getTcpPort(), header);
                delivered++;
            } catch (IOException ignored) {
                // Member unreachable; continue mesh delivery to remaining peers
            }
        }
        return delivered;
    }

    /**
     * Sends a message recall (unsend) frame directly over P2P TCP to a single peer.
     */
    public void sendRecallMessage(PeerInfo target, String msgId, String senderId, String groupIdOrEmpty) throws IOException {
        String header = String.join("|",
                "RECALL",
                msgId,
                senderId,
                groupIdOrEmpty == null ? "" : groupIdOrEmpty
        );
        sendControlFrame(target.getIpAddress(), target.getTcpPort(), header);
    }

    /**
     * Broadcasts a message recall frame to all online members in a P2P Mesh group.
     */
    public int sendGroupRecallMessage(List<PeerInfo> onlineMembers, String msgId, String senderId, String groupId) {
        int delivered = 0;
        for (PeerInfo member : onlineMembers) {
            if (!member.isOnline() || member.getTcpPort() <= 0) continue;
            try {
                sendRecallMessage(member, msgId, senderId, groupId);
                delivered++;
            } catch (IOException ignored) {
            }
        }
        return delivered;
    }

    /**
     * Streams a file directly P2P over a dedicated TCP connection with Resume & Cancel support.
     */
    public void sendFile(PeerInfo target, String senderId, String senderDisplayName,
                         String groupIdOrEmpty, File file, AtomicBoolean cancelFlag,
                         FileTransferProgressListener progressListener) {
        String transferId = UUID.randomUUID().toString().substring(0, 8);
        if (file == null || !file.isFile()) {
            if (progressListener != null) {
                progressListener.onFailed(transferId, "Tệp không tồn tại.");
            }
            return;
        }
        long totalSize = file.length();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(target.getIpAddress(), target.getTcpPort()), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(15_000);
            try (DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                 DataInputStream in = new DataInputStream(socket.getInputStream())) {

                String header = String.join("|",
                        "FILE",
                        transferId,
                        senderId,
                        encodeB64(senderDisplayName),
                        groupIdOrEmpty == null ? "" : groupIdOrEmpty,
                        encodeB64(file.getName()),
                        String.valueOf(totalSize)
                );
                out.writeUTF(header);
                out.flush();

                String reply = in.readUTF();
                if (reply == null || !reply.startsWith("ACCEPT|")) {
                    String reason = (reply != null && reply.startsWith("REJECT|"))
                            ? reply.substring("REJECT|".length())
                            : "Peer từ chối nhận tệp.";
                    if (progressListener != null) progressListener.onFailed(transferId, reason);
                    return;
                }

                long resumeOffset = Long.parseLong(reply.substring("ACCEPT|".length()).trim());
                if (progressListener != null) {
                    progressListener.onStarted(transferId, resumeOffset, totalSize);
                }

                long sent = resumeOffset;
                byte[] buffer = new byte[16 * 1024];
                try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
                    raf.seek(resumeOffset);
                    while (sent < totalSize) {
                        if (cancelFlag != null && cancelFlag.get()) {
                            if (progressListener != null) progressListener.onCancelled(transferId);
                            return;
                        }
                        int read = raf.read(buffer);
                        if (read == -1) break;
                        out.write(buffer, 0, read);
                        sent += read;
                        if (progressListener != null) {
                            progressListener.onProgress(sent, totalSize);
                        }
                    }
                    out.flush();
                }

                if (progressListener != null) {
                    progressListener.onCompleted(transferId);
                }
            }
        } catch (Exception ex) {
            if (cancelFlag != null && cancelFlag.get()) {
                if (progressListener != null) progressListener.onCancelled(transferId);
            } else if (progressListener != null) {
                progressListener.onFailed(transferId, ex.getMessage());
            }
        }
    }

    public void sendCallRequest(PeerInfo target, String callerId, String callerDisplayName,
                                String callerIp, int callerTcpPort, int audioUdpPort, int videoUdpPort,
                                CallType callType) throws IOException {
        String header = String.join("|",
                "CALL_REQ",
                callerId,
                encodeB64(callerDisplayName),
                callerIp,
                String.valueOf(callerTcpPort),
                String.valueOf(audioUdpPort),
                String.valueOf(videoUdpPort),
                callType.name()
        );
        sendControlFrame(target.getIpAddress(), target.getTcpPort(), header);
    }

    public void sendCallAccept(PeerInfo target, String calleeId, String calleeDisplayName,
                               String calleeIp, int audioUdpPort, int videoUdpPort,
                               CallType callType) throws IOException {
        String header = String.join("|",
                "CALL_ACCEPT",
                calleeId,
                encodeB64(calleeDisplayName),
                calleeIp,
                String.valueOf(audioUdpPort),
                String.valueOf(videoUdpPort),
                callType.name()
        );
        sendControlFrame(target.getIpAddress(), target.getTcpPort(), header);
    }

    public void sendCallReject(PeerInfo target, String calleeId, String reason) throws IOException {
        String header = String.join("|",
                "CALL_REJECT",
                calleeId,
                encodeB64(reason == null ? "Từ chối cuộc gọi" : reason)
        );
        sendControlFrame(target.getIpAddress(), target.getTcpPort(), header);
    }

    public void sendCallEnd(PeerInfo target, String localUserId) throws IOException {
        String header = "CALL_END|" + localUserId;
        sendControlFrame(target.getIpAddress(), target.getTcpPort(), header);
    }

    private void sendControlFrame(String host, int port, String header) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
            socket.setSoTimeout(4000);
            try (DataOutputStream out = new DataOutputStream(socket.getOutputStream())) {
                out.writeUTF(header);
                out.flush();
            }
        }
    }

    private static String encodeB64(String text) {
        return Base64.getEncoder().encodeToString((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
    }
}

