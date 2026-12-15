package doanchat.view;

import doanchat.model.CallType;
import doanchat.model.ChatMessage;
import doanchat.model.GroupChat;
import doanchat.model.PeerInfo;
import doanchat.model.User;
import doanchat.view.CustomComponents.AvatarCircle;
import doanchat.view.CustomComponents.ChatBubble;
import doanchat.view.CustomComponents.EmptyChatIllustration;
import doanchat.view.CustomComponents.IconType;
import doanchat.view.CustomComponents.RoundedButton;
import doanchat.view.CustomComponents.RoundedPanel;
import doanchat.view.CustomComponents.RoundedTextField;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Bright, modern Zalo/Telegram-Light Main Chat Frame (MVC View).
 * Includes vector icons, Friend Requests tab & inline banner, 3-message stranger limit banner,
 * inline incoming call banner (backup to IncomingCallDialog), and 3 NLP Quick Reply Chips.
 */
public class MainChatFrame extends JFrame {

    public enum SidebarFilter {
        ALL, FRIENDS, REQUESTS, GROUPS, BLOCKED
    }

    public interface ViewActionListener {
        void onPeerSelected(PeerInfo peer);
        void onGroupSelected(GroupChat group);
        void onSendMessage(String text);
        void onRecallMessage(ChatMessage message);
        void onQuickReplyClicked(String suggestion, boolean sendImmediately);
        void onSendFileRequested();
        void onStartCall(PeerInfo peer, CallType callType);
        void onAcceptIncomingCallInline();
        void onRejectIncomingCallInline();
        void onToggleBlockPeer(PeerInfo peer);
        void onSendFriendRequest(PeerInfo peer);
        void onAcceptFriendRequest(PeerInfo peer);
        void onRejectFriendRequest(PeerInfo peer);
        void onRemoveFriend(PeerInfo peer);
        void onCreateGroupRequested();
        void onSearchUsersDialogRequested();
        void onLogoutRequested();
    }

    private final User localUser;
    private ViewActionListener actionListener;

    private JLabel serverStatusLabel;
    private RoundedTextField searchField;
    private SidebarFilter activeFilter = SidebarFilter.ALL;
    private RoundedButton tabAllBtn, tabFriendsBtn, tabRequestsBtn, tabGroupsBtn, tabBlockedBtn;
    private int pendingFriendRequestCount = 0;
    private JPanel conversationListPanel;

    private List<PeerInfo> peers = new ArrayList<>();
    private List<GroupChat> groups = new ArrayList<>();
    private PeerInfo selectedPeer;
    private GroupChat selectedGroup;

    // Chat header & banners
    private AvatarCircle chatHeaderAvatar;
    private JLabel chatTitleLabel;
    private JLabel chatSubLabel;
    private RoundedButton voiceCallBtn;
    private RoundedButton videoCallBtn;
    private RoundedButton sendFileBtn;
    private RoundedButton friendBtn;
    private RoundedButton blockBtn;

    // Inline Incoming Call Banner (guarantees Accept/Reject buttons are always visible!)
    private JPanel incomingCallBanner;
    private JLabel incomingCallLabel;

    // Stranger 3-message limit / Friend Request inline banner
    private JPanel relationshipBanner;
    private JLabel relationshipLabel;
    private JPanel relationshipActions;

    private JPanel messagesContainer;
    private JScrollPane messagesScrollPane;
    private final RoundedButton[] quickReplyChips = new RoundedButton[3];
    private RoundedTextField messageInputField;
    private RoundedButton attachBtn;
    private RoundedButton sendBtn;

    public MainChatFrame(User localUser, String serverBadge) {
        super("HelloChat — " + localUser.getDisplayName() + " (" + localUser.getUserId() + ")");
        this.localUser = localUser;
        initUI(serverBadge);
    }

    public void setActionListener(ViewActionListener actionListener) {
        this.actionListener = actionListener;
    }

    private void initUI(String serverBadge) {
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setMinimumSize(new Dimension(1040, 680));
        setSize(1180, 750);
        setLocationRelativeTo(null);
        getContentPane().setBackground(CustomComponents.BG_DARKEST);
        setLayout(new BorderLayout());

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, buildSidebar(serverBadge), buildCenterChat());
        split.setDividerLocation(340);
        split.setDividerSize(1);
        split.setBorder(null);
        split.setBackground(CustomComponents.BORDER_SUBTLE);
        add(split, BorderLayout.CENTER);
    }

    private JPanel buildSidebar(String serverBadge) {
        JPanel sidebar = new JPanel(new BorderLayout(0, 6));
        sidebar.setBackground(CustomComponents.BG_SIDEBAR);
        sidebar.setPreferredSize(new Dimension(340, 0));
        sidebar.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, CustomComponents.BORDER_SUBTLE));

        JPanel topStack = new JPanel();
        topStack.setLayout(new BoxLayout(topStack, BoxLayout.Y_AXIS));
        topStack.setOpaque(false);
        topStack.setBorder(new EmptyBorder(14, 14, 8, 14));

        // User Profile Header
        JPanel profileRow = new JPanel(new BorderLayout(10, 0));
        profileRow.setOpaque(false);
        profileRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));

        AvatarCircle myAvatar = new AvatarCircle(localUser.getDisplayName(), localUser.getUserId(), 42, true, true);
        JPanel myInfo = new JPanel(new GridLayout(2, 1));
        myInfo.setOpaque(false);
        JLabel myName = new JLabel(localUser.getDisplayName());
        myName.setFont(new Font("Segoe UI", Font.BOLD, 14));
        myName.setForeground(CustomComponents.TEXT_PRIMARY);
        JLabel myId = new JLabel(localUser.getUserId() + "  •  " + localUser.getIpAddress());
        myId.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        myId.setForeground(CustomComponents.TEXT_MUTED);
        myInfo.add(myName);
        myInfo.add(myId);

        RoundedButton logoutBtn = new RoundedButton("", CustomComponents.BG_INPUT, new Color(254, 226, 226), CustomComponents.DANGER_RED, 10);
        logoutBtn.setIcon(CustomComponents.createVectorIcon(IconType.LOGOUT, CustomComponents.DANGER_RED, 16));
        logoutBtn.setToolTipText("Đăng xuất");
        logoutBtn.setBorder(new EmptyBorder(7, 9, 7, 9));
        logoutBtn.addActionListener(e -> {
            if (actionListener != null) actionListener.onLogoutRequested();
        });

        profileRow.add(myAvatar, BorderLayout.WEST);
        profileRow.add(myInfo, BorderLayout.CENTER);
        profileRow.add(logoutBtn, BorderLayout.EAST);

        serverStatusLabel = new JLabel("● " + serverBadge);
        serverStatusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        serverStatusLabel.setForeground(CustomComponents.CALL_GREEN);
        serverStatusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        serverStatusLabel.setBorder(new EmptyBorder(6, 2, 8, 2));

        searchField = new RoundedTextField("Tìm kiếm @id hoặc tên...");
        searchField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { renderConversationList(); }
            @Override public void removeUpdate(DocumentEvent e) { renderConversationList(); }
            @Override public void changedUpdate(DocumentEvent e) { renderConversationList(); }
        });

        // Quick Actions Row
        JPanel quickActions = new JPanel(new GridLayout(1, 2, 8, 0));
        quickActions.setOpaque(false);
        quickActions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        quickActions.setBorder(new EmptyBorder(8, 0, 8, 0));

        RoundedButton createGroupBtn = new RoundedButton("Tạo nhóm",
                CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 10);
        createGroupBtn.setIcon(CustomComponents.createVectorIcon(IconType.GROUP_ADD, Color.WHITE, 15));
        createGroupBtn.setBorder(new EmptyBorder(6, 8, 6, 8));
        createGroupBtn.addActionListener(e -> {
            if (actionListener != null) actionListener.onCreateGroupRequested();
        });

        RoundedButton findUserBtn = new RoundedButton("Tìm bạn",
                CustomComponents.CHIP_BG, CustomComponents.CHIP_HOVER, CustomComponents.ACCENT_BLUE, 10);
        findUserBtn.setIcon(CustomComponents.createVectorIcon(IconType.USER_ADD, CustomComponents.ACCENT_BLUE, 15));
        findUserBtn.setBorderColor(CustomComponents.CHIP_BORDER);
        findUserBtn.setBorder(new EmptyBorder(6, 8, 6, 8));
        findUserBtn.addActionListener(e -> {
            if (actionListener != null) actionListener.onSearchUsersDialogRequested();
        });

        quickActions.add(createGroupBtn);
        quickActions.add(findUserBtn);

        // 5 Filter Tabs (including Lời mời)
        JPanel filterRow = new JPanel(new GridLayout(1, 5, 4, 0));
        filterRow.setOpaque(false);
        filterRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 30));

        tabAllBtn = makeFilterTab("Tất cả", SidebarFilter.ALL);
        tabFriendsBtn = makeFilterTab("Bạn bè", SidebarFilter.FRIENDS);
        tabRequestsBtn = makeFilterTab("Lời mời", SidebarFilter.REQUESTS);
        tabGroupsBtn = makeFilterTab("Nhóm", SidebarFilter.GROUPS);
        tabBlockedBtn = makeFilterTab("Chặn", SidebarFilter.BLOCKED);

        filterRow.add(tabAllBtn);
        filterRow.add(tabFriendsBtn);
        filterRow.add(tabRequestsBtn);
        filterRow.add(tabGroupsBtn);
        filterRow.add(tabBlockedBtn);
        updateFilterTabStyles();

        topStack.add(profileRow);
        topStack.add(serverStatusLabel);
        topStack.add(searchField);
        topStack.add(quickActions);
        topStack.add(filterRow);
        sidebar.add(topStack, BorderLayout.NORTH);

        conversationListPanel = new JPanel();
        conversationListPanel.setLayout(new BoxLayout(conversationListPanel, BoxLayout.Y_AXIS));
        conversationListPanel.setBackground(CustomComponents.BG_SIDEBAR);
        conversationListPanel.setBorder(new EmptyBorder(4, 10, 12, 10));

        JScrollPane scroll = new JScrollPane(conversationListPanel);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(CustomComponents.BG_SIDEBAR);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        sidebar.add(scroll, BorderLayout.CENTER);

        renderConversationList();
        return sidebar;
    }

    private RoundedButton makeFilterTab(String label, SidebarFilter filter) {
        RoundedButton btn = new RoundedButton(label, CustomComponents.BG_INPUT, CustomComponents.BG_HOVER, CustomComponents.TEXT_MUTED, 8) {
            @Override
            protected void paintComponent(java.awt.Graphics g) {
                super.paintComponent(g);
                if (filter == SidebarFilter.REQUESTS && pendingFriendRequestCount > 0) {
                    java.awt.Graphics2D g2 = (java.awt.Graphics2D) g.create();
                    g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                    int dotSize = 9;
                    int dx = getWidth() - dotSize - 3;
                    int dy = 3;
                    g2.setColor(Color.WHITE);
                    g2.fillOval(dx - 1, dy - 1, dotSize + 2, dotSize + 2);
                    g2.setColor(CustomComponents.DANGER_RED);
                    g2.fillOval(dx, dy, dotSize, dotSize);
                    g2.dispose();
                }
            }
        };
        btn.setFont(new Font("Segoe UI", Font.BOLD, 11));
        btn.setBorder(new EmptyBorder(5, 2, 5, 2));
        btn.addActionListener(e -> {
            activeFilter = filter;
            updateFilterTabStyles();
            renderConversationList();
        });
        return btn;
    }

    private void updateFilterTabStyles() {
        styleTab(tabAllBtn, activeFilter == SidebarFilter.ALL);
        styleTab(tabFriendsBtn, activeFilter == SidebarFilter.FRIENDS);
        styleTab(tabRequestsBtn, activeFilter == SidebarFilter.REQUESTS);
        styleTab(tabGroupsBtn, activeFilter == SidebarFilter.GROUPS);
        styleTab(tabBlockedBtn, activeFilter == SidebarFilter.BLOCKED);
    }

    private void styleTab(RoundedButton btn, boolean active) {
        if (active) {
            btn.setColors(CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER);
            btn.setForeground(Color.WHITE);
        } else {
            btn.setColors(CustomComponents.BG_INPUT, CustomComponents.BG_HOVER);
            btn.setForeground(CustomComponents.TEXT_MUTED);
        }
    }

    private JPanel buildCenterChat() {
        JPanel center = new JPanel(new BorderLayout());
        center.setBackground(CustomComponents.BG_DARKEST);

        JPanel northStack = new JPanel();
        northStack.setLayout(new BoxLayout(northStack, BoxLayout.Y_AXIS));
        northStack.setBackground(Color.WHITE);

        // Chat Header
        JPanel chatHeader = new JPanel(new BorderLayout(12, 0));
        chatHeader.setBackground(Color.WHITE);
        chatHeader.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CustomComponents.BORDER_SUBTLE),
                new EmptyBorder(12, 18, 12, 18)
        ));

        JPanel leftHeader = new JPanel(new BorderLayout(10, 0));
        leftHeader.setOpaque(false);

        chatHeaderAvatar = new AvatarCircle("H", "init", 42, false, false);
        JPanel titleCol = new JPanel(new GridLayout(2, 1, 0, 2));
        titleCol.setOpaque(false);

        chatTitleLabel = new JLabel("HelloChat");
        chatTitleLabel.setFont(new Font("Segoe UI", Font.BOLD, 15));
        chatTitleLabel.setForeground(CustomComponents.TEXT_PRIMARY);

        chatSubLabel = new JLabel("Chọn cuộc trò chuyện");
        chatSubLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        chatSubLabel.setForeground(CustomComponents.TEXT_MUTED);

        titleCol.add(chatTitleLabel);
        titleCol.add(chatSubLabel);
        leftHeader.add(chatHeaderAvatar, BorderLayout.WEST);
        leftHeader.add(titleCol, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
        actions.setOpaque(false);

        voiceCallBtn = new RoundedButton("Thoại", CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER, Color.WHITE, 10);
        voiceCallBtn.setIcon(CustomComponents.createVectorIcon(IconType.PHONE, Color.WHITE, 14));

        videoCallBtn = new RoundedButton("Video", CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 10);
        videoCallBtn.setIcon(CustomComponents.createVectorIcon(IconType.VIDEO, Color.WHITE, 14));

        sendFileBtn = new RoundedButton("File", CustomComponents.BG_INPUT, CustomComponents.BG_HOVER, CustomComponents.TEXT_PRIMARY, 10);
        sendFileBtn.setIcon(CustomComponents.createVectorIcon(IconType.FILE, CustomComponents.ACCENT_BLUE, 14));
        sendFileBtn.setBorderColor(CustomComponents.BORDER_SUBTLE);

        friendBtn = new RoundedButton("Kết bạn", CustomComponents.CHIP_BG, CustomComponents.CHIP_HOVER, CustomComponents.ACCENT_BLUE, 10);
        friendBtn.setIcon(CustomComponents.createVectorIcon(IconType.USER_ADD, CustomComponents.ACCENT_BLUE, 14));
        friendBtn.setBorderColor(CustomComponents.CHIP_BORDER);

        blockBtn = new RoundedButton("Chặn", new Color(254, 242, 242), new Color(254, 226, 226), CustomComponents.DANGER_RED, 10);
        blockBtn.setIcon(CustomComponents.createVectorIcon(IconType.BLOCK, CustomComponents.DANGER_RED, 14));
        blockBtn.setBorderColor(new Color(254, 202, 202));

        for (RoundedButton b : new RoundedButton[]{voiceCallBtn, videoCallBtn, sendFileBtn, friendBtn, blockBtn}) {
            b.setBorder(new EmptyBorder(6, 10, 6, 10));
            b.setEnabled(false);
            actions.add(b);
        }

        voiceCallBtn.addActionListener(e -> {
            if (actionListener != null && selectedPeer != null) actionListener.onStartCall(selectedPeer, CallType.VOICE);
        });
        videoCallBtn.addActionListener(e -> {
            if (actionListener != null && selectedPeer != null) actionListener.onStartCall(selectedPeer, CallType.VIDEO);
        });
        sendFileBtn.addActionListener(e -> {
            if (actionListener != null) actionListener.onSendFileRequested();
        });
        friendBtn.addActionListener(e -> {
            if (actionListener == null || selectedPeer == null) return;
            if (selectedPeer.isFriend()) {
                actionListener.onRemoveFriend(selectedPeer);
            } else if (selectedPeer.isFriendRequestIncoming()) {
                actionListener.onAcceptFriendRequest(selectedPeer);
            } else if (!selectedPeer.isFriendRequestOutgoing()) {
                actionListener.onSendFriendRequest(selectedPeer);
            }
        });
        blockBtn.addActionListener(e -> {
            if (actionListener != null && selectedPeer != null) actionListener.onToggleBlockPeer(selectedPeer);
        });

        chatHeader.add(leftHeader, BorderLayout.CENTER);
        chatHeader.add(actions, BorderLayout.EAST);

        // Inline Incoming Call Banner (shown when ringing so Accept/Reject is ALWAYS visible!)
        incomingCallBanner = new JPanel(new BorderLayout(10, 0));
        incomingCallBanner.setBackground(new Color(236, 253, 245));
        incomingCallBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, new Color(167, 243, 208)),
                new EmptyBorder(8, 18, 8, 18)
        ));
        incomingCallBanner.setVisible(false);

        incomingCallLabel = new JLabel("Cuộc gọi đang đến...");
        incomingCallLabel.setFont(new Font("Segoe UI", Font.BOLD, 13));
        incomingCallLabel.setForeground(new Color(6, 95, 70));

        JPanel callBannerBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        callBannerBtns.setOpaque(false);
        RoundedButton inlineAcceptBtn = new RoundedButton("Chấp nhận", CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER, Color.WHITE, 8);
        inlineAcceptBtn.setIcon(CustomComponents.createVectorIcon(IconType.CHECK, Color.WHITE, 13));
        RoundedButton inlineRejectBtn = new RoundedButton("Từ chối", CustomComponents.DANGER_RED, CustomComponents.DANGER_RED_HOVER, Color.WHITE, 8);
        inlineRejectBtn.setIcon(CustomComponents.createVectorIcon(IconType.CLOSE, Color.WHITE, 13));
        inlineAcceptBtn.addActionListener(e -> {
            if (actionListener != null) actionListener.onAcceptIncomingCallInline();
        });
        inlineRejectBtn.addActionListener(e -> {
            if (actionListener != null) actionListener.onRejectIncomingCallInline();
        });
        callBannerBtns.add(inlineAcceptBtn);
        callBannerBtns.add(inlineRejectBtn);
        incomingCallBanner.add(incomingCallLabel, BorderLayout.WEST);
        incomingCallBanner.add(callBannerBtns, BorderLayout.EAST);

        // Inline Relationship / 3-Message Limit Banner
        relationshipBanner = new JPanel(new BorderLayout(10, 0));
        relationshipBanner.setBackground(CustomComponents.BANNER_WARN_BG);
        relationshipBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, CustomComponents.BANNER_WARN_BORDER),
                new EmptyBorder(8, 18, 8, 18)
        ));
        relationshipBanner.setVisible(false);

        relationshipLabel = new JLabel("");
        relationshipLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        relationshipLabel.setForeground(new Color(146, 64, 14));

        relationshipActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        relationshipActions.setOpaque(false);

        relationshipBanner.add(relationshipLabel, BorderLayout.CENTER);
        relationshipBanner.add(relationshipActions, BorderLayout.EAST);

        northStack.add(chatHeader);
        northStack.add(incomingCallBanner);
        northStack.add(relationshipBanner);
        center.add(northStack, BorderLayout.NORTH);

        // Messages area with vector empty-state illustration
        messagesContainer = new JPanel();
        messagesContainer.setLayout(new BoxLayout(messagesContainer, BoxLayout.Y_AXIS));
        messagesContainer.setBackground(CustomComponents.BG_DARKEST);
        messagesContainer.setBorder(new EmptyBorder(16, 20, 16, 20));
        showWelcomeEmptyState();

        messagesScrollPane = new JScrollPane(messagesContainer);
        messagesScrollPane.setBorder(null);
        messagesScrollPane.getViewport().setBackground(CustomComponents.BG_DARKEST);
        messagesScrollPane.getVerticalScrollBar().setUnitIncrement(18);
        center.add(messagesScrollPane, BorderLayout.CENTER);

        // Bottom: 3 NLP Quick Reply Chips directly above the message composer
        JPanel bottomStack = new JPanel(new BorderLayout(0, 8));
        bottomStack.setBackground(Color.WHITE);
        bottomStack.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, CustomComponents.BORDER_SUBTLE),
                new EmptyBorder(10, 18, 12, 18)
        ));

        JPanel nlpRow = new JPanel(new GridLayout(1, 3, 8, 0));
        nlpRow.setOpaque(false);
        for (int i = 0; i < 3; i++) {
            RoundedButton chip = new RoundedButton("Gợi ý nhanh " + (i + 1),
                    CustomComponents.CHIP_BG, CustomComponents.CHIP_HOVER, CustomComponents.ACCENT_BLUE, 18);
            chip.setBorderColor(CustomComponents.CHIP_BORDER);
            chip.setFont(new Font("Segoe UI", Font.PLAIN, 12));
            chip.setBorder(new EmptyBorder(6, 10, 6, 10));
            chip.setEnabled(false);
            chip.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (!chip.isEnabled() || actionListener == null) return;
                    String full = (String) chip.getClientProperty("fullText");
                    if (full == null || full.isBlank()) full = chip.getText();
                    actionListener.onQuickReplyClicked(full, SwingUtilities.isLeftMouseButton(e));
                }
            });
            quickReplyChips[i] = chip;
            nlpRow.add(chip);
        }

        JPanel composerRow = new JPanel(new BorderLayout(8, 0));
        composerRow.setOpaque(false);

        attachBtn = new RoundedButton("Tệp", CustomComponents.BG_INPUT, CustomComponents.BG_HOVER, CustomComponents.TEXT_PRIMARY, 10);
        attachBtn.setIcon(CustomComponents.createVectorIcon(IconType.FILE, CustomComponents.ACCENT_BLUE, 15));
        attachBtn.setBorderColor(CustomComponents.BORDER_SUBTLE);
        attachBtn.setPreferredSize(new Dimension(82, 40));
        attachBtn.setEnabled(false);
        attachBtn.addActionListener(e -> {
            if (actionListener != null) actionListener.onSendFileRequested();
        });

        messageInputField = new RoundedTextField("Nhập tin nhắn...");
        messageInputField.setEnabled(false);
        messageInputField.addActionListener(e -> triggerSend());

        sendBtn = new RoundedButton("Gửi", CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 10);
        sendBtn.setIcon(CustomComponents.createVectorIcon(IconType.SEND, Color.WHITE, 14));
        sendBtn.setPreferredSize(new Dimension(92, 40));
        sendBtn.setEnabled(false);
        sendBtn.addActionListener(e -> triggerSend());

        composerRow.add(attachBtn, BorderLayout.WEST);
        composerRow.add(messageInputField, BorderLayout.CENTER);
        composerRow.add(sendBtn, BorderLayout.EAST);

        bottomStack.add(nlpRow, BorderLayout.NORTH);
        bottomStack.add(composerRow, BorderLayout.SOUTH);
        center.add(bottomStack, BorderLayout.SOUTH);

        return center;
    }

    private void showWelcomeEmptyState() {
        messagesContainer.removeAll();
        messagesContainer.add(Box.createVerticalGlue());
        EmptyChatIllustration art = new EmptyChatIllustration();
        art.setAlignmentX(Component.CENTER_ALIGNMENT);
        JLabel title = new JLabel("HelloChat");
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(CustomComponents.ACCENT_BLUE);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);

        messagesContainer.add(art);
        messagesContainer.add(Box.createVerticalStrut(10));
        messagesContainer.add(title);
        messagesContainer.add(Box.createVerticalGlue());
        messagesContainer.revalidate();
        messagesContainer.repaint();
    }

    private void triggerSend() {
        if (actionListener == null) return;
        String text = messageInputField.getText();
        if (text == null || text.isBlank()) return;
        messageInputField.setText("");
        actionListener.onSendMessage(text.trim());
    }

    public void showIncomingCallBanner(String callerDisplayName, CallType callType) {
        incomingCallLabel.setText((callType == CallType.VIDEO ? "Cuộc gọi VIDEO" : "Cuộc gọi THOẠI")
                + " đang đến từ " + callerDisplayName + " — Nhấn Chấp nhận để nghe!");
        incomingCallBanner.setVisible(true);
        incomingCallBanner.revalidate();
        incomingCallBanner.repaint();
    }

    public void hideIncomingCallBanner() {
        incomingCallBanner.setVisible(false);
    }

    public void setServerStatus(String text, boolean online) {
        serverStatusLabel.setText("● " + text);
        serverStatusLabel.setForeground(online ? CustomComponents.CALL_GREEN : CustomComponents.DANGER_RED);
    }

    public void ensureGroupsVisibleInSidebar() {
        if (activeFilter != SidebarFilter.ALL && activeFilter != SidebarFilter.GROUPS) {
            activeFilter = SidebarFilter.ALL;
            updateFilterTabStyles();
        }
    }

    public void updateSidebarData(List<PeerInfo> peers, List<GroupChat> groups,
                                  PeerInfo activePeer, GroupChat activeGroup) {
        this.peers = new ArrayList<>(peers);
        this.groups = new ArrayList<>(groups);
        this.selectedPeer = activePeer;
        this.selectedGroup = activeGroup;

        long reqCount = peers.stream().filter(PeerInfo::isFriendRequestIncoming).count();
        this.pendingFriendRequestCount = (int) reqCount;
        tabRequestsBtn.setText(reqCount > 0 ? "Mời(" + reqCount + ")" : "Lời mời");
        tabRequestsBtn.repaint();
        renderConversationList();
    }

    private void renderConversationList() {
        conversationListPanel.removeAll();
        String q = searchField != null ? searchField.getText().trim().toLowerCase() : "";
        int count = 0;

        if (activeFilter == SidebarFilter.ALL || activeFilter == SidebarFilter.GROUPS) {
            for (GroupChat g : groups) {
                if (!q.isEmpty() && !g.getGroupName().toLowerCase().contains(q)
                        && !g.getGroupId().toLowerCase().contains(q)) continue;
                conversationListPanel.add(createGroupCard(g));
                conversationListPanel.add(Box.createVerticalStrut(6));
                count++;
            }
        }

        if (activeFilter != SidebarFilter.GROUPS) {
            for (PeerInfo p : peers) {
                if (activeFilter == SidebarFilter.FRIENDS && (!p.isFriend() || p.isBlockedByMe())) continue;
                if (activeFilter == SidebarFilter.REQUESTS && !p.isFriendRequestIncoming()) continue;
                if (activeFilter == SidebarFilter.BLOCKED && !p.isBlockedByMe()) continue;
                if (activeFilter == SidebarFilter.ALL && p.isBlockedByMe()) continue;

                if (!q.isEmpty() && !p.getDisplayName().toLowerCase().contains(q)
                        && !p.getUserId().toLowerCase().contains(q)) continue;

                conversationListPanel.add(createPeerCard(p));
                conversationListPanel.add(Box.createVerticalStrut(6));
                count++;
            }
        }

        if (count == 0) {
            JLabel empty = new JLabel("Không có mục nào để hiển thị.");
            empty.setFont(new Font("Segoe UI", Font.ITALIC, 12));
            empty.setForeground(CustomComponents.TEXT_MUTED);
            empty.setBorder(new EmptyBorder(18, 6, 6, 6));
            empty.setAlignmentX(Component.LEFT_ALIGNMENT);
            conversationListPanel.add(empty);
        }

        conversationListPanel.add(Box.createVerticalGlue());
        conversationListPanel.revalidate();
        conversationListPanel.repaint();
    }

    private JPanel createPeerCard(PeerInfo peer) {
        boolean selected = selectedPeer != null && selectedPeer.equals(peer);
        RoundedPanel card = new RoundedPanel(12,
                selected ? CustomComponents.BG_SELECTED : Color.WHITE,
                selected ? CustomComponents.ACCENT_BLUE : CustomComponents.BORDER_SUBTLE);
        card.setLayout(new BorderLayout(10, 0));
        card.setBorder(new EmptyBorder(8, 10, 8, 10));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        card.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                if (!selected) card.setFillColor(CustomComponents.BG_HOVER);
            }
            @Override public void mouseExited(MouseEvent e) {
                if (!selected) card.setFillColor(Color.WHITE);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (actionListener != null) actionListener.onPeerSelected(peer);
            }
        });

        AvatarCircle avatar = new AvatarCircle(peer.getDisplayName(), peer.getUserId(), 40, true, peer.isOnline());

        JPanel center = new JPanel(new GridLayout(2, 1, 0, 2));
        center.setOpaque(false);

        String badge = peer.isBlockedByMe() ? " [Chặn]"
                : (peer.isFriend() ? " • Bạn bè"
                : (peer.isFriendRequestIncoming() ? " • Muốn kết bạn"
                : (peer.isFriendRequestOutgoing() ? " • Đã gửi mời" : "")));
        JLabel name = new JLabel(peer.getDisplayName() + badge);
        name.setFont(new Font("Segoe UI", Font.BOLD, 13));
        name.setForeground(CustomComponents.TEXT_PRIMARY);

        String subText = !peer.getLastMessagePreview().isEmpty()
                ? peer.getLastMessagePreview()
                : peer.getUserId() + (peer.isOnline() ? " • Online" : " • Offline");
        JLabel sub = new JLabel(truncate(subText, 30));
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        sub.setForeground(CustomComponents.TEXT_MUTED);

        center.add(name);
        center.add(sub);

        card.add(avatar, BorderLayout.WEST);
        card.add(center, BorderLayout.CENTER);
        if (peer.getUnreadCount() > 0) {
            card.add(createUnreadBadge(peer.getUnreadCount()), BorderLayout.EAST);
        }
        return card;
    }

    private JPanel createGroupCard(GroupChat group) {
        boolean selected = selectedGroup != null && selectedGroup.equals(group);
        RoundedPanel card = new RoundedPanel(12,
                selected ? CustomComponents.BG_SELECTED : Color.WHITE,
                selected ? CustomComponents.ACCENT_BLUE : CustomComponents.BORDER_SUBTLE);
        card.setLayout(new BorderLayout(10, 0));
        card.setBorder(new EmptyBorder(8, 10, 8, 10));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, 66));
        card.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        card.addMouseListener(new MouseAdapter() {
            @Override public void mouseEntered(MouseEvent e) {
                if (!selected) card.setFillColor(CustomComponents.BG_HOVER);
            }
            @Override public void mouseExited(MouseEvent e) {
                if (!selected) card.setFillColor(Color.WHITE);
            }
            @Override public void mouseClicked(MouseEvent e) {
                if (actionListener != null) actionListener.onGroupSelected(group);
            }
        });

        AvatarCircle avatar = new AvatarCircle("#" + group.getGroupName(), group.getGroupId(), 40, false, false);

        JPanel center = new JPanel(new GridLayout(2, 1, 0, 2));
        center.setOpaque(false);

        JLabel name = new JLabel("[Nhóm] " + group.getGroupName());
        name.setFont(new Font("Segoe UI", Font.BOLD, 13));
        name.setForeground(CustomComponents.ACCENT_BLUE);

        String subText = !group.getLastMessagePreview().isEmpty()
                ? group.getLastMessagePreview()
                : group.getMemberUserIds().size() + " thành viên • P2P Mesh";
        JLabel sub = new JLabel(truncate(subText, 30));
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        sub.setForeground(CustomComponents.TEXT_MUTED);

        center.add(name);
        center.add(sub);

        card.add(avatar, BorderLayout.WEST);
        card.add(center, BorderLayout.CENTER);
        if (group.getUnreadCount() > 0) {
            card.add(createUnreadBadge(group.getUnreadCount()), BorderLayout.EAST);
        }
        return card;
    }

    private JPanel createUnreadBadge(int count) {
        JPanel wrap = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 10));
        wrap.setOpaque(false);
        RoundedPanel pill = new RoundedPanel(12, CustomComponents.DANGER_RED);
        pill.setLayout(new FlowLayout(FlowLayout.CENTER, 6, 2));
        JLabel lbl = new JLabel(String.valueOf(count));
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
        lbl.setForeground(Color.WHITE);
        pill.add(lbl);
        wrap.add(pill);
        return wrap;
    }

    public void showPeerConversation(PeerInfo peer, List<ChatMessage> history,
                                     List<String> quickReplies, int sentStrangerMsgs, int maxStrangerMsgs) {
        this.selectedPeer = peer;
        this.selectedGroup = null;

        chatHeaderAvatar.update(peer.getDisplayName(), peer.getUserId(), true, peer.isOnline());
        chatTitleLabel.setText(peer.getDisplayName());
        String status = peer.isBlockedByMe()
                ? peer.getUserId() + "  •  Đang bị chặn"
                : peer.getUserId() + (peer.isOnline()
                ? "  •  Đang trực tuyến (" + peer.getIpAddress() + ")"
                : "  •  Đang ngoại tuyến");
        chatSubLabel.setText(status);

        boolean canOnlineTalk = peer.isOnline() && !peer.isBlockedByMe();
        boolean withinMessageLimit = peer.isFriend() || sentStrangerMsgs < maxStrangerMsgs;
        boolean canSendNow = canOnlineTalk && withinMessageLimit;

        voiceCallBtn.setVisible(true);
        videoCallBtn.setVisible(true);
        friendBtn.setVisible(true);
        blockBtn.setVisible(true);

        voiceCallBtn.setEnabled(canOnlineTalk);
        videoCallBtn.setEnabled(canOnlineTalk);
        sendFileBtn.setEnabled(canOnlineTalk && peer.isFriend());

        // Friend button label & state
        if (peer.isBlockedByMe()) {
            friendBtn.setEnabled(false);
            friendBtn.setText("Đã chặn");
        } else if (peer.isFriend()) {
            friendBtn.setEnabled(true);
            friendBtn.setText("Bạn bè ✓");
        } else if (peer.isFriendRequestIncoming()) {
            friendBtn.setEnabled(true);
            friendBtn.setText("Chấp nhận");
        } else if (peer.isFriendRequestOutgoing()) {
            friendBtn.setEnabled(false);
            friendBtn.setText("Đã gửi mời");
        } else {
            friendBtn.setEnabled(true);
            friendBtn.setText("Kết bạn");
        }

        blockBtn.setEnabled(true);
        blockBtn.setText(peer.isBlockedByMe() ? "Bỏ chặn" : "Chặn");

        updateRelationshipBanner(peer, sentStrangerMsgs, maxStrangerMsgs);

        attachBtn.setEnabled(canOnlineTalk && peer.isFriend());
        messageInputField.setEnabled(canSendNow);
        sendBtn.setEnabled(canSendNow);

        renderMessages(history, false);
        setQuickReplies(quickReplies, canSendNow);
        renderConversationList();
    }

    private void updateRelationshipBanner(PeerInfo peer, int sentStrangerMsgs, int maxStrangerMsgs) {
        relationshipActions.removeAll();
        if (peer.isBlockedByMe()) {
            relationshipLabel.setText("Bạn đang chặn người dùng này. Bỏ chặn để tiếp tục liên lạc.");
            relationshipBanner.setVisible(true);
        } else if (peer.isFriend()) {
            relationshipBanner.setVisible(false);
        } else if (peer.isFriendRequestIncoming()) {
            int left = Math.max(0, maxStrangerMsgs - sentStrangerMsgs);
            relationshipLabel.setText(peer.getDisplayName() + " đã gửi lời mời kết bạn! Chấp nhận để nhắn tin không giới hạn (còn " + left + "/" + maxStrangerMsgs + " tin làm quen).");
            RoundedButton acceptBtn = new RoundedButton("Chấp nhận", CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER, Color.WHITE, 8);
            RoundedButton rejectBtn = new RoundedButton("Từ chối", CustomComponents.DANGER_RED, CustomComponents.DANGER_RED_HOVER, Color.WHITE, 8);
            acceptBtn.addActionListener(e -> { if (actionListener != null) actionListener.onAcceptFriendRequest(peer); });
            rejectBtn.addActionListener(e -> { if (actionListener != null) actionListener.onRejectFriendRequest(peer); });
            relationshipActions.add(acceptBtn);
            relationshipActions.add(rejectBtn);
            relationshipBanner.setVisible(true);
        } else {
            int left = Math.max(0, maxStrangerMsgs - sentStrangerMsgs);
            if (left > 0) {
                relationshipLabel.setText(peer.isFriendRequestOutgoing()
                        ? "Đã gửi lời mời kết bạn • Còn " + left + "/" + maxStrangerMsgs + " tin nhắn"
                        : "Chưa kết bạn • Còn " + left + "/" + maxStrangerMsgs + " tin nhắn làm quen");
            } else {
                relationshipLabel.setText("Đã hết 3/3 tin nhắn làm quen — Chờ chấp nhận kết bạn");
            }
            if (!peer.isFriendRequestOutgoing()) {
                RoundedButton sendReqBtn = new RoundedButton("Gửi lời mời kết bạn", CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 8);
                sendReqBtn.addActionListener(e -> { if (actionListener != null) actionListener.onSendFriendRequest(peer); });
                relationshipActions.add(sendReqBtn);
            }
            relationshipBanner.setVisible(true);
        }
        relationshipBanner.revalidate();
        relationshipBanner.repaint();
    }

    public void showGroupConversation(GroupChat group, int onlineMemberCount, List<ChatMessage> history, List<String> quickReplies) {
        this.selectedPeer = null;
        this.selectedGroup = group;
        relationshipBanner.setVisible(false);

        chatHeaderAvatar.update(group.getGroupName(), group.getGroupId(), false, false);
        chatTitleLabel.setText("[Nhóm] " + group.getGroupName());
        chatSubLabel.setText(group.getMemberUserIds().size() + " thành viên (" + onlineMemberCount + " online)  •  "
                + String.join(", ", group.getMemberUserIds()));

        voiceCallBtn.setVisible(false);
        videoCallBtn.setVisible(false);
        friendBtn.setVisible(false);
        blockBtn.setVisible(false);
        sendFileBtn.setEnabled(true);

        attachBtn.setEnabled(true);
        messageInputField.setEnabled(true);
        sendBtn.setEnabled(true);

        renderMessages(history, true);
        setQuickReplies(quickReplies, true);
        renderConversationList();
    }

    public void renderMessages(List<ChatMessage> messages, boolean isGroupChat) {
        messagesContainer.removeAll();
        if (messages == null || messages.isEmpty()) {
            JLabel empty = new JLabel("Chưa có tin nhắn nào. Hãy gửi lời chào đầu tiên!");
            empty.setFont(new Font("Segoe UI", Font.ITALIC, 13));
            empty.setForeground(CustomComponents.TEXT_MUTED);
            empty.setAlignmentX(Component.CENTER_ALIGNMENT);
            messagesContainer.add(Box.createVerticalStrut(30));
            messagesContainer.add(empty);
        } else {
            for (ChatMessage m : messages) {
                messagesContainer.add(new ChatBubble(m, isGroupChat, msg -> {
                    if (actionListener != null) actionListener.onRecallMessage(msg);
                }));
                messagesContainer.add(Box.createVerticalStrut(10));
            }
        }
        messagesContainer.revalidate();
        messagesContainer.repaint();
        scrollToBottom();
    }

    public void appendMessage(ChatMessage message, boolean isGroupChat) {
        if (messagesContainer.getComponentCount() == 2 && messagesContainer.getComponent(1) instanceof JLabel) {
            messagesContainer.removeAll();
        }
        messagesContainer.add(new ChatBubble(message, isGroupChat, msg -> {
            if (actionListener != null) actionListener.onRecallMessage(msg);
        }));
        messagesContainer.add(Box.createVerticalStrut(10));
        messagesContainer.revalidate();
        messagesContainer.repaint();
        scrollToBottom();
    }

    public void setQuickReplies(List<String> suggestions, boolean enabled) {
        for (int i = 0; i < 3; i++) {
            if (suggestions != null && i < suggestions.size()) {
                String full = suggestions.get(i);
                quickReplyChips[i].putClientProperty("fullText", full);
                quickReplyChips[i].setText(truncate(full, 32));
                quickReplyChips[i].setToolTipText(full + " (Chuột trái: gửi ngay • Chuột phải: điền vào ô)");
                quickReplyChips[i].setEnabled(enabled);
            } else {
                quickReplyChips[i].setText("...");
                quickReplyChips[i].setEnabled(false);
            }
        }
    }

    public void fillInputText(String text) {
        messageInputField.setText(text);
        messageInputField.requestFocusInWindow();
    }

    private void scrollToBottom() {
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = messagesScrollPane.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    private static String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
