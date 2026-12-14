package doanchat.network;

import doanchat.model.AccountCredentials;
import doanchat.model.GroupChat;
import doanchat.model.PeerInfo;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStreamWriter;
import java.io.Serial;
import java.io.Serializable;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Central Registry Server for Hybrid P2P LAN Chat.
 * Persists accounts (data/accounts.dat) and social data (data/social.dat):
 * confirmed friends, pending friend requests (require acceptance), blocked users, and groups.
 */
public class CentralServer {

    public static final int DEFAULT_PORT = 9000;
    private static final long HEARTBEAT_TIMEOUT_MS = 45_000L;

    public interface ServerEventListener {
        void onLog(String message);
        void onPeerListChanged(List<PeerInfo> peers);
        default void onStatsChanged(int totalAccounts, int totalGroups) {}
    }

    private static final class SocialStore implements Serializable {
        @Serial
        private static final long serialVersionUID = 2L;
        Map<String, Set<String>> friendsMap = new HashMap<>();
        Map<String, Set<String>> incomingFriendReqMap = new HashMap<>();
        Map<String, Set<String>> blockedMap = new HashMap<>();
        Map<String, GroupChat> groupsMap = new HashMap<>();
    }

    private static final class ActiveSession {
        final String canonicalKey;
        final PeerInfo peerInfo;
        final Socket socket;
        final BufferedWriter writer;

        ActiveSession(String canonicalKey, PeerInfo peerInfo, Socket socket, BufferedWriter writer) {
            this.canonicalKey = canonicalKey;
            this.peerInfo = peerInfo;
            this.socket = socket;
            this.writer = writer;
        }

        synchronized boolean sendLine(String line) {
            try {
                writer.write(line);
                writer.newLine();
                writer.flush();
                return true;
            } catch (IOException ex) {
                return false;
            }
        }

        void closeQuietly() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private final int port;
    private final Path dataDir;
    private final Path accountsFile;
    private final Path socialFile;

    private final Map<String, AccountCredentials> accounts = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> friendsMap = new ConcurrentHashMap<>();
    // targetKey -> set of requesterKeys waiting for targetKey's acceptance
    private final Map<String, Set<String>> incomingFriendReqMap = new ConcurrentHashMap<>();
    private final Map<String, Set<String>> blockedMap = new ConcurrentHashMap<>();
    private final Map<String, GroupChat> groupsMap = new ConcurrentHashMap<>();
    private final Map<String, ActiveSession> onlineSessions = new ConcurrentHashMap<>();

    private ExecutorService clientPool;
    private ScheduledExecutorService watchdog;

    private volatile ServerSocket serverSocket;
    private volatile boolean running;
    private volatile ServerEventListener eventListener;

    public CentralServer() {
        this(DEFAULT_PORT, Paths.get("data"));
    }

    public CentralServer(int port) {
        this(port, Paths.get("data"));
    }

    public CentralServer(int port, Path dataDir) {
        this.port = port;
        this.dataDir = dataDir;
        this.accountsFile = dataDir.resolve("accounts.dat");
        this.socialFile = dataDir.resolve("social.dat");
        loadPersistentData();
    }

    public void setEventListener(ServerEventListener eventListener) {
        this.eventListener = eventListener;
    }

    public int getPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : port;
    }

    public boolean isRunning() {
        return running;
    }

    public int getAccountCount() {
        return accounts.size();
    }

    public int getGroupCount() {
        return groupsMap.size();
    }

    public synchronized void start() throws IOException {
        if (running) return;
        clientPool = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "CentralServer-Worker");
            t.setDaemon(true);
            return t;
        });
        watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "CentralServer-Watchdog");
            t.setDaemon(true);
            return t;
        });
        serverSocket = new ServerSocket(port, 50, InetAddress.getByName("0.0.0.0"));
        running = true;

        String lanIp = NetworkUtils.detectLanIpAddress();
        log("HelloChat Server khởi động tại " + lanIp + ":" + getPort());
        notifyStats();

        Thread acceptThread = new Thread(this::acceptLoop, "CentralServer-Accept");
        acceptThread.setDaemon(true);
        acceptThread.start();

        watchdog.scheduleAtFixedRate(this::evictStalePeers, 15, 15, TimeUnit.SECONDS);
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket clientSocket = serverSocket.accept();
                clientSocket.setKeepAlive(true);
                clientPool.submit(() -> handleClient(clientSocket));
            } catch (IOException ex) {
                if (running) log("Lỗi chấp nhận kết nối: " + ex.getMessage());
            }
        }
    }

    private void handleClient(Socket socket) {
        String loggedInKey = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8))) {

            String line;
            while (running && (line = reader.readLine()) != null) {
                if (line.isBlank()) continue;
                String[] parts = line.split("\\|", -1);
                String cmd = parts[0].trim().toUpperCase();

                switch (cmd) {
                    case "REGISTER_ACCOUNT" -> handleRegisterAccount(parts, writer);
                    case "LOGIN" -> {
                        String key = handleLogin(parts, socket, writer);
                        if (key != null) loggedInKey = key;
                    }
                    case "HEARTBEAT" -> {
                        if (loggedInKey != null) {
                            ActiveSession s = onlineSessions.get(loggedInKey);
                            if (s != null) s.peerInfo.touch();
                        }
                    }
                    case "GET_STATE" -> {
                        if (loggedInKey != null) {
                            ActiveSession s = onlineSessions.get(loggedInKey);
                            if (s != null) pushFullStateTo(s);
                        }
                    }
                    case "SEARCH_USERS" -> {
                        if (loggedInKey != null && parts.length >= 2) {
                            ActiveSession s = onlineSessions.get(loggedInKey);
                            if (s != null) s.sendLine(buildSearchPayload(loggedInKey, decodeB64(parts[1])));
                        }
                    }
                    case "SEND_FRIEND_REQ", "ADD_FRIEND" -> {
                        if (loggedInKey != null && parts.length >= 2) {
                            handleSendFriendRequest(loggedInKey, parts[1]);
                        }
                    }
                    case "ACCEPT_FRIEND_REQ" -> {
                        if (loggedInKey != null && parts.length >= 2) {
                            handleAcceptFriendRequest(loggedInKey, parts[1]);
                        }
                    }
                    case "REJECT_FRIEND_REQ" -> {
                        if (loggedInKey != null && parts.length >= 2) {
                            handleRejectFriendRequest(loggedInKey, parts[1]);
                        }
                    }
                    case "REMOVE_FRIEND" -> {
                        if (loggedInKey != null && parts.length >= 2) {
                            handleRemoveFriend(loggedInKey, parts[1]);
                        }
                    }
                    case "BLOCK_USER" -> {
                        if (loggedInKey != null && parts.length >= 2) {
                            handleBlockUser(loggedInKey, parts[1], true);
                        }
                    }
                    case "UNBLOCK_USER" -> {
                        if (loggedInKey != null && parts.length >= 2) {
                            handleBlockUser(loggedInKey, parts[1], false);
                        }
                    }
                    case "CREATE_GROUP" -> {
                        if (loggedInKey != null && parts.length >= 3) {
                            handleCreateGroup(loggedInKey, decodeB64(parts[1]), parts[2]);
                        }
                    }
                    case "LOGOUT" -> {
                        if (loggedInKey != null) {
                            removeOnlineSession(loggedInKey, "đăng xuất");
                            loggedInKey = null;
                        }
                        return;
                    }
                    default -> {}
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (loggedInKey != null) {
                removeOnlineSession(loggedInKey, "ngắt kết nối");
            }
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private void handleRegisterAccount(String[] parts, BufferedWriter writer) throws IOException {
        if (parts.length < 4) {
            sendRaw(writer, "REG_ERR|Thiếu thông tin đăng ký");
            return;
        }
        String rawId = parts[1].trim();
        String displayName = decodeB64(parts[2]).trim();
        String passwordHash = parts[3].trim();

        if (!AccountCredentials.isValidUserId(rawId)) {
            sendRaw(writer, "REG_ERR|User ID phải có dạng @username (3-24 ký tự chữ, số, _, không dấu)");
            return;
        }
        if (displayName.isEmpty() || displayName.length() > 40) {
            sendRaw(writer, "REG_ERR|Tên hiển thị không hợp lệ (1-40 ký tự)");
            return;
        }
        if (passwordHash.length() < 32) {
            sendRaw(writer, "REG_ERR|Mật khẩu không hợp lệ");
            return;
        }

        String key = rawId.toLowerCase();
        synchronized (accounts) {
            if (accounts.containsKey(key)) {
                sendRaw(writer, "REG_ERR|User ID '" + rawId + "' đã tồn tại. Vui lòng chọn ID khác.");
                return;
            }
            accounts.put(key, new AccountCredentials(rawId, displayName, passwordHash));
            saveAccounts();
        }
        log("Đăng ký mới: " + displayName + " (" + rawId + ")");
        notifyStats();
        sendRaw(writer, "REG_OK|" + rawId);
    }

    private String handleLogin(String[] parts, Socket socket, BufferedWriter writer) throws IOException {
        if (parts.length < 7) {
            sendRaw(writer, "LOGIN_ERR|Sai cú pháp đăng nhập");
            return null;
        }
        String rawId = AccountCredentials.normalizeUserId(parts[1].trim());
        String passwordHash = parts[2].trim();
        String ip = parts[3].trim();
        if (ip.isEmpty() || ip.equals("0.0.0.0")) {
            ip = socket.getInetAddress().getHostAddress();
        }
        int tcpPort = Integer.parseInt(parts[4].trim());
        int audioUdp = Integer.parseInt(parts[5].trim());
        int videoUdp = Integer.parseInt(parts[6].trim());

        String key = rawId.toLowerCase();
        AccountCredentials cred = accounts.get(key);
        if (cred == null) {
            sendRaw(writer, "LOGIN_ERR|Tài khoản '" + rawId + "' chưa được đăng ký");
            return null;
        }
        if (!cred.getPasswordHash().equalsIgnoreCase(passwordHash)) {
            sendRaw(writer, "LOGIN_ERR|Mật khẩu không chính xác");
            return null;
        }

        ActiveSession prev = onlineSessions.remove(key);
        if (prev != null) prev.closeQuietly();

        PeerInfo info = new PeerInfo(cred.getUserId(), cred.getDisplayName(), ip, tcpPort, audioUdp, videoUdp, true);
        ActiveSession session = new ActiveSession(key, info, socket, writer);
        onlineSessions.put(key, session);

        sendRaw(writer, "LOGIN_OK|" + cred.getUserId() + "|" + encodeB64(cred.getDisplayName()) + "|" + ip);
        log("Online: " + cred.getDisplayName() + " (" + cred.getUserId() + ") [" + ip + " TCP:" + tcpPort + " A:" + audioUdp + " V:" + videoUdp + "]");

        pushFullStateTo(session);
        broadcastDirectoryToAll();
        notifyPeerListener();
        return key;
    }

    private void handleSendFriendRequest(String requesterKey, String targetRaw) {
        String targetKey = AccountCredentials.normalizeUserId(targetRaw).toLowerCase();
        if (targetKey.equals(requesterKey) || !accounts.containsKey(targetKey)) return;
        if (isBlocked(targetKey, requesterKey) || isBlocked(requesterKey, targetKey)) return;

        Set<String> alreadyFriends = friendsMap.get(requesterKey);
        if (alreadyFriends != null && alreadyFriends.contains(targetKey)) return;

        // If target already sent a request to requester, auto-accept both!
        Set<String> myIncoming = incomingFriendReqMap.get(requesterKey);
        if (myIncoming != null && myIncoming.remove(targetKey)) {
            friendsMap.computeIfAbsent(requesterKey, k -> ConcurrentHashMap.newKeySet()).add(targetKey);
            friendsMap.computeIfAbsent(targetKey, k -> ConcurrentHashMap.newKeySet()).add(requesterKey);
            log("Kết bạn thành công: " + requesterKey + " <-> " + targetKey);
        } else {
            incomingFriendReqMap.computeIfAbsent(targetKey, k -> ConcurrentHashMap.newKeySet()).add(requesterKey);
            log("Lời mời kết bạn: " + requesterKey + " -> " + targetKey);
        }
        saveSocialData();
        pushIfOnline(requesterKey);
        pushIfOnline(targetKey);
    }

    private void handleAcceptFriendRequest(String acceptorKey, String requesterRaw) {
        String requesterKey = AccountCredentials.normalizeUserId(requesterRaw).toLowerCase();
        Set<String> incoming = incomingFriendReqMap.get(acceptorKey);
        if (incoming != null && incoming.remove(requesterKey)) {
            friendsMap.computeIfAbsent(acceptorKey, k -> ConcurrentHashMap.newKeySet()).add(requesterKey);
            friendsMap.computeIfAbsent(requesterKey, k -> ConcurrentHashMap.newKeySet()).add(acceptorKey);
            saveSocialData();
            log("Chấp nhận kết bạn: " + acceptorKey + " <-> " + requesterKey);
            pushIfOnline(acceptorKey);
            pushIfOnline(requesterKey);
        }
    }

    private void handleRejectFriendRequest(String rejectorKey, String requesterRaw) {
        String requesterKey = AccountCredentials.normalizeUserId(requesterRaw).toLowerCase();
        Set<String> incoming = incomingFriendReqMap.get(rejectorKey);
        if (incoming != null && incoming.remove(requesterKey)) {
            saveSocialData();
            log("Từ chối lời mời kết bạn: " + rejectorKey + " x " + requesterKey);
            pushIfOnline(rejectorKey);
            pushIfOnline(requesterKey);
        }
    }

    private void handleRemoveFriend(String requesterKey, String targetRaw) {
        String targetKey = AccountCredentials.normalizeUserId(targetRaw).toLowerCase();
        Set<String> f1 = friendsMap.get(requesterKey);
        if (f1 != null) f1.remove(targetKey);
        Set<String> f2 = friendsMap.get(targetKey);
        if (f2 != null) f2.remove(requesterKey);
        saveSocialData();
        pushIfOnline(requesterKey);
        pushIfOnline(targetKey);
    }

    private void handleBlockUser(String requesterKey, String targetRaw, boolean block) {
        String targetKey = AccountCredentials.normalizeUserId(targetRaw).toLowerCase();
        if (targetKey.equals(requesterKey) || !accounts.containsKey(targetKey)) return;
        if (block) {
            blockedMap.computeIfAbsent(requesterKey, k -> ConcurrentHashMap.newKeySet()).add(targetKey);
            // Also clear pending friend requests between them
            Set<String> inc1 = incomingFriendReqMap.get(requesterKey);
            if (inc1 != null) inc1.remove(targetKey);
            Set<String> inc2 = incomingFriendReqMap.get(targetKey);
            if (inc2 != null) inc2.remove(requesterKey);
            log(requesterKey + " đã chặn " + targetKey);
        } else {
            Set<String> set = blockedMap.get(requesterKey);
            if (set != null) set.remove(targetKey);
            log(requesterKey + " đã bỏ chặn " + targetKey);
        }
        saveSocialData();
        pushIfOnline(requesterKey);
        pushIfOnline(targetKey);
    }

    private void handleCreateGroup(String creatorKey, String groupName, String membersCsv) {
        AccountCredentials creator = accounts.get(creatorKey);
        if (creator == null || groupName == null || groupName.isBlank()) return;

        List<String> members = new ArrayList<>();
        members.add(creator.getUserId());
        if (membersCsv != null && !membersCsv.isBlank()) {
            for (String token : membersCsv.split(",")) {
                String norm = AccountCredentials.normalizeUserId(token).toLowerCase();
                AccountCredentials acc = accounts.get(norm);
                if (acc != null && !isBlocked(norm, creatorKey)) {
                    members.add(acc.getUserId());
                }
            }
        }
        String gid = "GRP_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        GroupChat group = new GroupChat(gid, groupName.trim(), creator.getUserId(), members);
        groupsMap.put(gid, group);
        saveSocialData();
        notifyStats();
        log("Nhóm mới: " + group.getGroupName() + " (" + group.getMemberUserIds().size() + " thành viên)");

        for (String mId : group.getMemberUserIds()) {
            ActiveSession s = onlineSessions.get(mId.toLowerCase());
            if (s != null) s.sendLine(buildGroupsPayload(mId.toLowerCase()));
        }
    }

    private void pushIfOnline(String key) {
        ActiveSession s = onlineSessions.get(key);
        if (s != null) pushFullStateTo(s);
    }

    private boolean isBlocked(String blockerKey, String targetKey) {
        Set<String> set = blockedMap.get(blockerKey);
        return set != null && set.contains(targetKey);
    }

    private void pushFullStateTo(ActiveSession session) {
        String key = session.canonicalKey;
        session.sendLine(buildDirectoryPayload(key));
        session.sendLine(buildFriendsPayload(key));
        session.sendLine(buildFriendReqsPayload(key));
        session.sendLine(buildBlocksPayload(key));
        session.sendLine(buildGroupsPayload(key));
    }

    private void broadcastDirectoryToAll() {
        List<String> dead = new ArrayList<>();
        for (Map.Entry<String, ActiveSession> e : onlineSessions.entrySet()) {
            if (!e.getValue().sendLine(buildDirectoryPayload(e.getKey()))) {
                dead.add(e.getKey());
            }
        }
        for (String d : dead) {
            ActiveSession removed = onlineSessions.remove(d);
            if (removed != null) removed.closeQuietly();
        }
    }

    private String buildDirectoryPayload(String viewerKey) {
        List<PeerInfo> peers = new ArrayList<>();
        for (AccountCredentials acc : accounts.values()) {
            String k = acc.getCanonicalKey();
            if (k.equals(viewerKey)) continue;
            boolean targetBlockedViewer = isBlocked(k, viewerKey);
            ActiveSession active = targetBlockedViewer ? null : onlineSessions.get(k);
            if (active != null) {
                peers.add(new PeerInfo(acc.getUserId(), acc.getDisplayName(),
                        active.peerInfo.getIpAddress(), active.peerInfo.getTcpPort(),
                        active.peerInfo.getAudioUdpPort(), active.peerInfo.getVideoUdpPort(), true));
            } else {
                peers.add(new PeerInfo(acc.getUserId(), acc.getDisplayName(), "", 0, 0, 0, false));
            }
        }
        peers.sort(Comparator.comparing(PeerInfo::isOnline).reversed()
                .thenComparing(PeerInfo::getDisplayName, String.CASE_INSENSITIVE_ORDER));
        return "DIRECTORY|" + peers.stream().map(PeerInfo::serializeCompact).collect(Collectors.joining(";"));
    }

    private String buildSearchPayload(String viewerKey, String query) {
        String q = query == null ? "" : query.trim().toLowerCase();
        List<PeerInfo> results = new ArrayList<>();
        for (AccountCredentials acc : accounts.values()) {
            String k = acc.getCanonicalKey();
            if (k.equals(viewerKey) || isBlocked(k, viewerKey)) continue;
            if (q.isEmpty() || acc.getUserId().toLowerCase().contains(q) || acc.getDisplayName().toLowerCase().contains(q)) {
                ActiveSession active = onlineSessions.get(k);
                results.add(active != null ? active.peerInfo
                        : new PeerInfo(acc.getUserId(), acc.getDisplayName(), "", 0, 0, 0, false));
            }
        }
        return "SEARCH_RESULT|" + results.stream().map(PeerInfo::serializeCompact).collect(Collectors.joining(";"));
    }

    private String buildFriendsPayload(String viewerKey) {
        Set<String> friends = friendsMap.getOrDefault(viewerKey, Set.of());
        List<String> ids = new ArrayList<>();
        for (String fk : friends) {
            AccountCredentials acc = accounts.get(fk);
            if (acc != null) ids.add(acc.getUserId());
        }
        return "FRIENDS|" + String.join(",", ids);
    }

    private String buildFriendReqsPayload(String viewerKey) {
        // Incoming requests waiting for viewerKey
        Set<String> incoming = incomingFriendReqMap.getOrDefault(viewerKey, Set.of());
        List<String> inIds = new ArrayList<>();
        for (String rk : incoming) {
            AccountCredentials acc = accounts.get(rk);
            if (acc != null) inIds.add(acc.getUserId());
        }
        // Outgoing requests sent by viewerKey
        List<String> outIds = new ArrayList<>();
        for (Map.Entry<String, Set<String>> e : incomingFriendReqMap.entrySet()) {
            if (e.getValue().contains(viewerKey)) {
                AccountCredentials acc = accounts.get(e.getKey());
                if (acc != null) outIds.add(acc.getUserId());
            }
        }
        return "FRIEND_REQS|" + String.join(",", inIds) + "|" + String.join(",", outIds);
    }

    private String buildBlocksPayload(String viewerKey) {
        Set<String> blocked = blockedMap.getOrDefault(viewerKey, Set.of());
        List<String> ids = new ArrayList<>();
        for (String bk : blocked) {
            AccountCredentials acc = accounts.get(bk);
            if (acc != null) ids.add(acc.getUserId());
        }
        return "BLOCKS|" + String.join(",", ids);
    }

    private String buildGroupsPayload(String viewerKey) {
        AccountCredentials acc = accounts.get(viewerKey);
        if (acc == null) return "GROUPS|";
        String uid = acc.getUserId();
        return "GROUPS|" + groupsMap.values().stream()
                .filter(g -> g.hasMember(uid))
                .map(GroupChat::serializeCompact)
                .collect(Collectors.joining(";"));
    }

    private void removeOnlineSession(String key, String reason) {
        ActiveSession removed = onlineSessions.remove(key);
        if (removed != null) {
            removed.closeQuietly();
            log("Offline (" + reason + "): " + removed.peerInfo.getDisplayName() + " (" + removed.peerInfo.getUserId() + ")");
            broadcastDirectoryToAll();
            notifyPeerListener();
        }
    }

    private void evictStalePeers() {
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (Map.Entry<String, ActiveSession> e : onlineSessions.entrySet()) {
            ActiveSession s = e.getValue();
            if (s.socket.isClosed() || (now - s.peerInfo.getLastSeenMillis() > HEARTBEAT_TIMEOUT_MS)) {
                if (onlineSessions.remove(e.getKey(), s)) {
                    s.closeQuietly();
                    changed = true;
                }
            }
        }
        if (changed) {
            broadcastDirectoryToAll();
            notifyPeerListener();
        }
    }

    public List<PeerInfo> getOnlinePeersSnapshot() {
        return onlineSessions.values().stream()
                .map(s -> s.peerInfo)
                .sorted(Comparator.comparing(PeerInfo::getUserId, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toList());
    }

    public List<AccountCredentials> getAllAccountsSnapshot() {
        return accounts.values().stream()
                .sorted(Comparator.comparing(AccountCredentials::getUserId, String.CASE_INSENSITIVE_ORDER))
                .collect(Collectors.toList());
    }

    public PeerInfo getOnlinePeer(String userId) {
        if (userId == null) return null;
        ActiveSession s = onlineSessions.get(userId.toLowerCase());
        return s != null ? s.peerInfo : null;
    }

    public boolean kickUser(String userId) {
        if (userId == null) return false;
        String key = userId.toLowerCase();
        if (onlineSessions.containsKey(key)) {
            removeOnlineSession(key, "ngắt kết nối bởi Admin");
            return true;
        }
        return false;
    }

    public boolean resetAccountPassword(String userId, String newPasswordHash) {
        if (userId == null || newPasswordHash == null || newPasswordHash.length() < 32) return false;
        AccountCredentials cred = accounts.get(userId.toLowerCase());
        if (cred == null) return false;
        cred.setPasswordHash(newPasswordHash);
        saveAccounts();
        log("Admin đã đặt lại mật khẩu cho " + cred.getUserId());
        return true;
    }

    public boolean deleteAccount(String userId) {
        if (userId == null) return false;
        String key = userId.toLowerCase();
        AccountCredentials removed;
        synchronized (accounts) {
            removed = accounts.remove(key);
            if (removed == null) return false;
            saveAccounts();
        }
        ActiveSession s = onlineSessions.remove(key);
        if (s != null) s.closeQuietly();

        friendsMap.remove(key);
        friendsMap.values().forEach(set -> set.remove(key));
        incomingFriendReqMap.remove(key);
        incomingFriendReqMap.values().forEach(set -> set.remove(key));
        blockedMap.remove(key);
        blockedMap.values().forEach(set -> set.remove(key));
        saveSocialData();

        log("Admin đã xóa tài khoản: " + removed.getUserId());
        broadcastDirectoryToAll();
        notifyPeerListener();
        notifyStats();
        return true;
    }

    private void notifyPeerListener() {
        ServerEventListener l = this.eventListener;
        if (l != null) l.onPeerListChanged(getOnlinePeersSnapshot());
    }

    private void notifyStats() {
        ServerEventListener l = this.eventListener;
        if (l != null) l.onStatsChanged(accounts.size(), groupsMap.size());
    }

    private void log(String msg) {
        ServerEventListener l = this.eventListener;
        if (l != null) l.onLog(msg);
    }

    private void sendRaw(BufferedWriter writer, String line) throws IOException {
        synchronized (writer) {
            writer.write(line);
            writer.newLine();
            writer.flush();
        }
    }

    private static String encodeB64(String text) {
        return Base64.getEncoder().encodeToString((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
    }

    private static String decodeB64(String b64) {
        if (b64 == null || b64.isEmpty()) return "";
        return new String(Base64.getDecoder().decode(b64), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    private synchronized void loadPersistentData() {
        try {
            Files.createDirectories(dataDir);
            if (Files.isRegularFile(accountsFile)) {
                try (ObjectInputStream ois = new ObjectInputStream(Files.newInputStream(accountsFile))) {
                    Map<String, AccountCredentials> loaded = (Map<String, AccountCredentials>) ois.readObject();
                    if (loaded != null) accounts.putAll(loaded);
                }
            }
            if (Files.isRegularFile(socialFile)) {
                try (ObjectInputStream ois = new ObjectInputStream(Files.newInputStream(socialFile))) {
                    SocialStore store = (SocialStore) ois.readObject();
                    if (store != null) {
                        if (store.friendsMap != null) store.friendsMap.forEach((k, v) -> {
                            Set<String> s = ConcurrentHashMap.newKeySet(); s.addAll(v); friendsMap.put(k, s);
                        });
                        if (store.incomingFriendReqMap != null) store.incomingFriendReqMap.forEach((k, v) -> {
                            Set<String> s = ConcurrentHashMap.newKeySet(); s.addAll(v); incomingFriendReqMap.put(k, s);
                        });
                        if (store.blockedMap != null) store.blockedMap.forEach((k, v) -> {
                            Set<String> s = ConcurrentHashMap.newKeySet(); s.addAll(v); blockedMap.put(k, s);
                        });
                        if (store.groupsMap != null) groupsMap.putAll(store.groupsMap);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void saveAccounts() {
        try {
            Files.createDirectories(dataDir);
            try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(accountsFile))) {
                oos.writeObject(new HashMap<>(accounts));
            }
        } catch (IOException ignored) {}
    }

    private synchronized void saveSocialData() {
        try {
            Files.createDirectories(dataDir);
            SocialStore store = new SocialStore();
            friendsMap.forEach((k, v) -> store.friendsMap.put(k, new HashSet<>(v)));
            incomingFriendReqMap.forEach((k, v) -> store.incomingFriendReqMap.put(k, new HashSet<>(v)));
            blockedMap.forEach((k, v) -> store.blockedMap.put(k, new HashSet<>(v)));
            store.groupsMap.putAll(groupsMap);
            try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(socialFile))) {
                oos.writeObject(store);
            }
        } catch (IOException ignored) {}
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        if (watchdog != null) watchdog.shutdownNow();
        for (ActiveSession s : onlineSessions.values()) s.closeQuietly();
        onlineSessions.clear();
        if (serverSocket != null) {
            try { serverSocket.close(); } catch (IOException ignored) {}
        }
        if (clientPool != null) clientPool.shutdownNow();
        saveAccounts();
        saveSocialData();
        notifyPeerListener();
        log("HelloChat Server đã dừng.");
    }
}
