package doanchat;

import doanchat.model.AccountCredentials;
import doanchat.model.PeerInfo;
import doanchat.network.CentralServer;
import doanchat.network.NetworkUtils;
import doanchat.network.WebBridgeServer;
import doanchat.view.CustomComponents;
import doanchat.view.CustomComponents.IconType;
import doanchat.view.CustomComponents.RoundedButton;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;

/**
 * HelloChat Server Console — Start/Stop Server & User Account Management.
 */
public class ServerMain {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }

        int port = CentralServer.DEFAULT_PORT;
        if (args != null && args.length > 0) {
            try { port = Integer.parseInt(args[0]); } catch (NumberFormatException ignored) {}
        }
        int finalPort = port;
        SwingUtilities.invokeLater(() -> launchServerMonitor(finalPort));
    }

    public static void launchServerMonitor(int port) {
        CentralServer server = new CentralServer(port);
        WebBridgeServer webBridge = new WebBridgeServer(WebBridgeServer.DEFAULT_WEB_PORT, port);
        String lanIp = NetworkUtils.detectLanIpAddress();

        JFrame frame = new JFrame("HelloChat Server — " + lanIp + ":" + port);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(860, 580);
        frame.setMinimumSize(new Dimension(740, 500));
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(CustomComponents.BG_DARKEST);
        root.setBorder(new EmptyBorder(14, 18, 14, 18));

        // Top Header Bar
        JPanel headerCard = new JPanel(new BorderLayout(12, 0));
        headerCard.setBackground(Color.WHITE);
        headerCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(CustomComponents.BORDER_SUBTLE),
                new EmptyBorder(12, 16, 12, 16)
        ));

        JPanel leftBrand = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        leftBrand.setOpaque(false);
        JLabel logo = new JLabel(CustomComponents.createVectorIcon(IconType.LOGO, CustomComponents.ACCENT_BLUE, 34));
        JPanel titleCol = new JPanel(new GridLayout(2, 1, 0, 2));
        titleCol.setOpaque(false);
        JLabel title = new JLabel("HelloChat Server");
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(CustomComponents.ACCENT_BLUE);
        JLabel endpointLbl = new JLabel("IP: " + lanIp + ":" + port + "  •  Web iPhone: http://" + lanIp + ":" + WebBridgeServer.DEFAULT_WEB_PORT);
        endpointLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        endpointLbl.setForeground(CustomComponents.TEXT_MUTED);
        titleCol.add(title);
        titleCol.add(endpointLbl);
        leftBrand.add(logo);
        leftBrand.add(titleCol);

        JPanel rightControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 4));
        rightControls.setOpaque(false);

        JLabel statusBadge = new JLabel("● Đang chạy");
        statusBadge.setFont(new Font("Segoe UI", Font.BOLD, 13));
        statusBadge.setForeground(CustomComponents.CALL_GREEN);

        RoundedButton toggleServerBtn = new RoundedButton("Dừng Server",
                CustomComponents.DANGER_RED, CustomComponents.DANGER_RED_HOVER, Color.WHITE, 10);
        toggleServerBtn.setPreferredSize(new Dimension(135, 36));

        rightControls.add(statusBadge);
        rightControls.add(toggleServerBtn);

        headerCard.add(leftBrand, BorderLayout.WEST);
        headerCard.add(rightControls, BorderLayout.EAST);
        root.add(headerCard, BorderLayout.NORTH);

        // Tabs: Quản lý tài khoản | Đang trực tuyến | Nhật ký
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(new Font("Segoe UI", Font.BOLD, 13));

        // Tab 1: Account Management
        DefaultTableModel accountModel = new DefaultTableModel(
                new Object[]{"User ID", "Tên hiển thị", "Trạng thái", "IP LAN", "Ngày tạo"}, 0
        ) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable accountTable = new JTable(accountModel);
        accountTable.setRowHeight(28);
        accountTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        accountTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        accountTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));

        Runnable refreshAccountsTable = () -> {
            accountModel.setRowCount(0);
            for (AccountCredentials acc : server.getAllAccountsSnapshot()) {
                PeerInfo online = server.getOnlinePeer(acc.getUserId());
                String state = online != null ? "Online" : "Offline";
                String ip = online != null ? online.getIpAddress() : "—";
                String created = DATE_FMT.format(LocalDateTime.ofInstant(
                        Instant.ofEpochMilli(acc.getCreatedAtMillis()), ZoneId.systemDefault()));
                accountModel.addRow(new Object[]{acc.getUserId(), acc.getDisplayName(), state, ip, created});
            }
        };

        JPanel accountPanel = new JPanel(new BorderLayout(0, 10));
        accountPanel.setBackground(Color.WHITE);
        accountPanel.setBorder(new EmptyBorder(10, 10, 10, 10));

        JPanel accountToolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        accountToolbar.setOpaque(false);

        RoundedButton refreshAccBtn = new RoundedButton("Làm mới",
                CustomComponents.BG_INPUT, CustomComponents.BG_HOVER, CustomComponents.TEXT_PRIMARY, 8);
        refreshAccBtn.setBorderColor(CustomComponents.BORDER_SUBTLE);

        RoundedButton resetPassBtn = new RoundedButton("Đổi mật khẩu",
                CustomComponents.CHIP_BG, CustomComponents.CHIP_HOVER, CustomComponents.ACCENT_BLUE, 8);
        resetPassBtn.setBorderColor(CustomComponents.CHIP_BORDER);

        RoundedButton kickBtn = new RoundedButton("Ngắt kết nối",
                new Color(254, 243, 199), new Color(253, 230, 138), new Color(146, 64, 14), 8);

        RoundedButton deleteAccBtn = new RoundedButton("Xóa tài khoản",
                CustomComponents.DANGER_RED, CustomComponents.DANGER_RED_HOVER, Color.WHITE, 8);

        refreshAccBtn.addActionListener(e -> refreshAccountsTable.run());

        resetPassBtn.addActionListener(e -> {
            int row = accountTable.getSelectedRow();
            if (row < 0) {
                JOptionPane.showMessageDialog(frame, "Chọn một tài khoản trong bảng.", "Thông báo", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            String uid = (String) accountModel.getValueAt(row, 0);
            JPasswordField pf = new JPasswordField();
            int ok = JOptionPane.showConfirmDialog(frame, pf, "Nhập mật khẩu mới cho " + uid, JOptionPane.OK_CANCEL_OPTION);
            if (ok == JOptionPane.OK_OPTION) {
                String newPass = new String(pf.getPassword());
                if (newPass.length() < 4) {
                    JOptionPane.showMessageDialog(frame, "Mật khẩu tối thiểu 4 ký tự.", "Lỗi", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                if (server.resetAccountPassword(uid, NetworkUtils.sha256Hex(newPass))) {
                    JOptionPane.showMessageDialog(frame, "Đã đổi mật khẩu cho " + uid, "Thành công", JOptionPane.INFORMATION_MESSAGE);
                }
            }
        });

        kickBtn.addActionListener(e -> {
            int row = accountTable.getSelectedRow();
            if (row < 0) return;
            String uid = (String) accountModel.getValueAt(row, 0);
            if (!server.kickUser(uid)) {
                JOptionPane.showMessageDialog(frame, uid + " hiện không online.", "Thông báo", JOptionPane.INFORMATION_MESSAGE);
            }
            refreshAccountsTable.run();
        });

        deleteAccBtn.addActionListener(e -> {
            int row = accountTable.getSelectedRow();
            if (row < 0) return;
            String uid = (String) accountModel.getValueAt(row, 0);
            int confirm = JOptionPane.showConfirmDialog(frame,
                    "Xóa vĩnh viễn tài khoản " + uid + "?", "Xác nhận xóa", JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                server.deleteAccount(uid);
                refreshAccountsTable.run();
            }
        });

        accountToolbar.add(refreshAccBtn);
        accountToolbar.add(resetPassBtn);
        accountToolbar.add(kickBtn);
        accountToolbar.add(deleteAccBtn);

        accountPanel.add(accountToolbar, BorderLayout.NORTH);
        accountPanel.add(new JScrollPane(accountTable), BorderLayout.CENTER);
        tabs.addTab("Quản lý tài khoản", accountPanel);

        // Tab 2: Live Online Peers
        DefaultTableModel onlineModel = new DefaultTableModel(
                new Object[]{"User ID", "Tên hiển thị", "IP LAN", "TCP", "Audio UDP", "Video UDP"}, 0
        ) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable onlineTable = new JTable(onlineModel);
        onlineTable.setRowHeight(28);
        onlineTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        onlineTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        tabs.addTab("Đang trực tuyến (0)", new JScrollPane(onlineTable));

        // Tab 3: Activity Log
        JTextArea logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        logArea.setBackground(Color.WHITE);
        logArea.setForeground(CustomComponents.TEXT_PRIMARY);
        tabs.addTab("Nhật ký", new JScrollPane(logArea));

        root.add(tabs, BorderLayout.CENTER);

        // Start / Stop button behavior
        toggleServerBtn.addActionListener(e -> {
            if (server.isRunning()) {
                webBridge.stop();
                server.stop();
                statusBadge.setText("● Đã dừng");
                statusBadge.setForeground(CustomComponents.DANGER_RED);
                toggleServerBtn.setText("Khởi động Server");
                toggleServerBtn.setColors(CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER);
            } else {
                try {
                    server.start();
                    try { webBridge.start(); } catch (IOException ignored) {}
                    statusBadge.setText("● Đang chạy");
                    statusBadge.setForeground(CustomComponents.CALL_GREEN);
                    toggleServerBtn.setText("Dừng Server");
                    toggleServerBtn.setColors(CustomComponents.DANGER_RED, CustomComponents.DANGER_RED_HOVER);
                } catch (IOException ex) {
                    JOptionPane.showMessageDialog(frame, "Không thể mở port " + port + ": " + ex.getMessage(),
                            "Lỗi", JOptionPane.ERROR_MESSAGE);
                }
            }
        });

        server.setEventListener(new CentralServer.ServerEventListener() {
            @Override
            public void onLog(String message) {
                SwingUtilities.invokeLater(() -> {
                    logArea.append("[" + LocalTime.now().format(TIME_FMT) + "] " + message + "\n");
                    logArea.setCaretPosition(logArea.getDocument().getLength());
                });
            }

            @Override
            public void onPeerListChanged(List<PeerInfo> peers) {
                SwingUtilities.invokeLater(() -> {
                    onlineModel.setRowCount(0);
                    for (PeerInfo p : peers) {
                        onlineModel.addRow(new Object[]{
                                p.getUserId(), p.getDisplayName(), p.getIpAddress(),
                                p.getTcpPort(), p.getAudioUdpPort(), p.getVideoUdpPort()
                        });
                    }
                    tabs.setTitleAt(1, "Đang trực tuyến (" + peers.size() + ")");
                    refreshAccountsTable.run();
                });
            }

            @Override
            public void onStatsChanged(int totalAccounts, int totalGroups) {
                SwingUtilities.invokeLater(() -> {
                    tabs.setTitleAt(0, "Quản lý tài khoản (" + totalAccounts + ")");
                    refreshAccountsTable.run();
                });
            }
        });

        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) {
                webBridge.stop();
                server.stop();
            }
        });

        frame.setContentPane(root);
        frame.setVisible(true);

        try {
            server.start();
            try {
                webBridge.start();
                logArea.append("[" + LocalTime.now().format(TIME_FMT) + "] Web iPhone/Android sẵn sàng tại: http://" + lanIp + ":" + webBridge.getWebPort() + "\n");
            } catch (IOException webEx) {
                logArea.append("[" + LocalTime.now().format(TIME_FMT) + "] Không mở được cổng Web 8080: " + webEx.getMessage() + "\n");
            }
            refreshAccountsTable.run();
            tabs.setTitleAt(0, "Quản lý tài khoản (" + server.getAccountCount() + ")");
        } catch (IOException ex) {
            statusBadge.setText("● Lỗi khởi động");
            statusBadge.setForeground(CustomComponents.DANGER_RED);
            toggleServerBtn.setText("Khởi động Server");
            toggleServerBtn.setColors(CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER);
            JOptionPane.showMessageDialog(frame, "Không thể mở port " + port + ": " + ex.getMessage(),
                    "Lỗi", JOptionPane.ERROR_MESSAGE);
        }
    }
}
