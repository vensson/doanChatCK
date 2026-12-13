package doanchat;

import doanchat.model.PeerInfo;
import doanchat.network.CentralServer;
import doanchat.network.NetworkUtils;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;

/**
 * Dedicated Standalone Server Launcher (Run this file FIRST, then run Doanchat.java for each Client).
 */
public class ServerMain {

    private static final Color BG_LIGHT = new Color(245, 248, 253);
    private static final Color CARD_WHITE = Color.WHITE;
    private static final Color BORDER_SOFT = new Color(220, 228, 240);
    private static final Color PRIMARY_BLUE = new Color(0, 104, 255);
    private static final Color ONLINE_GREEN = new Color(22, 163, 74);
    private static final Color TEXT_DARK = new Color(15, 23, 42);
    private static final Color TEXT_MUTED = new Color(100, 116, 139);

    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
        }

        int port = CentralServer.DEFAULT_PORT;
        if (args != null && args.length > 0) {
            try {
                port = Integer.parseInt(args[0]);
            } catch (NumberFormatException ignored) {
            }
        }
        int finalPort = port;
        SwingUtilities.invokeLater(() -> launchServerMonitor(finalPort));
    }

    public static void launchServerMonitor(int port) {
        CentralServer server = new CentralServer(port);
        String lanIp = NetworkUtils.detectLanIpAddress();

        JFrame frame = new JFrame("Doanchat Central Server — " + lanIp + ":" + port);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setSize(820, 560);
        frame.setMinimumSize(new Dimension(700, 480));
        frame.setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(BG_LIGHT);
        root.setBorder(new EmptyBorder(16, 20, 16, 20));

        // Top Header Card
        JPanel headerCard = new JPanel(new BorderLayout(12, 6));
        headerCard.setBackground(CARD_WHITE);
        headerCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(BORDER_SOFT),
                new EmptyBorder(14, 18, 14, 18)
        ));

        JPanel titleCol = new JPanel(new GridLayout(2, 1, 0, 3));
        titleCol.setOpaque(false);
        JLabel title = new JLabel("DOANCHAT CENTRAL REGISTRY SERVER");
        title.setFont(new Font("Segoe UI", Font.BOLD, 18));
        title.setForeground(PRIMARY_BLUE);

        JLabel subtitle = new JLabel("Mở cửa sổ này trước, sau đó chạy Doanchat.java để mở nhiều Client kết nối tới IP bên phải");
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        subtitle.setForeground(TEXT_MUTED);
        titleCol.add(title);
        titleCol.add(subtitle);

        JPanel endpointBox = new JPanel(new GridLayout(2, 1, 0, 2));
        endpointBox.setOpaque(false);
        JLabel ipLbl = new JLabel("IP LAN: " + lanIp + "  |  Port: " + port);
        ipLbl.setFont(new Font("Segoe UI", Font.BOLD, 14));
        ipLbl.setForeground(ONLINE_GREEN);
        JLabel statsLbl = new JLabel("Tài khoản: " + server.getAccountCount() + "  •  Nhóm: " + server.getGroupCount() + "  •  Online: 0");
        statsLbl.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        statsLbl.setForeground(TEXT_DARK);
        endpointBox.add(ipLbl);
        endpointBox.add(statsLbl);

        headerCard.add(titleCol, BorderLayout.CENTER);
        headerCard.add(endpointBox, BorderLayout.EAST);
        root.add(headerCard, BorderLayout.NORTH);

        // Center: Online Peers Table + Activity Log
        DefaultTableModel tableModel = new DefaultTableModel(
                new Object[]{"User ID", "Tên hiển thị", "IP LAN", "TCP Port", "Audio UDP", "Video UDP"}, 0
        ) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable peerTable = new JTable(tableModel);
        peerTable.setRowHeight(28);
        peerTable.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        peerTable.getTableHeader().setFont(new Font("Segoe UI", Font.BOLD, 12));
        peerTable.setGridColor(BORDER_SOFT);

        JScrollPane tableScroll = new JScrollPane(peerTable);
        tableScroll.setPreferredSize(new Dimension(760, 210));
        tableScroll.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(BORDER_SOFT), "Danh sách Client đang Online"));

        JTextArea logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font("Consolas", Font.PLAIN, 12));
        logArea.setBackground(CARD_WHITE);
        logArea.setForeground(TEXT_DARK);
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder(
                BorderFactory.createLineBorder(BORDER_SOFT), "Nhật ký hoạt động Server"));

        JPanel center = new JPanel(new BorderLayout(0, 12));
        center.setOpaque(false);
        center.add(tableScroll, BorderLayout.NORTH);
        center.add(logScroll, BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        // Footer hint
        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        footer.setOpaque(false);
        JLabel hint = new JLabel("Dữ liệu lưu tại: D:\\laptrinhmang\\Doanchat\\data\\accounts.dat và social.dat");
        hint.setFont(new Font("Segoe UI", Font.ITALIC, 11));
        hint.setForeground(TEXT_MUTED);
        footer.add(hint);
        root.add(footer, BorderLayout.SOUTH);

        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("HH:mm:ss");
        server.setEventListener(new CentralServer.ServerEventListener() {
            private int accCount = server.getAccountCount();
            private int grpCount = server.getGroupCount();
            private int onlineCount = 0;

            private void refreshStats() {
                statsLbl.setText("Tài khoản: " + accCount + "  •  Nhóm: " + grpCount + "  •  Online: " + onlineCount);
            }

            @Override
            public void onLog(String message) {
                SwingUtilities.invokeLater(() -> {
                    logArea.append("[" + LocalTime.now().format(fmt) + "] " + message + "\n");
                    logArea.setCaretPosition(logArea.getDocument().getLength());
                });
            }

            @Override
            public void onPeerListChanged(List<PeerInfo> peers) {
                SwingUtilities.invokeLater(() -> {
                    onlineCount = peers.size();
                    tableModel.setRowCount(0);
                    for (PeerInfo p : peers) {
                        tableModel.addRow(new Object[]{
                                p.getUserId(), p.getDisplayName(), p.getIpAddress(),
                                p.getTcpPort(), p.getAudioUdpPort(), p.getVideoUdpPort()
                        });
                    }
                    refreshStats();
                });
            }

            @Override
            public void onStatsChanged(int totalAccounts, int totalGroups) {
                SwingUtilities.invokeLater(() -> {
                    accCount = totalAccounts;
                    grpCount = totalGroups;
                    refreshStats();
                });
            }
        });

        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { server.stop(); }
        });

        frame.setContentPane(root);
        frame.setVisible(true);

        try {
            server.start();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame,
                    "Không thể khởi động Server tại port " + port + ":\n" + ex.getMessage()
                    + "\n(Có thể một Server khác đang chạy trên port này.)",
                    "Lỗi khởi động Server", JOptionPane.ERROR_MESSAGE);
            frame.dispose();
        }
    }
}

