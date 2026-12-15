package doanchat.network;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import doanchat.model.AccountCredentials;
import doanchat.model.CallType;
import doanchat.model.ChatMessage;
import doanchat.model.GroupChat;
import doanchat.model.PeerInfo;
import doanchat.model.User;
import doanchat.nlp.NLPQuickReplyService;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Built-in pure Java HTTP Web Gateway for HelloChat (port 8080).
 * Allows iPhone (Safari) / Android / any browser on the same Wi-Fi LAN to register, login,
 * and chat in real time with Desktop Java Clients by bridging each web session to a real
 * RegistryClient + P2PMessageListener + P2PMessageSender.
 */
public class WebBridgeServer {

    public static final int DEFAULT_WEB_PORT = 8080;
    private static final int MAX_STRANGER_MESSAGES = 3;

    private final int webPort;
    private final int centralServerPort;
    private final NLPQuickReplyService nlpService = new NLPQuickReplyService();
    private final P2PMessageSender p2pSender = new P2PMessageSender();
    private final Map<String, WebPeerSession> sessions = new ConcurrentHashMap<>();

    private HttpServer httpServer;
    private ExecutorService executor;
    private volatile boolean running;

    public WebBridgeServer(int webPort, int centralServerPort) {
        this.webPort = webPort;
        this.centralServerPort = centralServerPort;
    }

    public int getWebPort() {
        return httpServer != null ? httpServer.getAddress().getPort() : webPort;
    }

    public boolean isRunning() {
        return running;
    }

    public synchronized void start() throws IOException {
        if (running) return;
        httpServer = HttpServer.create(new InetSocketAddress("0.0.0.0", webPort), 50);
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "WebBridge-Worker");
            t.setDaemon(true);
            return t;
        });
        httpServer.setExecutor(executor);

        httpServer.createContext("/", this::handleRootHtml);
        httpServer.createContext("/api/register", this::handleRegister);
        httpServer.createContext("/api/login", this::handleLogin);
        httpServer.createContext("/api/logout", this::handleLogout);
        httpServer.createContext("/api/state", this::handleState);
        httpServer.createContext("/api/send", this::handleSend);
        httpServer.createContext("/api/recall", this::handleRecall);
        httpServer.createContext("/api/friend", this::handleFriendAction);
        httpServer.createContext("/api/block", this::handleBlockAction);
        httpServer.createContext("/api/group/create", this::handleCreateGroup);

        httpServer.start();
        running = true;
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        for (WebPeerSession s : sessions.values()) {
            s.close();
        }
        sessions.clear();
        if (httpServer != null) {
            httpServer.stop(0);
            httpServer = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    // ==================== HTTP Handlers ====================

    private void handleRootHtml(HttpExchange ex) throws IOException {
        if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
            sendText(ex, 405, "text/plain", "Method Not Allowed");
            return;
        }
        sendText(ex, 200, "text/html; charset=UTF-8", MOBILE_HTML);
    }

    private void handleRegister(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"ok\":false,\"error\":\"POST required\"}");
            return;
        }
        Map<String, String> form = parseFormBody(ex);
        String userId = AccountCredentials.normalizeUserId(form.getOrDefault("userId", ""));
        String displayName = form.getOrDefault("displayName", "").trim();
        String password = form.getOrDefault("password", "");

        if (!AccountCredentials.isValidUserId(userId)) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":\"User ID phải bắt đầu bằng @ (3-24 ký tự không dấu)\"}");
            return;
        }
        if (displayName.isEmpty()) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":\"Vui lòng nhập tên hiển thị\"}");
            return;
        }
        if (password.length() < 4) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":\"Mật khẩu tối thiểu 4 ký tự\"}");
            return;
        }

        try {
            String sha = NetworkUtils.sha256Hex(password);
            RegistryClient.registerAccount("127.0.0.1", centralServerPort, userId, displayName, sha);
            sendJson(ex, 200, "{\"ok\":true,\"userId\":" + q(userId) + "}");
        } catch (IOException err) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":" + q(err.getMessage()) + "}");
        }
    }

    private void handleLogin(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            sendJson(ex, 405, "{\"ok\":false,\"error\":\"POST required\"}");
            return;
        }
        Map<String, String> form = parseFormBody(ex);
        String userId = AccountCredentials.normalizeUserId(form.getOrDefault("userId", ""));
        String password = form.getOrDefault("password", "");
        if (!AccountCredentials.isValidUserId(userId) || password.isEmpty()) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":\"Thiếu User ID hoặc mật khẩu\"}");
            return;
        }

        try {
            String sha = NetworkUtils.sha256Hex(password);
            WebPeerSession session = new WebPeerSession(userId, sha, centralServerPort, nlpService, p2pSender);
            session.connect();

            // Close any older web session for the same user
            sessions.entrySet().removeIf(e -> {
                if (e.getValue().user.getUserId().equalsIgnoreCase(session.user.getUserId())) {
                    e.getValue().close();
                    return true;
                }
                return false;
            });

            String token = UUID.randomUUID().toString();
            sessions.put(token, session);
            sendJson(ex, 200, "{\"ok\":true,\"token\":" + q(token)
                    + ",\"userId\":" + q(session.user.getUserId())
                    + ",\"displayName\":" + q(session.user.getDisplayName()) + "}");
        } catch (Exception err) {
            sendJson(ex, 401, "{\"ok\":false,\"error\":" + q(err.getMessage()) + "}");
        }
    }

    private void handleLogout(HttpExchange ex) throws IOException {
        Map<String, String> form = parseFormBody(ex);
        String token = form.getOrDefault("token", "");
        WebPeerSession s = sessions.remove(token);
        if (s != null) s.close();
        sendJson(ex, 200, "{\"ok\":true}");
    }

    private void handleState(HttpExchange ex) throws IOException {
        Map<String, String> query = parseQueryString(ex.getRequestURI().getRawQuery());
        String token = query.getOrDefault("token", "");
        String activeConv = query.getOrDefault("conv", "").toLowerCase();
        WebPeerSession s = sessions.get(token);
        if (s == null || !s.registryClient.isConnected()) {
            if (s != null) sessions.remove(token);
            sendJson(ex, 401, "{\"ok\":false,\"error\":\"Phiên đăng nhập đã hết hạn\"}");
            return;
        }
        sendJson(ex, 200, s.buildStateJson(activeConv));
    }

    private void handleSend(HttpExchange ex) throws IOException {
        Map<String, String> form = parseFormBody(ex);
        WebPeerSession s = sessions.get(form.getOrDefault("token", ""));
        if (s == null) {
            sendJson(ex, 401, "{\"ok\":false,\"error\":\"Chưa đăng nhập\"}");
            return;
        }
        String convKey = form.getOrDefault("conv", "").trim().toLowerCase();
        String text = form.getOrDefault("text", "").trim();
        if (convKey.isEmpty() || text.isEmpty()) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":\"Tin nhắn trống\"}");
            return;
        }
        String err = s.sendMessage(convKey, text);
        if (err != null) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":" + q(err) + "}");
        } else {
            sendJson(ex, 200, "{\"ok\":true}");
        }
    }

    private void handleRecall(HttpExchange ex) throws IOException {
        Map<String, String> form = parseFormBody(ex);
        WebPeerSession s = sessions.get(form.getOrDefault("token", ""));
        if (s == null) {
            sendJson(ex, 401, "{\"ok\":false,\"error\":\"Chưa đăng nhập\"}");
            return;
        }
        s.recallMessage(form.getOrDefault("conv", ""), form.getOrDefault("msgId", ""));
        sendJson(ex, 200, "{\"ok\":true}");
    }

    private void handleFriendAction(HttpExchange ex) throws IOException {
        Map<String, String> form = parseFormBody(ex);
        WebPeerSession s = sessions.get(form.getOrDefault("token", ""));
        if (s == null) {
            sendJson(ex, 401, "{\"ok\":false,\"error\":\"Chưa đăng nhập\"}");
            return;
        }
        String action = form.getOrDefault("action", "");
        String target = form.getOrDefault("target", "");
        switch (action) {
            case "send" -> s.registryClient.sendFriendRequest(target);
            case "accept" -> s.registryClient.acceptFriendRequest(target);
            case "reject" -> s.registryClient.rejectFriendRequest(target);
            case "remove" -> s.registryClient.removeFriend(target);
            default -> {}
        }
        sendJson(ex, 200, "{\"ok\":true}");
    }

    private void handleBlockAction(HttpExchange ex) throws IOException {
        Map<String, String> form = parseFormBody(ex);
        WebPeerSession s = sessions.get(form.getOrDefault("token", ""));
        if (s == null) {
            sendJson(ex, 401, "{\"ok\":false,\"error\":\"Chưa đăng nhập\"}");
            return;
        }
        String action = form.getOrDefault("action", "");
        String target = form.getOrDefault("target", "");
        if ("block".equals(action)) s.registryClient.blockUser(target);
        else if ("unblock".equals(action)) s.registryClient.unblockUser(target);
        sendJson(ex, 200, "{\"ok\":true}");
    }

    private void handleCreateGroup(HttpExchange ex) throws IOException {
        Map<String, String> form = parseFormBody(ex);
        WebPeerSession s = sessions.get(form.getOrDefault("token", ""));
        if (s == null) {
            sendJson(ex, 401, "{\"ok\":false,\"error\":\"Chưa đăng nhập\"}");
            return;
        }
        String name = form.getOrDefault("name", "").trim();
        String membersRaw = form.getOrDefault("members", "").trim();
        if (name.isEmpty()) {
            sendJson(ex, 400, "{\"ok\":false,\"error\":\"Vui lòng nhập tên nhóm\"}");
            return;
        }
        List<String> members = new ArrayList<>();
        if (!membersRaw.isEmpty()) {
            for (String m : membersRaw.split(",")) {
                if (!m.isBlank()) members.add(m.trim());
            }
        }
        s.registryClient.createGroup(name, members);
        sendJson(ex, 200, "{\"ok\":true}");
    }

    // ==================== Web Peer Session (Real P2P Peer) ====================

    private static final class WebPeerSession implements
            RegistryClient.RegistryListener,
            P2PMessageListener.P2PEventListener {

        final String rawUserId;
        final String sha256;
        final int centralPort;
        final NLPQuickReplyService nlpService;
        final P2PMessageSender p2pSender;

        User user;
        RegistryClient registryClient;
        P2PMessageListener p2pListener;

        final Map<String, PeerInfo> peersMap = new ConcurrentHashMap<>();
        final Map<String, GroupChat> groupsMap = new ConcurrentHashMap<>();
        final Set<String> friendIds = ConcurrentHashMap.newKeySet();
        final Set<String> incomingReqs = ConcurrentHashMap.newKeySet();
        final Set<String> outgoingReqs = ConcurrentHashMap.newKeySet();
        final Set<String> blockedIds = ConcurrentHashMap.newKeySet();
        final Map<String, List<ChatMessage>> histories = new ConcurrentHashMap<>();
        final Map<String, Integer> strangerCounts = new ConcurrentHashMap<>();

        WebPeerSession(String rawUserId, String sha256, int centralPort,
                       NLPQuickReplyService nlpService, P2PMessageSender p2pSender) {
            this.rawUserId = rawUserId;
            this.sha256 = sha256;
            this.centralPort = centralPort;
            this.nlpService = nlpService;
            this.p2pSender = p2pSender;
        }

        void connect() throws IOException {
            String lanIp = NetworkUtils.detectLanIpAddress();
            p2pListener = new P2PMessageListener(rawUserId, 0, this);
            p2pListener.setBlockedChecker(uid -> blockedIds.contains(uid.toLowerCase()));
            int tcpPort = p2pListener.start();

            registryClient = new RegistryClient("127.0.0.1", centralPort);
            registryClient.setListener(this);
            user = registryClient.login(rawUserId, sha256, lanIp, tcpPort, 0, 0);
            registryClient.requestStateSync();
            registryClient.requestHistorySync();
        }

        String sendMessage(String convKey, String text) {
            long now = System.currentTimeMillis();
            if (groupsMap.containsKey(convKey)) {
                GroupChat g = groupsMap.get(convKey);
                ChatMessage out = ChatMessage.text(convKey, user.getUserId(), user.getDisplayName(), text, now, false);
                getHistory(convKey).add(out);
                g.setLastMessagePreview("Tôi: " + text);
                registryClient.saveMessageToServerDb(out, g.getGroupId(), "");

                List<PeerInfo> onlineMembers = new ArrayList<>();
                for (String mId : g.getMemberUserIds()) {
                    if (mId.equalsIgnoreCase(user.getUserId())) continue;
                    PeerInfo p = peersMap.get(mId.toLowerCase());
                    if (p != null && p.isOnline() && !p.isBlockedByMe()) onlineMembers.add(p);
                }
                p2pSender.sendGroupMessage(onlineMembers, out.getId(), g.getGroupId(),
                        user.getUserId(), user.getDisplayName(), text, now);
                return null;
            }

            PeerInfo target = peersMap.get(convKey);
            if (target == null) return "Không tìm thấy người nhận";
            if (target.isBlockedByMe()) return "Bạn đang chặn người này";
            if (!target.isOnline()) return "Người dùng hiện đang Offline";

            if (!target.isFriend()) {
                int sent = strangerCounts.getOrDefault(convKey, 0);
                if (sent >= MAX_STRANGER_MESSAGES) {
                    return "Đã hết 3/3 tin nhắn làm quen. Hãy chờ đối phương chấp nhận kết bạn!";
                }
                strangerCounts.put(convKey, sent + 1);
            }

            ChatMessage out = ChatMessage.text(convKey, user.getUserId(), user.getDisplayName(), text, now, false);
            getHistory(convKey).add(out);
            target.setLastMessagePreview("Tôi: " + text);
            registryClient.saveMessageToServerDb(out, "", target.getUserId());
            try {
                p2pSender.sendDirectMessage(target, out.getId(), user.getUserId(), user.getDisplayName(), text, now);
            } catch (IOException ex) {
                return "Lỗi gửi P2P: " + ex.getMessage();
            }
            return null;
        }

        void recallMessage(String convKeyRaw, String msgId) {
            if (convKeyRaw == null || msgId == null || msgId.isBlank()) return;
            String convKey = convKeyRaw.toLowerCase();
            List<ChatMessage> list = histories.get(convKey);
            if (list == null) return;
            for (ChatMessage m : list) {
                if (m.getId().equals(msgId) && !m.isIncoming() && !m.isRecalled()) {
                    m.markRecalled();
                    registryClient.recallMessageInServerDb(msgId);
                    if (groupsMap.containsKey(convKey)) {
                        GroupChat g = groupsMap.get(convKey);
                        List<PeerInfo> members = new ArrayList<>();
                        for (String mId : g.getMemberUserIds()) {
                            if (mId.equalsIgnoreCase(user.getUserId())) continue;
                            PeerInfo p = peersMap.get(mId.toLowerCase());
                            if (p != null && p.isOnline()) members.add(p);
                        }
                        p2pSender.sendGroupRecallMessage(members, msgId, user.getUserId(), g.getGroupId());
                    } else {
                        PeerInfo p = peersMap.get(convKey);
                        if (p != null && p.isOnline()) {
                            try { p2pSender.sendRecallMessage(p, msgId, user.getUserId(), ""); } catch (IOException ignored) {}
                        }
                    }
                    break;
                }
            }
        }

        String buildStateJson(String activeConv) {
            StringBuilder sb = new StringBuilder(2048);
            sb.append("{\"ok\":true,\"me\":{\"userId\":").append(q(user.getUserId()))
                    .append(",\"displayName\":").append(q(user.getDisplayName())).append("}");

            // Peers array
            List<PeerInfo> peerList = new ArrayList<>(peersMap.values());
            peerList.sort((a, b) -> {
                int c = Boolean.compare(b.isOnline(), a.isOnline());
                return c != 0 ? c : a.getDisplayName().compareToIgnoreCase(b.getDisplayName());
            });
            sb.append(",\"peers\":[");
            for (int i = 0; i < peerList.size(); i++) {
                PeerInfo p = peerList.get(i);
                String k = p.getUserId().toLowerCase();
                if (i > 0) sb.append(',');
                sb.append("{\"userId\":").append(q(p.getUserId()))
                        .append(",\"displayName\":").append(q(p.getDisplayName()))
                        .append(",\"online\":").append(p.isOnline())
                        .append(",\"friend\":").append(p.isFriend())
                        .append(",\"reqIn\":").append(p.isFriendRequestIncoming())
                        .append(",\"reqOut\":").append(p.isFriendRequestOutgoing())
                        .append(",\"blocked\":").append(p.isBlockedByMe())
                        .append(",\"unread\":").append(p.getUnreadCount())
                        .append(",\"sentStranger\":").append(strangerCounts.getOrDefault(k, 0))
                        .append(",\"lastPreview\":").append(q(p.getLastMessagePreview()))
                        .append("}");
            }
            sb.append("]");

            // Groups array
            List<GroupChat> groupList = new ArrayList<>(groupsMap.values());
            groupList.sort((a, b) -> a.getGroupName().compareToIgnoreCase(b.getGroupName()));
            sb.append(",\"groups\":[");
            for (int i = 0; i < groupList.size(); i++) {
                GroupChat g = groupList.get(i);
                if (i > 0) sb.append(',');
                sb.append("{\"groupId\":").append(q(g.getGroupId()))
                        .append(",\"groupName\":").append(q(g.getGroupName()))
                        .append(",\"memberCount\":").append(g.getMemberUserIds().size())
                        .append(",\"unread\":").append(g.getUnreadCount())
                        .append(",\"lastPreview\":").append(q(g.getLastMessagePreview()))
                        .append("}");
            }
            sb.append("]");

            // Active conversation messages + NLP suggestions
            List<ChatMessage> msgs = activeConv.isEmpty() ? Collections.emptyList() : getHistory(activeConv);
            if (!activeConv.isEmpty()) {
                PeerInfo ap = peersMap.get(activeConv);
                if (ap != null) ap.setUnreadCount(0);
                GroupChat ag = groupsMap.get(activeConv);
                if (ag != null) ag.setUnreadCount(0);
            }
            sb.append(",\"messages\":[");
            for (int i = 0; i < msgs.size(); i++) {
                ChatMessage m = msgs.get(i);
                if (i > 0) sb.append(',');
                sb.append("{\"id\":").append(q(m.getId()))
                        .append(",\"senderId\":").append(q(m.getSenderUserId()))
                        .append(",\"senderName\":").append(q(m.getSenderDisplayName()))
                        .append(",\"content\":").append(q(m.getContent()))
                        .append(",\"time\":").append(q(m.getFormattedTime()))
                        .append(",\"incoming\":").append(m.isIncoming())
                        .append(",\"recalled\":").append(m.isRecalled())
                        .append(",\"system\":").append(m.isSystemNotice())
                        .append("}");
            }
            sb.append("]");

            // NLP quick replies based on latest incoming message
            List<String> suggestions = nlpService.getDefaultReplies();
            for (int i = msgs.size() - 1; i >= 0; i--) {
                ChatMessage m = msgs.get(i);
                if (m.isIncoming() && !m.isSystemNotice() && !m.isRecalled()) {
                    suggestions = nlpService.suggestReplies(m.getContent());
                    break;
                }
            }
            sb.append(",\"quickReplies\":[");
            for (int i = 0; i < suggestions.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(q(suggestions.get(i)));
            }
            sb.append("]}");
            return sb.toString();
        }

        private List<ChatMessage> getHistory(String key) {
            return histories.computeIfAbsent(key.toLowerCase(), k -> Collections.synchronizedList(new ArrayList<>()));
        }

        private void applyFlags(PeerInfo p) {
            String k = p.getUserId().toLowerCase();
            p.setFriend(friendIds.contains(k));
            p.setFriendRequestIncoming(incomingReqs.contains(k));
            p.setFriendRequestOutgoing(outgoingReqs.contains(k));
            p.setBlockedByMe(blockedIds.contains(k));
        }

        void close() {
            if (registryClient != null) registryClient.logout();
            if (p2pListener != null) p2pListener.stop();
        }

        // ---- RegistryListener ----
        @Override
        public void onDirectoryUpdated(List<PeerInfo> peers) {
            Map<String, PeerInfo> old = new HashMap<>(peersMap);
            peersMap.clear();
            for (PeerInfo p : peers) {
                if (user != null && p.getUserId().equalsIgnoreCase(user.getUserId())) continue;
                String k = p.getUserId().toLowerCase();
                PeerInfo prev = old.get(k);
                if (prev != null) {
                    p.setUnreadCount(prev.getUnreadCount());
                    p.setLastMessagePreview(prev.getLastMessagePreview());
                }
                applyFlags(p);
                peersMap.put(k, p);
            }
        }

        @Override public void onFriendsUpdated(Set<String> f) {
            friendIds.clear(); friendIds.addAll(f);
            peersMap.values().forEach(this::applyFlags);
        }

        @Override public void onFriendRequestsUpdated(Set<String> in, Set<String> out) {
            incomingReqs.clear(); incomingReqs.addAll(in);
            outgoingReqs.clear(); outgoingReqs.addAll(out);
            peersMap.values().forEach(this::applyFlags);
        }

        @Override public void onBlockedUsersUpdated(Set<String> b) {
            blockedIds.clear(); blockedIds.addAll(b);
            peersMap.values().forEach(this::applyFlags);
        }

        @Override public void onGroupsUpdated(List<GroupChat> groups) {
            Map<String, GroupChat> old = new HashMap<>(groupsMap);
            groupsMap.clear();
            for (GroupChat g : groups) {
                String k = g.getGroupId().toLowerCase();
                GroupChat prev = old.get(k);
                if (prev != null) {
                    g.setUnreadCount(prev.getUnreadCount());
                    g.setLastMessagePreview(prev.getLastMessagePreview());
                }
                groupsMap.put(k, g);
            }
        }

        @Override public void onHistoryLoaded(List<ChatMessage> messages) {
            histories.clear();
            strangerCounts.clear();
            for (ChatMessage m : messages) {
                String k = m.getConversationKey().toLowerCase();
                getHistory(k).add(m);
                if (!m.isIncoming() && !m.isSystemNotice()) {
                    strangerCounts.merge(k, 1, Integer::sum);
                }
            }
        }

        @Override public void onSearchResults(List<PeerInfo> results) {}
        @Override public void onConnectionLost(String reason) {}

        // ---- P2PEventListener ----
        @Override public void onDirectMessageReceived(ChatMessage message) {
            String k = message.getSenderUserId().toLowerCase();
            if (blockedIds.contains(k)) return;
            getHistory(k).add(message);
            PeerInfo p = peersMap.get(k);
            if (p != null) {
                p.setLastMessagePreview(message.getContent());
                p.incrementUnread();
            }
        }

        @Override public void onGroupMessageReceived(String groupId, ChatMessage message) {
            if (blockedIds.contains(message.getSenderUserId().toLowerCase())) return;
            String k = groupId.toLowerCase();
            getHistory(k).add(message);
            GroupChat g = groupsMap.get(k);
            if (g != null) {
                g.setLastMessagePreview(message.getSenderDisplayName() + ": " + message.getContent());
                g.incrementUnread();
            }
        }

        @Override public void onMessageRecalled(String msgId, String senderId, String groupIdOrEmpty) {
            String convKey = (groupIdOrEmpty != null && !groupIdOrEmpty.isBlank())
                    ? groupIdOrEmpty.toLowerCase() : senderId.toLowerCase();
            List<ChatMessage> list = histories.get(convKey);
            if (list == null) return;
            for (ChatMessage m : list) {
                if (m.getId().equals(msgId) && m.getSenderUserId().equalsIgnoreCase(senderId)) {
                    m.markRecalled();
                    break;
                }
            }
        }

        @Override public void onFileReceiveStarted(String tid, String s, String f, long sz) {}
        @Override public void onFileReceiveProgress(String tid, long r, long sz) {}
        @Override public void onFileReceiveCompleted(String tid, String gid, ChatMessage fm) {
            String k = (gid != null && !gid.isBlank()) ? gid.toLowerCase() : fm.getSenderUserId().toLowerCase();
            getHistory(k).add(fm);
        }
        @Override public void onFileReceiveFailed(String tid, String r) {}
        @Override public void onIncomingCall(String cid, String cn, String ip, int cTcp, int a, int v, CallType t) {}
        @Override public void onCallAccepted(String cid, String cn, String ip, int a, int v, CallType t) {}
        @Override public void onCallRejected(String cid, String r) {}
        @Override public void onCallEnded(String pid) {}
    }

    // ==================== HTTP & JSON Helpers ====================

    private static Map<String, String> parseFormBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            String body = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            return parseQueryString(body);
        }
    }

    private static Map<String, String> parseQueryString(String qs) {
        Map<String, String> map = new HashMap<>();
        if (qs == null || qs.isBlank()) return map;
        for (String pair : qs.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static void sendJson(HttpExchange ex, int status, String json) throws IOException {
        sendText(ex, status, "application/json; charset=UTF-8", json);
    }

    private static void sendText(HttpExchange ex, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String q(String s) {
        if (s == null) return "\"\"";
        StringBuilder sb = new StringBuilder(s.length() + 4);
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    // ==================== Mobile-First HelloChat Web UI (iPhone Safari Ready) ====================

    private static final String MOBILE_HTML = """
<!DOCTYPE html>
<html lang="vi">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, viewport-fit=cover">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-title" content="HelloChat">
<title>HelloChat</title>
<style>
  :root { --blue:#0068FF; --bg:#F4F7FC; --card:#FFFFFF; --border:#E2E8F0; --text:#172133; --muted:#69778C; --green:#22C55E; --red:#EF4444; }
  * { box-sizing:border-box; -webkit-tap-highlight-color:transparent; }
  body { margin:0; font-family:-apple-system,BlinkMacSystemFont,"Segoe UI",Roboto,sans-serif; background:var(--bg); color:var(--text); height:100dvh; display:flex; flex-direction:column; overflow:hidden; }
  .hidden { display:none !important; }
  /* Auth */
  #authView { flex:1; display:flex; align-items:center; justify-content:center; padding:20px; overflow-y:auto; }
  .card { width:100%; max-width:400px; background:#fff; border:1px solid var(--border); border-radius:20px; padding:24px; box-shadow:0 8px 24px rgba(15,23,42,.06); }
  .brand { font-size:24px; font-weight:800; color:var(--blue); margin:0 0 4px; }
  .sub { font-size:13px; color:var(--muted); margin:0 0 18px; }
  .tabs { display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-bottom:16px; }
  .tab { border:none; border-radius:10px; padding:10px; font-weight:700; font-size:14px; background:#EEF2F7; color:var(--muted); cursor:pointer; }
  .tab.active { background:var(--blue); color:#fff; }
  input { width:100%; padding:12px 14px; border:1px solid var(--border); border-radius:12px; font-size:16px; background:#F8FAFC; margin-bottom:10px; outline:none; }
  input:focus { border-color:var(--blue); background:#fff; }
  .btn { width:100%; padding:13px; border:none; border-radius:12px; background:var(--blue); color:#fff; font-size:15px; font-weight:700; cursor:pointer; }
  .btn.green { background:#16A34A; }
  .btn.red { background:var(--red); }
  .btn.light { background:#EEF2F7; color:var(--text); }
  .btn-sm { padding:7px 12px; border:none; border-radius:9px; font-size:12px; font-weight:700; cursor:pointer; color:#fff; background:var(--blue); }
  .msg-err { color:var(--red); font-size:13px; margin-top:10px; min-height:18px; font-weight:600; }
  .msg-ok { color:#16A34A; font-size:13px; margin-top:10px; min-height:18px; font-weight:600; }
  /* App Shell */
  #appView { flex:1; display:flex; flex-direction:column; height:100dvh; }
  .topbar { background:#fff; border-bottom:1px solid var(--border); padding:10px 14px; display:flex; align-items:center; justify-content:space-between; gap:8px; }
  .topbar-title { font-weight:800; font-size:16px; color:var(--blue); }
  .topbar-sub { font-size:11px; color:var(--muted); }
  .filter-bar { display:grid; grid-template-columns:repeat(4,1fr); gap:6px; padding:8px 12px; background:#fff; border-bottom:1px solid var(--border); }
  .fbtn { position:relative; border:none; border-radius:9px; padding:8px 4px; font-size:12px; font-weight:700; background:#F1F5F9; color:var(--muted); }
  .fbtn.active { background:var(--blue); color:#fff; }
  .red-dot { position:absolute; top:3px; right:5px; width:8px; height:8px; border-radius:50%; background:var(--red); }
  .list { flex:1; overflow-y:auto; padding:10px 12px; }
  .item { background:#fff; border:1px solid var(--border); border-radius:14px; padding:11px 12px; margin-bottom:8px; display:flex; align-items:center; gap:11px; cursor:pointer; }
  .avatar { position:relative; width:42px; height:42px; border-radius:50%; background:var(--blue); color:#fff; font-weight:800; font-size:16px; display:flex; align-items:center; justify-content:center; flex-shrink:0; }
  .dot { position:absolute; bottom:0; right:0; width:11px; height:11px; border-radius:50%; border:2px solid #fff; background:#94A3B8; }
  .dot.on { background:var(--green); }
  .item-info { flex:1; min-width:0; }
  .item-name { font-weight:700; font-size:14px; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; }
  .item-sub { font-size:12px; color:var(--muted); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; margin-top:2px; }
  .badge { background:var(--red); color:#fff; font-size:11px; font-weight:700; padding:2px 7px; border-radius:12px; }
  /* Chat Screen */
  #chatScreen { flex:1; display:flex; flex-direction:column; height:100dvh; }
  .banner { background:#FFF8E6; border-bottom:1px solid #FDE08A; padding:8px 12px; font-size:12px; color:#92400E; display:flex; align-items:center; justify-content:space-between; gap:8px; }
  .messages { flex:1; overflow-y:auto; padding:12px; display:flex; flex-direction:column; gap:8px; }
  .row { display:flex; flex-direction:column; max-width:82%; }
  .row.me { align-self:flex-end; align-items:flex-end; }
  .row.them { align-self:flex-start; align-items:flex-start; }
  .bubble { padding:10px 13px; border-radius:16px; font-size:14px; line-height:1.4; word-break:break-word; }
  .me .bubble { background:var(--blue); color:#fff; border-bottom-right-radius:4px; }
  .them .bubble { background:#fff; color:var(--text); border:1px solid var(--border); border-bottom-left-radius:4px; }
  .recalled .bubble { background:#EEF2F7 !important; color:var(--muted) !important; font-style:italic; border:1px solid var(--border); }
  .meta { font-size:10px; color:var(--muted); margin-top:3px; display:flex; gap:8px; align-items:center; }
  .recall-link { color:var(--red); cursor:pointer; font-weight:700; }
  .chips { display:flex; gap:6px; overflow-x:auto; padding:6px 10px; background:#fff; border-top:1px solid var(--border); }
  .chip { flex-shrink:0; background:#EDF5FF; color:var(--blue); border:1px solid #B3D4FF; border-radius:16px; padding:6px 11px; font-size:12px; font-weight:600; }
  .composer { display:flex; gap:8px; padding:8px 10px calc(8px + env(safe-area-inset-bottom)); background:#fff; border-top:1px solid var(--border); }
  .composer input { margin:0; flex:1; }
  .composer button { width:auto; padding:0 18px; }
</style>
</head>
<body>
  <div id="authView">
    <div class="card">
      <h1 class="brand">HelloChat</h1>
      <p class="sub">Nhắn tin nội bộ đa nền tảng</p>
      <div class="tabs">
        <button id="tLogin" class="tab active" onclick="switchAuth('login')">Đăng nhập</button>
        <button id="tReg" class="tab" onclick="switchAuth('reg')">Đăng ký</button>
      </div>
      <div id="loginBox">
        <input id="lUser" placeholder="User ID (VD: @userB)" autocapitalize="none" autocorrect="off">
        <input id="lPass" type="password" placeholder="Mật khẩu">
        <button class="btn" onclick="doLogin()">Đăng nhập</button>
      </div>
      <div id="regBox" class="hidden">
        <input id="rUser" placeholder="User ID bắt đầu bằng @" autocapitalize="none" autocorrect="off">
        <input id="rName" placeholder="Tên hiển thị (VD: Minh Anh)">
        <input id="rPass" type="password" placeholder="Mật khẩu (>= 4 ký tự)">
        <button class="btn green" onclick="doRegister()">Tạo tài khoản</button>
      </div>
      <div id="authMsg" class="msg-err"></div>
    </div>
  </div>

  <div id="appView" class="hidden">
    <div id="listScreen" style="display:flex;flex-direction:column;height:100%;">
      <div class="topbar">
        <div>
          <div class="topbar-title" id="meTitle">HelloChat</div>
          <div class="topbar-sub" id="meSub"></div>
        </div>
        <div style="display:flex;gap:6px;">
          <button class="btn-sm" onclick="promptCreateGroup()">+ Nhóm</button>
          <button class="btn-sm" style="background:#EF4444" onclick="doLogout()">Thoát</button>
        </div>
      </div>
      <div class="filter-bar">
        <button id="fAll" class="fbtn active" onclick="setFilter('all')">Tất cả</button>
        <button id="fFriends" class="fbtn" onclick="setFilter('friends')">Bạn bè</button>
        <button id="fReqs" class="fbtn" onclick="setFilter('reqs')">Lời mời<span id="reqDot" class="red-dot hidden"></span></button>
        <button id="fGroups" class="fbtn" onclick="setFilter('groups')">Nhóm</button>
      </div>
      <div id="convList" class="list"></div>
    </div>

    <div id="chatScreen" class="hidden">
      <div class="topbar">
        <div style="display:flex;align-items:center;gap:10px;min-width:0;">
          <button class="btn-sm" style="background:#EEF2F7;color:#172133" onclick="closeChat()">←</button>
          <div style="min-width:0;">
            <div class="topbar-title" id="chatTitle" style="color:#172133;font-size:15px;"></div>
            <div class="topbar-sub" id="chatSub"></div>
          </div>
        </div>
        <div id="chatHeaderActions" style="display:flex;gap:6px;"></div>
      </div>
      <div id="relBanner" class="banner hidden"></div>
      <div id="msgList" class="messages"></div>
      <div id="chipBar" class="chips"></div>
      <div class="composer">
        <input id="msgInput" placeholder="Nhập tin nhắn..." onkeydown="if(event.key==='Enter')sendMsg()">
        <button id="sendBtn" class="btn" onclick="sendMsg()">Gửi</button>
      </div>
    </div>
  </div>

<script>
let token = localStorage.getItem('hc_token') || '';
let state = { peers:[], groups:[], messages:[], quickReplies:[] };
let activeConv = '';
let activeIsGroup = false;
let filter = 'all';
let pollTimer = null;

function formPost(url, obj) {
  const body = Object.entries(obj).map(([k,v]) => encodeURIComponent(k)+'='+encodeURIComponent(v ?? '')).join('&');
  return fetch(url, { method:'POST', headers:{'Content-Type':'application/x-www-form-urlencoded'}, body }).then(r => r.json());
}
function switchAuth(m) {
  document.getElementById('loginBox').classList.toggle('hidden', m !== 'login');
  document.getElementById('regBox').classList.toggle('hidden', m !== 'reg');
  document.getElementById('tLogin').classList.toggle('active', m === 'login');
  document.getElementById('tReg').classList.toggle('active', m === 'reg');
  document.getElementById('authMsg').textContent = '';
}
async function doRegister() {
  const res = await formPost('/api/register', {
    userId: document.getElementById('rUser').value,
    displayName: document.getElementById('rName').value,
    password: document.getElementById('rPass').value
  });
  const el = document.getElementById('authMsg');
  if (res.ok) {
    el.className = 'msg-ok'; el.textContent = 'Đăng ký thành công! Hãy đăng nhập.';
    document.getElementById('lUser').value = res.userId;
    switchAuth('login');
  } else { el.className = 'msg-err'; el.textContent = res.error || 'Lỗi đăng ký'; }
}
async function doLogin() {
  const res = await formPost('/api/login', {
    userId: document.getElementById('lUser').value,
    password: document.getElementById('lPass').value
  });
  if (res.ok) {
    token = res.token; localStorage.setItem('hc_token', token);
    enterApp();
  } else {
    const el = document.getElementById('authMsg');
    el.className = 'msg-err'; el.textContent = res.error || 'Sai thông tin';
  }
}
async function doLogout() {
  await formPost('/api/logout', { token });
  token = ''; localStorage.removeItem('hc_token');
  clearInterval(pollTimer);
  document.getElementById('appView').classList.add('hidden');
  document.getElementById('authView').classList.remove('hidden');
}
function enterApp() {
  document.getElementById('authView').classList.add('hidden');
  document.getElementById('appView').classList.remove('hidden');
  pollState();
  clearInterval(pollTimer);
  pollTimer = setInterval(pollState, 1100);
}
async function pollState() {
  if (!token) return;
  try {
    const r = await fetch('/api/state?token=' + encodeURIComponent(token) + '&conv=' + encodeURIComponent(activeConv));
    const data = await r.json();
    if (!data.ok) { doLogout(); return; }
    state = data;
    document.getElementById('meTitle').textContent = data.me.displayName;
    document.getElementById('meSub').textContent = data.me.userId + ' • Online';
    renderList();
    if (activeConv) renderChat();
  } catch (e) {}
}
function setFilter(f) {
  filter = f;
  ['all','friends','reqs','groups'].forEach(k => {
    const map = {all:'fAll',friends:'fFriends',reqs:'fReqs',groups:'fGroups'};
    document.getElementById(map[k]).classList.toggle('active', f === k);
  });
  renderList();
}
function esc(s) { return (s||'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;'); }
function renderList() {
  const reqCount = state.peers.filter(p => p.reqIn).length;
  document.getElementById('reqDot').classList.toggle('hidden', reqCount === 0);
  const el = document.getElementById('convList');
  let html = '';
  if (filter === 'all' || filter === 'groups') {
    for (const g of state.groups) {
      html += `<div class="item" onclick="openChat('${g.groupId.toLowerCase()}', true)">
        <div class="avatar" style="background:#0EA5E9">#</div>
        <div class="item-info"><div class="item-name">[Nhóm] ${esc(g.groupName)}</div>
        <div class="item-sub">${esc(g.lastPreview || (g.memberCount + ' thành viên'))}</div></div>
        ${g.unread > 0 ? `<span class="badge">${g.unread}</span>` : ''}
      </div>`;
    }
  }
  if (filter !== 'groups') {
    for (const p of state.peers) {
      if (filter === 'friends' && (!p.friend || p.blocked)) continue;
      if (filter === 'reqs' && !p.reqIn) continue;
      if (filter === 'all' && p.blocked) continue;
      const tag = p.friend ? ' • Bạn bè' : (p.reqIn ? ' • Muốn kết bạn' : (p.reqOut ? ' • Đã gửi mời' : ''));
      html += `<div class="item" onclick="openChat('${p.userId.toLowerCase()}', false)">
        <div class="avatar">${esc((p.displayName||'?')[0].toUpperCase())}<span class="dot ${p.online?'on':''}"></span></div>
        <div class="item-info"><div class="item-name">${esc(p.displayName)}${tag}</div>
        <div class="item-sub">${esc(p.lastPreview || (p.userId + (p.online ? ' • Online' : ' • Offline')))}</div></div>
        ${p.unread > 0 ? `<span class="badge">${p.unread}</span>` : ''}
      </div>`;
    }
  }
  el.innerHTML = html || '<div style="text-align:center;color:#69778C;padding:30px;font-size:13px;">Chưa có cuộc trò chuyện nào</div>';
}
function openChat(convKey, isGroup) {
  activeConv = convKey; activeIsGroup = isGroup;
  document.getElementById('listScreen').classList.add('hidden');
  document.getElementById('chatScreen').classList.remove('hidden');
  pollState();
}
function closeChat() {
  activeConv = '';
  document.getElementById('chatScreen').classList.add('hidden');
  document.getElementById('listScreen').classList.remove('hidden');
}
function renderChat() {
  const banner = document.getElementById('relBanner');
  const actions = document.getElementById('chatHeaderActions');
  let canSend = true;
  if (activeIsGroup) {
    const g = state.groups.find(x => x.groupId.toLowerCase() === activeConv);
    if (!g) return;
    document.getElementById('chatTitle').textContent = '[Nhóm] ' + g.groupName;
    document.getElementById('chatSub').textContent = g.memberCount + ' thành viên';
    actions.innerHTML = ''; banner.classList.add('hidden');
  } else {
    const p = state.peers.find(x => x.userId.toLowerCase() === activeConv);
    if (!p) return;
    document.getElementById('chatTitle').textContent = p.displayName;
    document.getElementById('chatSub').textContent = p.userId + (p.online ? ' • Online' : ' • Offline');
    actions.innerHTML = `<button class="btn-sm" style="background:#FEE2E2;color:#DC2626" onclick="toggleBlock('${p.userId}',${p.blocked})">${p.blocked?'Bỏ chặn':'Chặn'}</button>`;
    const left = Math.max(0, 3 - (p.sentStranger || 0));
    canSend = p.online && !p.blocked && (p.friend || left > 0);
    if (p.blocked) {
      banner.classList.remove('hidden'); banner.innerHTML = '<span>Bạn đang chặn người này</span>';
    } else if (p.friend) {
      banner.classList.add('hidden');
    } else if (p.reqIn) {
      banner.classList.remove('hidden');
      banner.innerHTML = `<span>Muốn kết bạn (còn ${left}/3 tin)</span><div style="display:flex;gap:4px">
        <button class="btn-sm" style="background:#16A34A" onclick="friendAct('accept','${p.userId}')">Chấp nhận</button>
        <button class="btn-sm" style="background:#EF4444" onclick="friendAct('reject','${p.userId}')">Từ chối</button></div>`;
    } else {
      banner.classList.remove('hidden');
      banner.innerHTML = `<span>${p.reqOut ? 'Đã gửi lời mời' : 'Chưa kết bạn'} • Còn ${left}/3 tin</span>`
        + (p.reqOut ? '' : `<button class="btn-sm" onclick="friendAct('send','${p.userId}')">Kết bạn</button>`);
    }
  }
  document.getElementById('msgInput').disabled = !canSend;
  document.getElementById('sendBtn').disabled = !canSend;

  const box = document.getElementById('msgList');
  const atBottom = box.scrollHeight - box.scrollTop - box.clientHeight < 60;
  let mHtml = '';
  for (const m of state.messages) {
    if (m.system) continue;
    const cls = (m.incoming ? 'them' : 'me') + (m.recalled ? ' recalled' : '');
    const recallBtn = (!m.incoming && !m.recalled) ? `<span class="recall-link" onclick="doRecall('${m.id}')">Thu hồi</span>` : '';
    mHtml += `<div class="row ${cls}">
      ${m.incoming && activeIsGroup ? `<div class="meta" style="margin:0 0 2px 4px;font-weight:700;color:#0068FF">${esc(m.senderName)}</div>` : ''}
      <div class="bubble">${esc(m.content)}</div>
      <div class="meta"><span>${esc(m.time)}</span>${recallBtn}</div>
    </div>`;
  }
  if (box.innerHTML !== mHtml) {
    box.innerHTML = mHtml || '<div style="text-align:center;color:#69778C;padding:30px;font-size:13px;">Chưa có tin nhắn nào</div>';
    if (atBottom) box.scrollTop = box.scrollHeight;
  }

  const chips = document.getElementById('chipBar');
  chips.innerHTML = canSend ? state.quickReplies.map(r => `<button class="chip" onclick="sendQuick(${JSON.stringify(r)})">${esc(r)}</button>`).join('') : '';
}
async function sendMsg() {
  const inp = document.getElementById('msgInput');
  const txt = inp.value.trim();
  if (!txt || !activeConv) return;
  inp.value = '';
  const res = await formPost('/api/send', { token, conv: activeConv, text: txt });
  if (!res.ok) alert(res.error);
  pollState();
}
function sendQuick(txt) {
  document.getElementById('msgInput').value = txt;
  sendMsg();
}
async function doRecall(msgId) {
  if (!confirm('Thu hồi tin nhắn này?')) return;
  await formPost('/api/recall', { token, conv: activeConv, msgId });
  pollState();
}
async function friendAct(action, target) {
  await formPost('/api/friend', { token, action, target });
  pollState();
}
async function toggleBlock(target, isBlocked) {
  await formPost('/api/block', { token, action: isBlocked ? 'unblock' : 'block', target });
  pollState();
}
async function promptCreateGroup() {
  const name = prompt('Nhập tên nhóm mới:');
  if (!name || !name.trim()) return;
  const members = state.peers.filter(p => !p.blocked).map(p => p.userId).join(',');
  await formPost('/api/group/create', { token, name: name.trim(), members });
  pollState();
}
if (token) enterApp();
</script>
</body>
</html>
""";
}

