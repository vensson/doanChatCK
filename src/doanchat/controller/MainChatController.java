package doanchat.controller;

import doanchat.model.CallType;
import doanchat.model.ChatMessage;
import doanchat.model.GroupChat;
import doanchat.model.PeerInfo;
import doanchat.model.User;
import doanchat.network.P2PMessageListener;
import doanchat.network.P2PMessageSender;
import doanchat.network.RegistryClient;
import doanchat.network.VideoCallManager;
import doanchat.network.VoiceCallManager;
import doanchat.nlp.NLPQuickReplyService;
import doanchat.view.CustomComponents;
import doanchat.view.CustomComponents.ProgressDialog;
import doanchat.view.CustomComponents.RoundedButton;
import doanchat.view.CustomComponents.RoundedTextField;
import doanchat.view.MainChatFrame;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

/**
 * Main MVC Controller enforcing mutual Friend Requests (acceptance required for
 * unlimited chat,
 * max 3 intro messages to non-friends), P2P Direct/Group Chat, P2P File
 * Transfer,
 * Video/Voice Calls, NLP Quick Replies, and Blocking.
 */
public class MainChatController implements
        MainChatFrame.ViewActionListener,
        RegistryClient.RegistryListener,
        P2PMessageListener.P2PEventListener {

    public static final int MAX_STRANGER_MESSAGES = 3;

    private final User localUser;
    private final RegistryClient registryClient;
    private final P2PMessageListener p2pListener;
    private final P2PMessageSender p2pSender;
    private final NLPQuickReplyService nlpService;
    private final MainChatFrame view;
    private final CallController callController;
    private final Runnable onLogoutCallback;

    private final ExecutorService networkExecutor = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "MainChatController-Worker");
        t.setDaemon(true);
        return t;
    });

    private final Map<String, PeerInfo> peersMap = new ConcurrentHashMap<>();
    private final Map<String, GroupChat> groupsMap = new ConcurrentHashMap<>();
    private final Set<String> friendIds = ConcurrentHashMap.newKeySet();
    private final Set<String> incomingFriendReqIds = ConcurrentHashMap.newKeySet();
    private final Set<String> outgoingFriendReqIds = ConcurrentHashMap.newKeySet();
    private final Set<String> blockedIds = ConcurrentHashMap.newKeySet();
    private final Map<String, Integer> strangerSentCounts = new ConcurrentHashMap<>();
    private final Map<String, List<ChatMessage>> histories = new ConcurrentHashMap<>();
    private final Map<String, ProgressDialog> incomingTransferDialogs = new ConcurrentHashMap<>();

    private PeerInfo activePeer;
    private GroupChat activeGroup;
    private volatile boolean shutDown = false;
    private volatile String pendingCreatedGroupName;
    private volatile java.util.function.Consumer<List<PeerInfo>> activeSearchResultHandler;

    public MainChatController(User localUser,
            RegistryClient registryClient,
            P2PMessageListener p2pListener,
            VoiceCallManager voiceManager,
            VideoCallManager videoManager,
            Runnable onLogoutCallback) {
        this.localUser = localUser;
        this.registryClient = registryClient;
        this.p2pListener = p2pListener;
        this.onLogoutCallback = onLogoutCallback;
        this.p2pSender = new P2PMessageSender();
        this.nlpService = new NLPQuickReplyService();

        String badge = "Online • " + registryClient.getServerHost() + ":" + registryClient.getServerPort();
        this.view = new MainChatFrame(localUser, badge);
        this.view.setActionListener(this);

        this.callController = new CallController(
                localUser, view, p2pSender, voiceManager, videoManager,
                networkExecutor, uid -> peersMap.get(uid.toLowerCase()), this::addSystemNotice);

        this.p2pListener.setBlockedChecker(uid -> blockedIds.contains(uid.toLowerCase()));
        loadHistoryFromDisk();
        this.registryClient.setListener(this);
        this.registryClient.requestStateSync();
        this.registryClient.requestHistorySync();

        this.view.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                shutdown(false);
            }
        });
    }

    public void show() {
        SwingUtilities.invokeLater(() -> view.setVisible(true));
    }

    // ==================== ViewActionListener ====================

    @Override
    public void onPeerSelected(PeerInfo peer) {
        if (peer == null)
            return;
        PeerInfo fresh = peersMap.getOrDefault(peer.getUserId().toLowerCase(), peer);
        fresh.setUnreadCount(0);
        this.activePeer = fresh;
        this.activeGroup = null;

        List<ChatMessage> history = getHistory(fresh.getUserId());
        int sent = strangerSentCounts.getOrDefault(fresh.getUserId().toLowerCase(), 0);
        view.showPeerConversation(fresh, history, computeNlpSuggestions(history), sent, MAX_STRANGER_MESSAGES);
    }

    @Override
    public void onGroupSelected(GroupChat group) {
        if (group == null)
            return;
        GroupChat fresh = groupsMap.getOrDefault(group.getGroupId().toLowerCase(), group);
        fresh.setUnreadCount(0);
        this.activeGroup = fresh;
        this.activePeer = null;

        List<ChatMessage> history = getHistory(fresh.getGroupId());
        view.showGroupConversation(fresh, countOnlineGroupMembers(fresh), history, computeNlpSuggestions(history));
    }

    @Override
    public void onSendMessage(String text) {
        if (text == null || text.isBlank())
            return;
        long now = System.currentTimeMillis();

        if (activePeer != null) {
            PeerInfo target = peersMap.getOrDefault(activePeer.getUserId().toLowerCase(), activePeer);
            if (target.isBlockedByMe() || !target.isOnline()) {
                addSystemNotice(target.getUserId(), "Không thể gửi tin nhắn (người dùng đang offline hoặc bị chặn).");
                return;
            }
            String targetKey = target.getUserId().toLowerCase();
            if (!target.isFriend()) {
                int alreadySent = strangerSentCounts.getOrDefault(targetKey, 0);
                if (alreadySent >= MAX_STRANGER_MESSAGES) {
                    addSystemNotice(target.getUserId(), "Bạn đã gửi tối đa 3/3 tin nhắn làm quen. Hãy chờ "
                            + target.getDisplayName() + " chấp nhận kết bạn!"); 
                    syncActiveHeaderAndSidebar();
                    return;
                }
                strangerSentCounts.put(targetKey, alreadySent + 1);
            }

            ChatMessage out = ChatMessage.text(targetKey,
                    localUser.getUserId(), localUser.getDisplayName(), text, now, false);
            appendMessage(target.getUserId(), out, false);
            target.setLastMessagePreview("Tôi: " + text);
            syncActiveHeaderAndSidebar();
            registryClient.saveMessageToServerDb(out, "", target.getUserId());

            networkExecutor.submit(() -> {
                try {
                    p2pSender.sendDirectMessage(target, out.getId(), localUser.getUserId(), localUser.getDisplayName(),
                            text, now);
                } catch (IOException ex) {
                    SwingUtilities.invokeLater(
                            () -> addSystemNotice(target.getUserId(), "Gửi tin nhắn P2P thất bại: " + ex.getMessage()));
                }
            });
        } else if (activeGroup != null) {
            GroupChat group = groupsMap.getOrDefault(activeGroup.getGroupId().toLowerCase(), activeGroup);
            ChatMessage out = ChatMessage.text(group.getGroupId().toLowerCase(),
                    localUser.getUserId(), localUser.getDisplayName(), text, now, false);
            appendMessage(group.getGroupId(), out, true);
            group.setLastMessagePreview("Tôi: " + text);
            refreshSidebar();
            registryClient.saveMessageToServerDb(out, group.getGroupId(), "");

            List<PeerInfo> onlineMembers = getOnlineGroupMemberPeers(group);
            networkExecutor.submit(() -> {
                int delivered = p2pSender.sendGroupMessage(
                        onlineMembers, out.getId(), group.getGroupId(),
                        localUser.getUserId(), localUser.getDisplayName(), text, now);
                if (onlineMembers.isEmpty()) {
                    SwingUtilities.invokeLater(() -> addSystemNotice(group.getGroupId(),
                            "Hiện chưa có thành viên nào khác online để nhận tin P2P."));
                } else if (delivered == 0) {
                    SwingUtilities.invokeLater(() -> addSystemNotice(group.getGroupId(),
                            "Không gửi được tới thành viên online nào trong nhóm."));
                }
            });
        }
    }

    @Override
    public void onRecallMessage(ChatMessage message) {
        if (message == null || message.isIncoming() || message.isRecalled() || message.isSystemNotice()) {
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(view,
                "Thu hồi (gỡ) tin nhắn này ở cả hai phía?", "Thu hồi tin nhắn", JOptionPane.YES_NO_OPTION);
        if (confirm != JOptionPane.YES_OPTION)
            return;

        message.markRecalled();
        saveHistoryToDisk();
        registryClient.recallMessageInServerDb(message.getId());

        String convKey = message.getConversationKey().toLowerCase();
        boolean isGroup = groupsMap.containsKey(convKey);

        if (isGroup) {
            GroupChat g = groupsMap.get(convKey);
            if (g != null) {
                g.setLastMessagePreview(extractLastPreview(getHistory(convKey)));
                List<PeerInfo> onlineMembers = getOnlineGroupMemberPeers(g);
                networkExecutor.submit(() -> p2pSender.sendGroupRecallMessage(
                        onlineMembers, message.getId(), localUser.getUserId(), g.getGroupId()));
            }
            if (activeGroup != null && activeGroup.getGroupId().equalsIgnoreCase(convKey)) {
                view.renderMessages(getHistory(convKey), true);
            }
        } else {
            PeerInfo target = peersMap.get(convKey);
            if (target != null) {
                target.setLastMessagePreview(extractLastPreview(getHistory(convKey)));
                if (target.isOnline() && !target.isBlockedByMe()) {
                    networkExecutor.submit(() -> {
                        try {
                            p2pSender.sendRecallMessage(target, message.getId(), localUser.getUserId(), "");
                        } catch (IOException ignored) {
                        }
                    });
                }
            }
            if (activePeer != null && activePeer.getUserId().equalsIgnoreCase(convKey)) {
                view.renderMessages(getHistory(convKey), false);
            }
        }
        refreshSidebar();
    }

    @Override
    public void onQuickReplyClicked(String suggestion, boolean sendImmediately) {
        if (suggestion == null || suggestion.isBlank())
            return;
        if (sendImmediately)
            onSendMessage(suggestion);
        else
            view.fillInputText(suggestion);
    }

    @Override
    public void onSendFileRequested() {
        if (activePeer == null && activeGroup == null)
            return;
        if (activePeer != null && !activePeer.isFriend()) {
            JOptionPane.showMessageDialog(view, "Cần kết bạn và được chấp nhận mới có thể gửi tệp tin.", "Chưa kết bạn",
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn tệp gửi trực tiếp P2P TCP");
        if (chooser.showOpenDialog(view) != JFileChooser.APPROVE_OPTION)
            return;
        File file = chooser.getSelectedFile();
        if (file == null || !file.isFile())
            return;

        if (activePeer != null) {
            PeerInfo target = peersMap.getOrDefault(activePeer.getUserId().toLowerCase(), activePeer);
            if (!target.isOnline() || target.isBlockedByMe()) {
                JOptionPane.showMessageDialog(view, "Người nhận hiện không online.", "Thông báo",
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
            sendFileToPeer(target, "", file);
        } else if (activeGroup != null) {
            List<PeerInfo> onlineMembers = getOnlineGroupMemberPeers(activeGroup);
            if (onlineMembers.isEmpty()) {
                addSystemNotice(activeGroup.getGroupId(), "Không có thành viên online nào trong nhóm để gửi tệp.");
                return;
            }
            for (PeerInfo member : onlineMembers) {
                sendFileToPeer(member, activeGroup.getGroupId(), file);
            }
        }
    }

    private void sendFileToPeer(PeerInfo target, String groupIdOrEmpty, File file) {
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        ProgressDialog dlg = new ProgressDialog(view, "Gửi tệp P2P tới " + target.getDisplayName(),
                file.getName(), () -> cancelFlag.set(true));
        dlg.setVisible(true);

        String convKey = groupIdOrEmpty.isEmpty() ? target.getUserId() : groupIdOrEmpty;
        boolean isGroup = !groupIdOrEmpty.isEmpty();

        networkExecutor.submit(() -> p2pSender.sendFile(
                target, localUser.getUserId(), localUser.getDisplayName(), groupIdOrEmpty,
                file, cancelFlag, new P2PMessageSender.FileTransferProgressListener() {
                    @Override
                    public void onStarted(String id, long offset, long total) {
                        SwingUtilities.invokeLater(() -> {
                            if (offset > 0)
                                dlg.setStatusText("Tiếp tục truyền (Resume): " + file.getName());
                            dlg.updateProgress(offset, total);
                        });
                    }

                    @Override
                    public void onProgress(long sent, long total) {
                        SwingUtilities.invokeLater(() -> dlg.updateProgress(sent, total));
                    }

                    @Override
                    public void onCompleted(String id) {
                        SwingUtilities.invokeLater(() -> {
                            dlg.dispose();
                            ChatMessage msg = ChatMessage.file(id, convKey.toLowerCase(),
                                    localUser.getUserId(), localUser.getDisplayName(),
                                    file.getName(), file.length(), file.getAbsolutePath(),
                                    System.currentTimeMillis(), false);
                            appendMessage(convKey, msg, isGroup);
                            registryClient.saveMessageToServerDb(msg,
                                    isGroup ? convKey : "",
                                    isGroup ? "" : target.getUserId());
                        });
                    }

                    @Override
                    public void onCancelled(String id) {
                        SwingUtilities.invokeLater(() -> {
                            dlg.dispose();
                            addSystemNotice(convKey, "Đã hủy gửi tệp '" + file.getName() + "' (gửi lại để Resume).");
                        });
                    }

                    @Override
                    public void onFailed(String id, String reason) {
                        SwingUtilities.invokeLater(() -> {
                            dlg.dispose();
                            addSystemNotice(convKey, "Gửi tệp thất bại: " + reason);
                        });
                    }
                }));
    }

    @Override
    public void onStartCall(PeerInfo peer, CallType callType) {
        if (peer == null)
            return;
        PeerInfo fresh = peersMap.getOrDefault(peer.getUserId().toLowerCase(), peer);
        if (fresh.isBlockedByMe()) {
            JOptionPane.showMessageDialog(view, "Bạn đang chặn người dùng này.", "Đã chặn",
                    JOptionPane.WARNING_MESSAGE);
            return;
        }
        callController.startOutgoingCall(fresh, callType);
    }

    @Override
    public void onAcceptIncomingCallInline() {
        callController.acceptIncomingCall();
    }

    @Override
    public void onRejectIncomingCallInline() {
        callController.rejectIncomingCall();
    }

    @Override
    public void onToggleBlockPeer(PeerInfo peer) {
        if (peer == null)
            return;
        String uid = peer.getUserId();
        if (blockedIds.contains(uid.toLowerCase())) {
            registryClient.unblockUser(uid);
            addSystemNotice(uid, "Đã bỏ chặn " + peer.getDisplayName() + ".");
        } else {
            int confirm = JOptionPane.showConfirmDialog(view,
                    "Chặn " + peer.getDisplayName() + " (" + uid
                            + ")?\nNgười này sẽ không thể nhắn tin, gọi thoại/video hay thấy bạn online.",
                    "Xác nhận chặn", JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                registryClient.blockUser(uid);
                addSystemNotice(uid, "Bạn đã chặn " + peer.getDisplayName() + ".");
            }
        }
    }

    @Override
    public void onSendFriendRequest(PeerInfo peer) {
        if (peer == null)
            return;
        registryClient.sendFriendRequest(peer.getUserId());
        addSystemNotice(peer.getUserId(),
                "Đã gửi lời mời kết bạn tới " + peer.getDisplayName() + ". Đang chờ đối phương chấp nhận.");
    }

    @Override
    public void onAcceptFriendRequest(PeerInfo peer) {
        if (peer == null)
            return;
        registryClient.acceptFriendRequest(peer.getUserId());
        addSystemNotice(peer.getUserId(),
                "Bạn và " + peer.getDisplayName() + " đã trở thành bạn bè! Giờ có thể nhắn tin không giới hạn.");
    }

    @Override
    public void onRejectFriendRequest(PeerInfo peer) {
        if (peer == null)
            return;
        registryClient.rejectFriendRequest(peer.getUserId());
        addSystemNotice(peer.getUserId(), "Đã từ chối lời mời kết bạn từ " + peer.getDisplayName() + ".");
    }

    @Override
    public void onRemoveFriend(PeerInfo peer) {
        if (peer == null)
            return;
        int confirm = JOptionPane.showConfirmDialog(view,
                "Hủy kết bạn với " + peer.getDisplayName() + "?", "Hủy kết bạn", JOptionPane.YES_NO_OPTION);
        if (confirm == JOptionPane.YES_OPTION) {
            registryClient.removeFriend(peer.getUserId());
            addSystemNotice(peer.getUserId(), "Đã hủy kết bạn với " + peer.getDisplayName() + ".");
        }
    }

    @Override
    public void onCreateGroupRequested() {
        JDialog dlg = new JDialog(view, "Tạo nhóm Chat P2P mới", true);
        dlg.setSize(430, 410);
        dlg.setLocationRelativeTo(view);

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(16, 18, 16, 18));

        JPanel top = new JPanel(new BorderLayout(0, 6));
        top.setOpaque(false);
        JLabel lbl = new JLabel("Tên nhóm chat:");
        lbl.setForeground(CustomComponents.TEXT_PRIMARY);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
        RoundedTextField groupNameField = new RoundedTextField("VD: Nhóm Đồ Án Lập Trình Mạng");
        top.add(lbl, BorderLayout.NORTH);
        top.add(groupNameField, BorderLayout.SOUTH);

        JPanel membersList = new JPanel();
        membersList.setLayout(new BoxLayout(membersList, BoxLayout.Y_AXIS));
        membersList.setBackground(CustomComponents.BG_DARKEST);
        membersList.setBorder(new EmptyBorder(8, 10, 8, 10));

        List<JCheckBox> checks = new ArrayList<>();
        for (PeerInfo p : peersMap.values()) {
            if (p.isBlockedByMe())
                continue;
            JCheckBox cb = new JCheckBox(p.getDisplayName() + " (" + p.getUserId() + ")"
                    + (p.isFriend() ? " [Bạn bè]" : "") + (p.isOnline() ? " — Online" : " — Offline"));
            cb.putClientProperty("userId", p.getUserId());
            cb.setOpaque(false);
            cb.setForeground(CustomComponents.TEXT_PRIMARY);
            cb.setFont(new Font("Segoe UI", Font.PLAIN, 13));
            checks.add(cb);
            membersList.add(cb);
        }
        if (checks.isEmpty()) {
            JLabel none = new JLabel("Chưa có tài khoản khác nào trên Server.");
            none.setForeground(CustomComponents.TEXT_MUTED);
            membersList.add(none);
        }

        JScrollPane scroll = new JScrollPane(membersList);
        scroll.setBorder(null);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        footer.setOpaque(false);
        RoundedButton cancelBtn = new RoundedButton("Hủy", CustomComponents.BG_INPUT, CustomComponents.BG_HOVER,
                CustomComponents.TEXT_PRIMARY, 10);
        RoundedButton createBtn = new RoundedButton("Tạo nhóm", CustomComponents.ACCENT_BLUE,
                CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 10);

        cancelBtn.addActionListener(e -> dlg.dispose());
        createBtn.addActionListener(e -> {
            String gName = groupNameField.getText().trim();
            if (gName.isEmpty()) {
                JOptionPane.showMessageDialog(dlg, "Vui lòng nhập tên nhóm.", "Thiếu tên nhóm",
                        JOptionPane.WARNING_MESSAGE);
                return;
            }
            List<String> selectedIds = new ArrayList<>();
            for (JCheckBox cb : checks) {
                if (cb.isSelected())
                    selectedIds.add((String) cb.getClientProperty("userId"));
            }
            pendingCreatedGroupName = gName;
            registryClient.createGroup(gName, selectedIds);
            dlg.dispose();
        });

        footer.add(cancelBtn);
        footer.add(createBtn);

        root.add(top, BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        dlg.setContentPane(root);
        dlg.setVisible(true);
    }

    @Override
    public void onSearchUsersDialogRequested() {
        JDialog dlg = new JDialog(view, "Tìm kiếm & Gửi lời mời kết bạn", true);
        dlg.setSize(480, 430);
        dlg.setLocationRelativeTo(view);

        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBackground(Color.WHITE);
        root.setBorder(new EmptyBorder(16, 18, 16, 18));

        JPanel searchRow = new JPanel(new BorderLayout(8, 0));
        searchRow.setOpaque(false);
        RoundedTextField queryField = new RoundedTextField("Nhập @username hoặc tên hiển thị...");
        RoundedButton searchBtn = new RoundedButton("Tìm", CustomComponents.ACCENT_BLUE,
                CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 10);
        searchRow.add(queryField, BorderLayout.CENTER);
        searchRow.add(searchBtn, BorderLayout.EAST);

        JPanel resultsPanel = new JPanel();
        resultsPanel.setLayout(new BoxLayout(resultsPanel, BoxLayout.Y_AXIS));
        resultsPanel.setBackground(CustomComponents.BG_DARKEST);
        resultsPanel.setBorder(new EmptyBorder(8, 8, 8, 8));

        JScrollPane scroll = new JScrollPane(resultsPanel);
        scroll.setBorder(null);

        activeSearchResultHandler = results -> SwingUtilities.invokeLater(() -> {
            resultsPanel.removeAll();
            if (results.isEmpty()) {
                JLabel empty = new JLabel("Không tìm thấy tài khoản phù hợp.");
                empty.setForeground(CustomComponents.TEXT_MUTED);
                resultsPanel.add(empty);
            } else {
                for (PeerInfo p : results) {
                    String k = p.getUserId().toLowerCase();
                    JPanel row = new JPanel(new BorderLayout(8, 0));
                    row.setOpaque(false);
                    row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 46));
                    row.setBorder(new EmptyBorder(4, 6, 4, 6));

                    JLabel info = new JLabel(
                            p.getDisplayName() + " (" + p.getUserId() + ") • " + (p.isOnline() ? "Online" : "Offline"));
                    info.setForeground(CustomComponents.TEXT_PRIMARY);
                    info.setFont(new Font("Segoe UI", Font.PLAIN, 13));

                    RoundedButton actionBtn;
                    if (friendIds.contains(k)) {
                        actionBtn = new RoundedButton("Bạn bè ✓", CustomComponents.BG_INPUT, CustomComponents.BG_HOVER,
                                CustomComponents.CALL_GREEN, 8);
                        actionBtn.setEnabled(false);
                    } else if (incomingFriendReqIds.contains(k)) {
                        actionBtn = new RoundedButton("Chấp nhận", CustomComponents.CALL_GREEN,
                                CustomComponents.CALL_GREEN_HOVER, Color.WHITE, 8);
                        actionBtn.addActionListener(ev -> {
                            registryClient.acceptFriendRequest(p.getUserId());
                            actionBtn.setText("Bạn bè ✓");
                            actionBtn.setEnabled(false);
                        });
                    } else if (outgoingFriendReqIds.contains(k)) {
                        actionBtn = new RoundedButton("Đã gửi mời", CustomComponents.BG_INPUT,
                                CustomComponents.BG_HOVER, CustomComponents.TEXT_MUTED, 8);
                        actionBtn.setEnabled(false);
                    } else {
                        actionBtn = new RoundedButton("+ Kết bạn", CustomComponents.ACCENT_BLUE,
                                CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 8);
                        actionBtn.addActionListener(ev -> {
                            registryClient.sendFriendRequest(p.getUserId());
                            actionBtn.setText("Đã gửi mời");
                            actionBtn.setEnabled(false);
                        });
                    }

                    row.add(info, BorderLayout.CENTER);
                    row.add(actionBtn, BorderLayout.EAST);
                    resultsPanel.add(row);
                }
            }
            resultsPanel.revalidate();
            resultsPanel.repaint();
        });

        Runnable triggerSearch = () -> registryClient.searchUsers(queryField.getText().trim());
        searchBtn.addActionListener(e -> triggerSearch.run());
        queryField.addActionListener(e -> triggerSearch.run());

        dlg.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                activeSearchResultHandler = null;
            }
        });

        root.add(searchRow, BorderLayout.NORTH);
        root.add(scroll, BorderLayout.CENTER);
        dlg.setContentPane(root);
        triggerSearch.run();
        dlg.setVisible(true);
    }

    @Override
    public void onLogoutRequested() {
        int res = JOptionPane.showConfirmDialog(view, "Bạn có chắc muốn đăng xuất?", "Đăng xuất",
                JOptionPane.YES_NO_OPTION);
        if (res == JOptionPane.YES_OPTION)
            shutdown(true);
    }

    // ==================== RegistryListener ====================

    @Override
    public void onDirectoryUpdated(List<PeerInfo> peers) {
        SwingUtilities.invokeLater(() -> {
            Map<String, PeerInfo> oldMap = new ConcurrentHashMap<>(peersMap);
            peersMap.clear();
            for (PeerInfo p : peers) {
                if (p.getUserId().equalsIgnoreCase(localUser.getUserId()))
                    continue;
                String k = p.getUserId().toLowerCase();
                PeerInfo prev = oldMap.get(k);
                if (prev != null) {
                    p.setUnreadCount(prev.getUnreadCount());
                    p.setLastMessagePreview(prev.getLastMessagePreview());
                } else {
                    p.setLastMessagePreview(extractLastPreview(histories.get(k)));
                }
                applySocialFlags(p);
                peersMap.put(k, p);
            }
            syncActiveHeaderAndSidebar();
        });
    }

    @Override
    public void onFriendsUpdated(Set<String> updatedFriends) {
        SwingUtilities.invokeLater(() -> {
            friendIds.clear();
            friendIds.addAll(updatedFriends);
            for (PeerInfo p : peersMap.values())
                applySocialFlags(p);
            syncActiveHeaderAndSidebar();
        });
    }

    @Override
    public void onFriendRequestsUpdated(Set<String> incoming, Set<String> outgoing) {
        SwingUtilities.invokeLater(() -> {
            incomingFriendReqIds.clear();
            incomingFriendReqIds.addAll(incoming);
            outgoingFriendReqIds.clear();
            outgoingFriendReqIds.addAll(outgoing);
            for (PeerInfo p : peersMap.values())
                applySocialFlags(p);
            syncActiveHeaderAndSidebar();
        });
    }

    @Override
    public void onBlockedUsersUpdated(Set<String> updatedBlocked) {
        SwingUtilities.invokeLater(() -> {
            blockedIds.clear();
            blockedIds.addAll(updatedBlocked);
            for (PeerInfo p : peersMap.values())
                applySocialFlags(p);
            syncActiveHeaderAndSidebar();
        });
    }

    @Override
    public void onGroupsUpdated(List<GroupChat> groups) {
        SwingUtilities.invokeLater(() -> {
            Map<String, GroupChat> old = new ConcurrentHashMap<>(groupsMap);
            groupsMap.clear();
            GroupChat newlyCreated = null;
            String expectedName = pendingCreatedGroupName;
            for (GroupChat g : groups) {
                String k = g.getGroupId().toLowerCase();
                GroupChat prev = old.get(k);
                if (prev != null) {
                    g.setUnreadCount(prev.getUnreadCount());
                    g.setLastMessagePreview(prev.getLastMessagePreview());
                } else {
                    g.setLastMessagePreview(extractLastPreview(histories.get(k)));
                    if (expectedName != null && g.getGroupName().equalsIgnoreCase(expectedName)) {
                        newlyCreated = g;
                    }
                }
                groupsMap.put(k, g);
            }
            if (newlyCreated != null) {
                pendingCreatedGroupName = null;
                view.ensureGroupsVisibleInSidebar();
                onGroupSelected(newlyCreated);
            }
            syncActiveHeaderAndSidebar();
        });
    }

    @Override
    public void onHistoryLoaded(List<ChatMessage> dbMessages) {
        SwingUtilities.invokeLater(() -> {
            if (dbMessages == null || dbMessages.isEmpty())
                return;
            histories.clear();
            strangerSentCounts.clear();
            for (ChatMessage m : dbMessages) {
                String convKey = m.getConversationKey().toLowerCase();
                histories.computeIfAbsent(convKey, k -> new ArrayList<>()).add(m);
                if (!m.isIncoming() && !m.isSystemNotice()) {
                    strangerSentCounts.merge(convKey, 1, Integer::sum);
                }
            }
            for (PeerInfo p : peersMap.values()) {
                p.setLastMessagePreview(extractLastPreview(histories.get(p.getUserId().toLowerCase())));
            }
            for (GroupChat g : groupsMap.values()) {
                g.setLastMessagePreview(extractLastPreview(histories.get(g.getGroupId().toLowerCase())));
            }
            saveHistoryToDisk();
            syncActiveHeaderAndSidebar();
        });
    }

    @Override
    public void onSearchResults(List<PeerInfo> results) {
        java.util.function.Consumer<List<PeerInfo>> handler = activeSearchResultHandler;
        if (handler != null)
            handler.accept(results);
    }

    @Override
    public void onConnectionLost(String reason) {
        SwingUtilities.invokeLater(() -> view.setServerStatus("Mất kết nối Central Server", false));
    }

    // ==================== P2PEventListener ====================

    @Override
    public void onDirectMessageReceived(ChatMessage message) {
        SwingUtilities.invokeLater(() -> {
            String key = message.getSenderUserId().toLowerCase();
            if (blockedIds.contains(key))
                return;

            getHistory(key).add(message);
            saveHistoryToDisk();
            logMessageToDisk(message);

            PeerInfo senderPeer = peersMap.get(key);
            if (senderPeer != null)
                senderPeer.setLastMessagePreview(message.getContent());

            if (activePeer != null && activePeer.getUserId().equalsIgnoreCase(message.getSenderUserId())) {
                view.appendMessage(message, false);
                boolean canReply = activePeer.isFriend()
                        || strangerSentCounts.getOrDefault(key, 0) < MAX_STRANGER_MESSAGES;
                view.setQuickReplies(nlpService.suggestReplies(message.getContent()), canReply);
            } else if (senderPeer != null) {
                senderPeer.incrementUnread();
            }
            refreshSidebar();
        });
    }

    @Override
    public void onGroupMessageReceived(String groupId, ChatMessage message) {
        SwingUtilities.invokeLater(() -> {
            if (blockedIds.contains(message.getSenderUserId().toLowerCase()))
                return;
            String gKey = groupId.toLowerCase();
            getHistory(gKey).add(message);
            saveHistoryToDisk();
            logMessageToDisk(message);

            GroupChat group = groupsMap.get(gKey);
            if (group != null)
                group.setLastMessagePreview(message.getSenderDisplayName() + ": " + message.getContent());

            if (activeGroup != null && activeGroup.getGroupId().equalsIgnoreCase(groupId)) {
                view.appendMessage(message, true);
                view.setQuickReplies(nlpService.suggestReplies(message.getContent()), true);
            } else if (group != null) {
                group.incrementUnread();
            }
            refreshSidebar();
        });
    }

    @Override
    public void onMessageRecalled(String msgId, String senderId, String groupIdOrEmpty) {
        SwingUtilities.invokeLater(() -> {
            if (blockedIds.contains(senderId.toLowerCase()))
                return;
            boolean isGroup = groupIdOrEmpty != null && !groupIdOrEmpty.isBlank();
            String convKey = isGroup ? groupIdOrEmpty.toLowerCase() : senderId.toLowerCase();
            List<ChatMessage> list = histories.get(convKey);
            if (list == null)
                return;

            boolean changed = false;
            for (ChatMessage m : list) {
                if (m.getId().equals(msgId) && m.getSenderUserId().equalsIgnoreCase(senderId)) {
                    m.markRecalled();
                    changed = true;
                    break;
                }
            }
            if (!changed)
                return;

            saveHistoryToDisk();
            if (isGroup) {
                GroupChat g = groupsMap.get(convKey);
                if (g != null)
                    g.setLastMessagePreview(extractLastPreview(list));
                if (activeGroup != null && activeGroup.getGroupId().equalsIgnoreCase(convKey)) {
                    view.renderMessages(list, true);
                }
            } else {
                PeerInfo p = peersMap.get(convKey);
                if (p != null)
                    p.setLastMessagePreview(extractLastPreview(list));
                if (activePeer != null && activePeer.getUserId().equalsIgnoreCase(convKey)) {
                    view.renderMessages(list, false);
                }
            }
            refreshSidebar();
        });
    }

    @Override
    public void onFileReceiveStarted(String transferId, String senderDisplayName, String fileName, long totalSize) {
        SwingUtilities.invokeLater(() -> {
            ProgressDialog dlg = new ProgressDialog(view, "Đang nhận tệp từ " + senderDisplayName, fileName, null);
            dlg.hideCancel();
            dlg.updateProgress(0, totalSize);
            dlg.setVisible(true);
            incomingTransferDialogs.put(transferId, dlg);
        });
    }

    @Override
    public void onFileReceiveProgress(String transferId, long receivedBytes, long totalSize) {
        SwingUtilities.invokeLater(() -> {
            ProgressDialog dlg = incomingTransferDialogs.get(transferId);
            if (dlg != null)
                dlg.updateProgress(receivedBytes, totalSize);
        });
    }

    @Override
    public void onFileReceiveCompleted(String transferId, String groupIdOrEmpty, ChatMessage fileMessage) {
        SwingUtilities.invokeLater(() -> {
            ProgressDialog dlg = incomingTransferDialogs.remove(transferId);
            if (dlg != null)
                dlg.dispose();

            boolean isGroup = groupIdOrEmpty != null && !groupIdOrEmpty.isBlank();
            String convKey = isGroup ? groupIdOrEmpty.toLowerCase() : fileMessage.getSenderUserId().toLowerCase();
            getHistory(convKey).add(fileMessage);
            saveHistoryToDisk();

            if (isGroup) {
                GroupChat g = groupsMap.get(convKey);
                if (g != null)
                    g.setLastMessagePreview("[Tệp] " + fileMessage.getFileName());
                if (activeGroup != null && activeGroup.getGroupId().equalsIgnoreCase(groupIdOrEmpty)) {
                    view.appendMessage(fileMessage, true);
                } else if (g != null)
                    g.incrementUnread();
            } else {
                PeerInfo p = peersMap.get(convKey);
                if (p != null)
                    p.setLastMessagePreview("[Tệp] " + fileMessage.getFileName());
                if (activePeer != null && activePeer.getUserId().equalsIgnoreCase(fileMessage.getSenderUserId())) {
                    view.appendMessage(fileMessage, false);
                } else if (p != null)
                    p.incrementUnread();
            }
            refreshSidebar();
        });
    }

    @Override
    public void onFileReceiveFailed(String transferId, String reason) {
        SwingUtilities.invokeLater(() -> {
            ProgressDialog dlg = incomingTransferDialogs.remove(transferId);
            if (dlg != null)
                dlg.dispose();
        });
    }

    @Override
    public void onIncomingCall(String callerId, String callerDisplayName, String callerIp,
            int callerTcpPort, int audioUdpPort, int videoUdpPort, CallType callType) {
        if (blockedIds.contains(callerId.toLowerCase()))
            return;
        callController.handleIncomingCall(callerId, callerDisplayName, callerIp, callerTcpPort, audioUdpPort,
                videoUdpPort, callType);
    }

    @Override
    public void onCallAccepted(String calleeId, String calleeDisplayName, String calleeIp,
            int audioUdpPort, int videoUdpPort, CallType callType) {
        callController.handleCallAccepted(calleeId, calleeDisplayName, calleeIp, audioUdpPort, videoUdpPort, callType);
    }

    @Override
    public void onCallRejected(String calleeId, String reason) {
        callController.handleCallRejected(calleeId, reason);
    }

    @Override
    public void onCallEnded(String peerId) {
        callController.handleCallEnded(peerId);
    }

    // ==================== Helpers ====================

    private void applySocialFlags(PeerInfo p) {
        String k = p.getUserId().toLowerCase();
        p.setFriend(friendIds.contains(k));
        p.setFriendRequestIncoming(incomingFriendReqIds.contains(k));
        p.setFriendRequestOutgoing(outgoingFriendReqIds.contains(k));
        p.setBlockedByMe(blockedIds.contains(k));
    }

    private void syncActiveHeaderAndSidebar() {
        // ALWAYS refresh sidebar data first so online dots, new groups, and friend-request badges update immediately!
        refreshSidebar();

        if (activePeer != null) {
            PeerInfo refreshed = peersMap.get(activePeer.getUserId().toLowerCase());
            if (refreshed != null) {
                activePeer = refreshed;
                List<ChatMessage> h = getHistory(refreshed.getUserId());
                int sent = strangerSentCounts.getOrDefault(refreshed.getUserId().toLowerCase(), 0);
                view.showPeerConversation(refreshed, h, computeNlpSuggestions(h), sent, MAX_STRANGER_MESSAGES);
            }
        } else if (activeGroup != null) {
            GroupChat refreshed = groupsMap.get(activeGroup.getGroupId().toLowerCase());
            if (refreshed != null) {
                activeGroup = refreshed;
                List<ChatMessage> h = getHistory(refreshed.getGroupId());
                view.showGroupConversation(refreshed, countOnlineGroupMembers(refreshed), h, computeNlpSuggestions(h));
            }
        }
    }

    private void refreshSidebar() {
        List<PeerInfo> peerList = new ArrayList<>(peersMap.values());
        peerList.sort((a, b) -> {
            int cmp = Boolean.compare(b.isOnline(), a.isOnline());
            return cmp != 0 ? cmp : a.getDisplayName().compareToIgnoreCase(b.getDisplayName());
        });
        List<GroupChat> groupList = new ArrayList<>(groupsMap.values());
        groupList.sort((a, b) -> a.getGroupName().compareToIgnoreCase(b.getGroupName()));
        view.updateSidebarData(peerList, groupList, activePeer, activeGroup);
    }

    private List<ChatMessage> getHistory(String key) {
        return histories.computeIfAbsent(key.toLowerCase(), k -> new ArrayList<>());
    }

    private void appendMessage(String convKey, ChatMessage msg, boolean isGroup) {
        getHistory(convKey).add(msg);
        if (!msg.isSystemNotice()) {
            saveHistoryToDisk();
        }
        logMessageToDisk(msg);
        boolean isCurrent = isGroup
                ? (activeGroup != null && activeGroup.getGroupId().equalsIgnoreCase(convKey))
                : (activePeer != null && activePeer.getUserId().equalsIgnoreCase(convKey));
        if (isCurrent)
            view.appendMessage(msg, isGroup);
    }

    private Path getHistoryFilePath() {
        String safeUser = localUser.getUserId().replaceAll("[^a-zA-Z0-9_-]", "_");
        return Paths.get("data", "history_" + safeUser + ".dat");
    }

    @SuppressWarnings("unchecked")
    private void loadHistoryFromDisk() {
        Path file = getHistoryFilePath();
        if (!Files.isRegularFile(file))
            return;
        try (ObjectInputStream ois = new ObjectInputStream(Files.newInputStream(file))) {
            Map<String, List<ChatMessage>> loaded = (Map<String, List<ChatMessage>>) ois.readObject();
            if (loaded != null) {
                for (Map.Entry<String, List<ChatMessage>> entry : loaded.entrySet()) {
                    String convKey = entry.getKey().toLowerCase();
                    List<ChatMessage> msgs = new ArrayList<>(entry.getValue());
                    histories.put(convKey, msgs);

                    // Restore outgoing message count for 3-message stranger limit
                    int sentCount = 0;
                    for (ChatMessage m : msgs) {
                        if (!m.isIncoming() && !m.isSystemNotice())
                            sentCount++;
                    }
                    if (sentCount > 0) {
                        strangerSentCounts.put(convKey, sentCount);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void saveHistoryToDisk() {
        Map<String, List<ChatMessage>> snapshot = new HashMap<>();
        for (Map.Entry<String, List<ChatMessage>> entry : histories.entrySet()) {
            List<ChatMessage> persistable = new ArrayList<>();
            for (ChatMessage m : entry.getValue()) {
                if (!m.isSystemNotice()) {
                    persistable.add(m);
                }
            }
            if (!persistable.isEmpty()) {
                snapshot.put(entry.getKey(), persistable);
            }
        }
        networkExecutor.submit(() -> writeHistorySnapshot(snapshot));
    }

    private synchronized void writeHistorySnapshot(Map<String, List<ChatMessage>> snapshot) {
        try {
            Path file = getHistoryFilePath();
            Files.createDirectories(file.getParent());
            try (ObjectOutputStream oos = new ObjectOutputStream(Files.newOutputStream(file))) {
                oos.writeObject(snapshot);
            }
        } catch (IOException ignored) {
        }
    }

    private String extractLastPreview(List<ChatMessage> msgs) {
        if (msgs == null || msgs.isEmpty())
            return "";
        for (int i = msgs.size() - 1; i >= 0; i--) {
            ChatMessage m = msgs.get(i);
            if (!m.isSystemNotice()) {
                if (m.isRecalled())
                    return "Tin nhắn đã được thu hồi";
                if (m.isFileMessage())
                    return "[Tệp] " + m.getFileName();
                return (m.isIncoming() ? "" : "Tôi: ") + m.getContent();
            }
        }
        return "";
    }

    private void addSystemNotice(String convKey, String text) {
        ChatMessage notice = ChatMessage.systemNotice(convKey.toLowerCase(), text);
        boolean isGroup = groupsMap.containsKey(convKey.toLowerCase());
        appendMessage(convKey, notice, isGroup);
    }

    private List<PeerInfo> getOnlineGroupMemberPeers(GroupChat group) {
        List<PeerInfo> list = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String memberId : group.getMemberUserIds()) {
            String k = memberId.toLowerCase();
            if (k.equalsIgnoreCase(localUser.getUserId()) || !seen.add(k))
                continue;
            PeerInfo p = peersMap.get(k);
            if (p != null && p.isOnline() && !p.isBlockedByMe())
                list.add(p);
        }
        return list;
    }

    private int countOnlineGroupMembers(GroupChat group) {
        int count = 1;
        for (String m : group.getMemberUserIds()) {
            if (m.equalsIgnoreCase(localUser.getUserId()))
                continue;
            PeerInfo p = peersMap.get(m.toLowerCase());
            if (p != null && p.isOnline())
                count++;
        }
        return count;
    }

    private List<String> computeNlpSuggestions(List<ChatMessage> history) {
        if (history != null) {
            for (int i = history.size() - 1; i >= 0; i--) {
                ChatMessage m = history.get(i);
                if (m.isIncoming() && !m.isSystemNotice() && !m.isFileMessage()) {
                    return nlpService.suggestReplies(m.getContent());
                }
            }
        }
        return nlpService.getDefaultReplies();
    }

    private void logMessageToDisk(ChatMessage msg) {
        networkExecutor.submit(() -> {
            try {
                Path dataDir = Paths.get("data");
                Files.createDirectories(dataDir);
                String safeUser = localUser.getUserId().replaceAll("[^a-zA-Z0-9_-]", "_");
                Path logFile = dataDir.resolve("chat_history_" + safeUser + ".log");
                String line = String.format("[%s] (%s) %s: %s%n",
                        msg.getFormattedTime(), msg.getConversationKey(), msg.getSenderUserId(), msg.getContent());
                Files.writeString(logFile, line, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException ignored) {
            }
        });
    }

    public synchronized void shutdown(boolean reopenAuth) {
        if (shutDown)
            return;
        shutDown = true;

        // Flush history synchronously before stopping executor
        Map<String, List<ChatMessage>> snapshot = new HashMap<>();
        for (Map.Entry<String, List<ChatMessage>> entry : histories.entrySet()) {
            List<ChatMessage> persistable = new ArrayList<>();
            for (ChatMessage m : entry.getValue()) {
                if (!m.isSystemNotice())
                    persistable.add(m);
            }
            if (!persistable.isEmpty())
                snapshot.put(entry.getKey(), persistable);
        }
        writeHistorySnapshot(snapshot);

        callController.shutdown();
        registryClient.logout();
        p2pListener.stop();
        networkExecutor.shutdownNow();
        view.dispose();

        if (reopenAuth && onLogoutCallback != null) {
            SwingUtilities.invokeLater(onLogoutCallback);
        }
    }
}
