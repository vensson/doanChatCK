package doanchat.network;

import doanchat.model.ChatMessage;
import doanchat.model.GroupChat;
import doanchat.model.PeerInfo;
import doanchat.model.User;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Client-side connector for CentralServer.
 * Handles account registration, SHA-256 login, friend requests
 * (send/accept/reject),
 * blocking, groups, search, and live directory synchronization.
 */
public class RegistryClient {

    public interface RegistryListener {
        void onDirectoryUpdated(List<PeerInfo> peers);

        void onFriendsUpdated(Set<String> friendUserIds);

        void onFriendRequestsUpdated(Set<String> incomingReqIds, Set<String> outgoingReqIds);

        void onBlockedUsersUpdated(Set<String> blockedUserIds);

        void onGroupsUpdated(List<GroupChat> groups);

        void onHistoryLoaded(List<ChatMessage> messages);

        void onSearchResults(List<PeerInfo> results);

        void onConnectionLost(String reason);
    }

    private final String serverHost;
    private final int serverPort;
    private volatile RegistryListener listener;

    private Socket socket;
    private BufferedReader reader;
    private BufferedWriter writer;
    private ScheduledExecutorService heartbeatExecutor;
    private volatile boolean connected;
    private User loggedInUser;
    private final List<ChatMessage> incomingHistoryBuffer = new ArrayList<>();

    public RegistryClient(String serverHost, int serverPort) {
        this.serverHost = serverHost;
        this.serverPort = serverPort;
    }

    public void setListener(RegistryListener listener) {
        this.listener = listener;
    }

    public String getServerHost() {
        return serverHost;
    }

    public int getServerPort() {
        return serverPort;
    }

    public static void registerAccount(String serverHost, int serverPort,
            String userId, String displayName, String passwordHash) throws IOException {
        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(serverHost, serverPort), 5000);
            sock.setSoTimeout(5000);
            try (BufferedWriter out = new BufferedWriter(
                    new OutputStreamWriter(sock.getOutputStream(), StandardCharsets.UTF_8));
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))) {
                String nameB64 = Base64.getEncoder().encodeToString(displayName.getBytes(StandardCharsets.UTF_8));
                out.write("REGISTER_ACCOUNT|" + userId + "|" + nameB64 + "|" + passwordHash);
                out.newLine();
                out.flush();

                String resp = in.readLine();
                if (resp == null) {
                    throw new IOException(
                            "Không nhận được phản hồi từ Server. Hãy chắc chắn bạn đã chạy ServerMain.java!");
                }
                if (resp.startsWith("REG_OK|"))
                    return;
                String err = resp.startsWith("REG_ERR|") ? resp.substring("REG_ERR|".length()) : resp;
                throw new IOException(err);
            }
        }
    }

    public User login(String userId, String passwordHash, String localIp,
            int tcpPort, int audioUdpPort, int videoUdpPort) throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(serverHost, serverPort), 5000);
        socket.setKeepAlive(true);

        reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));

        sendLine(String.join("|",
                "LOGIN", userId, passwordHash, localIp,
                String.valueOf(tcpPort), String.valueOf(audioUdpPort), String.valueOf(videoUdpPort)));

        String response = reader.readLine();
        if (response == null) {
            closeQuietly();
            throw new IOException("Không nhận được phản hồi từ Central Server.");
        }
        String[] parts = response.split("\\|", -1);
        if (parts.length < 4 || !"LOGIN_OK".equals(parts[0])) {
            String err = parts.length >= 2 ? parts[1] : response;
            closeQuietly();
            throw new IOException(err);
        }

        String canonicalId = parts[1];
        String displayName = new String(Base64.getDecoder().decode(parts[2]), StandardCharsets.UTF_8);
        String resolvedIp = parts[3].isBlank() ? localIp : parts[3];
        this.loggedInUser = new User(canonicalId, displayName, resolvedIp, tcpPort, audioUdpPort, videoUdpPort);
        this.connected = true;

        Thread readerThread = new Thread(this::listenLoop, "RegistryClient-Listen");
        readerThread.setDaemon(true);
        readerThread.start();

        heartbeatExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "RegistryClient-Heartbeat");
            t.setDaemon(true);
            return t;
        });
        // nhịp tim 12s
        heartbeatExecutor.scheduleAtFixedRate(() -> {
            if (connected) {
                try {
                    sendLine("HEARTBEAT|" + loggedInUser.getUserId());
                } catch (IOException ex) {
                    handleDisconnect("Mất kết nối heartbeat tới Server.");
                }
            }
        }, 12, 12, TimeUnit.SECONDS);

        return this.loggedInUser;
    }

    public void requestStateSync() {
        sendAsync("GET_STATE");
    }

    public void requestHistorySync() {
        sendAsync("GET_HISTORY");
    }

    public void saveMessageToServerDb(ChatMessage msg, String groupIdOrEmpty, String receiverIdOrEmpty) {
        if (msg == null || msg.isSystemNotice())
            return;
        String convType = (groupIdOrEmpty != null && !groupIdOrEmpty.isBlank()) ? "GROUP" : "DIRECT";
        String contentB64 = Base64.getEncoder().encodeToString(msg.getContent().getBytes(StandardCharsets.UTF_8));
        String fileNameB64 = Base64.getEncoder().encodeToString(
                (msg.getFileName() == null ? "" : msg.getFileName()).getBytes(StandardCharsets.UTF_8));
        sendAsync(String.join("|",
                "SAVE_MSG",
                msg.getId(),
                convType,
                groupIdOrEmpty == null ? "" : groupIdOrEmpty,
                receiverIdOrEmpty == null ? "" : receiverIdOrEmpty,
                msg.getType().name(),
                contentB64,
                fileNameB64,
                String.valueOf(msg.getFileSize()),
                String.valueOf(msg.getTimestampMillis())));
    }

    public void recallMessageInServerDb(String msgId) {
        if (msgId != null && !msgId.isBlank()) {
            sendAsync("RECALL_MSG|" + msgId);
        }
    }

    public void searchUsers(String query) {
        String qB64 = Base64.getEncoder().encodeToString((query == null ? "" : query).getBytes(StandardCharsets.UTF_8));
        sendAsync("SEARCH_USERS|" + qB64);
    }

    public void sendFriendRequest(String targetUserId) {
        sendAsync("SEND_FRIEND_REQ|" + targetUserId);
    }

    public void acceptFriendRequest(String requesterUserId) {
        sendAsync("ACCEPT_FRIEND_REQ|" + requesterUserId);
    }

    public void rejectFriendRequest(String requesterUserId) {
        sendAsync("REJECT_FRIEND_REQ|" + requesterUserId);
    }

    public void removeFriend(String targetUserId) {
        sendAsync("REMOVE_FRIEND|" + targetUserId);
    }

    public void blockUser(String targetUserId) {
        sendAsync("BLOCK_USER|" + targetUserId);
    }

    public void unblockUser(String targetUserId) {
        sendAsync("UNBLOCK_USER|" + targetUserId);
    }

    public void createGroup(String groupName, List<String> memberUserIds) {
        String nameB64 = Base64.getEncoder().encodeToString(groupName.getBytes(StandardCharsets.UTF_8));
        sendAsync("CREATE_GROUP|" + nameB64 + "|" + String.join(",", memberUserIds));
    }

    private void sendAsync(String line) {
        if (!connected)
            return;
        try {
            sendLine(line);
        } catch (IOException ex) {
            handleDisconnect("Lỗi gửi lệnh tới Server: " + ex.getMessage());
        }
    }

    private void listenLoop() {
        try {
            String line;
            while (connected && (line = reader.readLine()) != null) {
                RegistryListener l = this.listener;
                if (l == null)
                    continue;

                if (line.startsWith("DIRECTORY|")) {
                    l.onDirectoryUpdated(parsePeerList(line.substring("DIRECTORY|".length())));
                } else if (line.startsWith("SEARCH_RESULT|")) {
                    l.onSearchResults(parsePeerList(line.substring("SEARCH_RESULT|".length())));
                } else if (line.startsWith("FRIENDS|")) {
                    l.onFriendsUpdated(parseIdSet(line.substring("FRIENDS|".length())));
                } else if (line.startsWith("FRIEND_REQS|")) {
                    String payload = line.substring("FRIEND_REQS|".length());
                    String[] sections = payload.split("\\|", -1);
                    Set<String> incoming = sections.length > 0 ? parseIdSet(sections[0]) : Set.of();
                    Set<String> outgoing = sections.length > 1 ? parseIdSet(sections[1]) : Set.of();
                    l.onFriendRequestsUpdated(incoming, outgoing);
                } else if (line.startsWith("BLOCKS|")) {
                    l.onBlockedUsersUpdated(parseIdSet(line.substring("BLOCKS|".length())));
                } else if (line.startsWith("GROUPS|")) {
                    l.onGroupsUpdated(parseGroupList(line.substring("GROUPS|".length())));
                } else if (line.startsWith("HISTORY_ITEM|")) {
                    ChatMessage m = parseHistoryItem(line.substring("HISTORY_ITEM|".length()));
                    if (m != null)
                        incomingHistoryBuffer.add(m);
                } else if (line.equals("HISTORY_END")) {
                    List<ChatMessage> copy = new ArrayList<>(incomingHistoryBuffer);
                    incomingHistoryBuffer.clear();
                    l.onHistoryLoaded(copy);
                }
            }
            if (connected)
                handleDisconnect("Central Server đã đóng kết nối.");
        } catch (IOException ex) {
            if (connected)
                handleDisconnect("Mất kết nối tới Server: " + ex.getMessage());
        }
    }

    private List<PeerInfo> parsePeerList(String payload) {
        List<PeerInfo> result = new ArrayList<>();
        if (payload != null && !payload.isBlank()) {
            for (String token : payload.split(";")) {
                PeerInfo info = PeerInfo.deserializeCompact(token);
                if (info != null)
                    result.add(info);
            }
        }
        return result;
    }

    private Set<String> parseIdSet(String payload) {
        Set<String> set = new HashSet<>();
        if (payload != null && !payload.isBlank()) {
            for (String id : payload.split(",")) {
                if (!id.isBlank())
                    set.add(id.trim().toLowerCase());
            }
        }
        return set;
    }

    private ChatMessage parseHistoryItem(String payload) {
        String[] p = payload.split("\\|", -1);
        if (p.length < 11)
            return null;
        try {
            String msgId = p[0];
            String convKey = p[1].toLowerCase();
            String senderId = p[2];
            String senderName = new String(Base64.getDecoder().decode(p[3]), StandardCharsets.UTF_8);
            ChatMessage.MessageType type = "FILE".equalsIgnoreCase(p[4])
                    ? ChatMessage.MessageType.FILE
                    : ChatMessage.MessageType.TEXT;
            String content = new String(Base64.getDecoder().decode(p[5]), StandardCharsets.UTF_8);
            String fileName = p[6].isEmpty() ? null
                    : new String(Base64.getDecoder().decode(p[6]), StandardCharsets.UTF_8);
            long fileSize = Long.parseLong(p[7]);
            boolean recalled = "1".equals(p[8]);
            long ts = Long.parseLong(p[9]);
            boolean incoming = "1".equals(p[10]);

            ChatMessage msg = new ChatMessage(msgId, type, convKey, senderId, senderName,
                    content, fileName, fileSize, null, ts, incoming);
            if (recalled)
                msg.markRecalled();
            return msg;
        } catch (Exception ex) {
            return null;
        }
    }

    private List<GroupChat> parseGroupList(String payload) {
        List<GroupChat> groups = new ArrayList<>();
        if (payload != null && !payload.isBlank()) {
            for (String token : payload.split(";")) {
                GroupChat g = GroupChat.deserializeCompact(token);
                if (g != null)
                    groups.add(g);
            }
        }
        return groups;
    }

    private synchronized void sendLine(String line) throws IOException {
        if (writer == null)
            throw new IOException("Chưa kết nối tới Central Server.");
        writer.write(line);
        writer.newLine();
        writer.flush();
    }

    private void handleDisconnect(String reason) {
        if (!connected)
            return;
        connected = false;
        closeQuietly();
        RegistryListener l = this.listener;
        if (l != null)
            l.onConnectionLost(reason);
    }

    public void logout() {
        if (connected) {
            connected = false;
            try {
                sendLine("LOGOUT|" + (loggedInUser != null ? loggedInUser.getUserId() : ""));
            } catch (IOException ignored) {
            }
        }
        closeQuietly();
    }

    public boolean isConnected() {
        return connected;
    }

    private void closeQuietly() {
        if (heartbeatExecutor != null)
            heartbeatExecutor.shutdownNow();
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
