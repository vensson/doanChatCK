package doanchat.view;

import doanchat.model.AccountCredentials;
import doanchat.network.CentralServer;
import doanchat.network.NetworkUtils;
import doanchat.view.CustomComponents.IconType;
import doanchat.view.CustomComponents.RoundedButton;
import doanchat.view.CustomComponents.RoundedPanel;
import doanchat.view.CustomComponents.RoundedPasswordField;
import doanchat.view.CustomComponents.RoundedTextField;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Bright, spacious, non-clipping Login & Registration Frame (Client connects to ServerMain).
 */
public class AuthFrame extends JFrame {

    public interface AuthActionListener {
        void onLoginRequested(String userId, String password, String serverHost, int serverPort);
        void onRegisterRequested(String userId, String displayName, String password, String serverHost, int serverPort);
    }

    private AuthActionListener listener;

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel formCards = new JPanel(cardLayout);

    private RoundedButton loginTabBtn;
    private RoundedButton registerTabBtn;

    private RoundedTextField loginIdField;
    private RoundedPasswordField loginPassField;
    private RoundedButton loginSubmitBtn;

    private RoundedTextField regIdField;
    private JLabel regIdHintLabel;
    private RoundedTextField regDisplayNameField;
    private RoundedPasswordField regPassField;
    private RoundedPasswordField regConfirmPassField;
    private RoundedButton regSubmitBtn;

    private RoundedTextField serverIpField;
    private RoundedTextField serverPortField;
    private JLabel feedbackLabel;

    public AuthFrame() {
        super("Doanchat P2P — Đăng nhập & Đăng ký");
        initUI();
    }

    public void setAuthActionListener(AuthActionListener listener) {
        this.listener = listener;
    }

    private void initUI() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(500, 620));
        setSize(540, 690);
        setLocationRelativeTo(null);

        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(CustomComponents.BG_DARKEST);
        outer.setBorder(new EmptyBorder(20, 24, 20, 24));

        RoundedPanel card = new RoundedPanel(20, Color.WHITE, CustomComponents.BORDER_SUBTLE);
        card.setLayout(new BorderLayout(0, 16));
        card.setBorder(new EmptyBorder(24, 28, 24, 28));
        card.setPreferredSize(new Dimension(470, 610));

        // Top Brand Header with Logo Icon
        JPanel header = new JPanel();
        header.setLayout(new BoxLayout(header, BoxLayout.Y_AXIS));
        header.setOpaque(false);

        JPanel brandRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        brandRow.setOpaque(false);
        brandRow.setAlignmentX(LEFT_ALIGNMENT);

        JLabel logoIcon = new JLabel(CustomComponents.createVectorIcon(IconType.LOGO, CustomComponents.ACCENT_BLUE, 40));
        JPanel brandText = new JPanel(new GridLayout(2, 1, 0, 2));
        brandText.setOpaque(false);
        JLabel title = new JLabel("Doanchat P2P");
        title.setFont(new Font("Segoe UI", Font.BOLD, 22));
        title.setForeground(CustomComponents.ACCENT_BLUE);
        JLabel subtitle = new JLabel("Nhắn tin LAN trực tiếp • Gọi Video/Thoại • Gửi File");
        subtitle.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        subtitle.setForeground(CustomComponents.TEXT_MUTED);
        brandText.add(title);
        brandText.add(subtitle);
        brandRow.add(logoIcon);
        brandRow.add(brandText);

        JPanel tabBar = new JPanel(new GridLayout(1, 2, 10, 0));
        tabBar.setOpaque(false);
        tabBar.setBorder(new EmptyBorder(14, 0, 0, 0));
        tabBar.setAlignmentX(LEFT_ALIGNMENT);

        loginTabBtn = new RoundedButton("Đăng nhập", CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 10);
        registerTabBtn = new RoundedButton("Đăng ký tài khoản", CustomComponents.BG_INPUT, CustomComponents.BG_HOVER, CustomComponents.TEXT_MUTED, 10);
        loginTabBtn.addActionListener(e -> switchToLoginTab());
        registerTabBtn.addActionListener(e -> switchToRegisterTab());
        tabBar.add(loginTabBtn);
        tabBar.add(registerTabBtn);

        header.add(brandRow);
        header.add(tabBar);
        card.add(header, BorderLayout.NORTH);

        // Center form cards
        formCards.setOpaque(false);
        formCards.add(buildLoginCard(), "LOGIN");
        formCards.add(buildRegisterCard(), "REGISTER");
        card.add(formCards, BorderLayout.CENTER);

        // Bottom: Server connection bar + feedback label
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.setOpaque(false);

        RoundedPanel srvBox = new RoundedPanel(12, CustomComponents.BG_DARKEST, CustomComponents.BORDER_SUBTLE);
        srvBox.setLayout(new GridBagLayout());
        srvBox.setBorder(new EmptyBorder(10, 12, 10, 12));

        GridBagConstraints g = new GridBagConstraints();
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(2, 4, 2, 4);

        String lanIp = NetworkUtils.detectLanIpAddress();
        JLabel srvLbl = new JLabel("Kết nối tới Central Server (hãy chạy ServerMain.java trước):");
        srvLbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
        srvLbl.setForeground(CustomComponents.TEXT_PRIMARY);
        g.gridx = 0; g.gridy = 0; g.gridwidth = 2; g.weightx = 1.0;
        srvBox.add(srvLbl, g);

        serverIpField = new RoundedTextField("IP Server (VD: " + lanIp + ")");
        serverIpField.setText(lanIp);
        serverPortField = new RoundedTextField("Port");
        serverPortField.setText(String.valueOf(CentralServer.DEFAULT_PORT));

        g.gridwidth = 1; g.gridy = 1; g.gridx = 0; g.weightx = 0.72;
        srvBox.add(serverIpField, g);
        g.gridx = 1; g.weightx = 0.28;
        srvBox.add(serverPortField, g);

        feedbackLabel = new JLabel(" ");
        feedbackLabel.setFont(new Font("Segoe UI", Font.BOLD, 12));
        feedbackLabel.setForeground(CustomComponents.ACCENT_BLUE);
        feedbackLabel.setBorder(new EmptyBorder(8, 2, 0, 2));
        feedbackLabel.setAlignmentX(LEFT_ALIGNMENT);

        bottom.add(srvBox);
        bottom.add(feedbackLabel);
        card.add(bottom, BorderLayout.SOUTH);

        GridBagConstraints rootGbc = new GridBagConstraints();
        rootGbc.fill = GridBagConstraints.BOTH;
        rootGbc.weightx = 1.0;
        rootGbc.weighty = 1.0;
        outer.add(card, rootGbc);

        JScrollPane scrollWrap = new JScrollPane(outer);
        scrollWrap.setBorder(null);
        scrollWrap.getVerticalScrollBar().setUnitIncrement(14);
        setContentPane(scrollWrap);
    }

    private JPanel buildLoginCard() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0; g.weightx = 1.0; g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(4, 0, 4, 0);

        loginIdField = new RoundedTextField("Nhập User ID (VD: @userA)");
        loginPassField = new RoundedPasswordField("Nhập mật khẩu");

        g.gridy = 0; p.add(makeFieldLabel("User ID (@username)"), g);
        g.gridy = 1; g.ipady = 4; p.add(loginIdField, g);
        g.gridy = 2; g.ipady = 0; g.insets = new Insets(12, 0, 4, 0); p.add(makeFieldLabel("Mật khẩu"), g);
        g.gridy = 3; g.ipady = 4; g.insets = new Insets(4, 0, 4, 0); p.add(loginPassField, g);

        loginSubmitBtn = new RoundedButton("Đăng nhập ngay",
                CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER, Color.WHITE, 12);
        loginSubmitBtn.setFont(new Font("Segoe UI", Font.BOLD, 14));
        loginSubmitBtn.addActionListener(e -> submitLogin());
        loginPassField.addActionListener(e -> submitLogin());

        g.gridy = 4; g.ipady = 10; g.insets = new Insets(18, 0, 4, 0);
        p.add(loginSubmitBtn, g);

        // Push up cleanly
        g.gridy = 5; g.weighty = 1.0; p.add(Box.createGlue(), g);
        return p;
    }

    private JPanel buildRegisterCard() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0; g.weightx = 1.0; g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(3, 0, 3, 0);

        regIdField = new RoundedTextField("Bắt đầu bằng @ (VD: @userA)");
        regIdHintLabel = new JLabel("Định dạng: @username (3-24 ký tự chữ, số, _, không dấu)");
        regIdHintLabel.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        regIdHintLabel.setForeground(CustomComponents.TEXT_MUTED);

        regIdField.getDocument().addDocumentListener(new DocumentListener() {
            private void validateLive() {
                String t = regIdField.getText().trim();
                if (t.isEmpty()) {
                    regIdHintLabel.setText("Định dạng: @username (3-24 ký tự không dấu)");
                    regIdHintLabel.setForeground(CustomComponents.TEXT_MUTED);
                } else if (AccountCredentials.isValidUserId(t)) {
                    regIdHintLabel.setText("✓ User ID hợp lệ");
                    regIdHintLabel.setForeground(CustomComponents.CALL_GREEN);
                } else {
                    regIdHintLabel.setText("✗ Phải bắt đầu bằng @ và chỉ gồm chữ, số, _");
                    regIdHintLabel.setForeground(CustomComponents.DANGER_RED);
                }
            }
            @Override public void insertUpdate(DocumentEvent e) { validateLive(); }
            @Override public void removeUpdate(DocumentEvent e) { validateLive(); }
            @Override public void changedUpdate(DocumentEvent e) { validateLive(); }
        });

        regDisplayNameField = new RoundedTextField("Tên hiển thị (VD: Nguyễn Văn A)");
        regPassField = new RoundedPasswordField("Mật khẩu (>= 4 ký tự)");
        regConfirmPassField = new RoundedPasswordField("Nhập lại mật khẩu");

        g.gridy = 0; p.add(makeFieldLabel("User ID độc nhất (@username)"), g);
        g.gridy = 1; g.ipady = 2; p.add(regIdField, g);
        g.gridy = 2; g.ipady = 0; p.add(regIdHintLabel, g);

        g.gridy = 3; g.insets = new Insets(8, 0, 3, 0); p.add(makeFieldLabel("Tên hiển thị (Hỗ trợ tiếng Việt)"), g);
        g.gridy = 4; g.ipady = 2; g.insets = new Insets(2, 0, 3, 0); p.add(regDisplayNameField, g);

        g.gridy = 5; g.ipady = 0; g.insets = new Insets(8, 0, 3, 0); p.add(makeFieldLabel("Mật khẩu & Xác nhận mật khẩu"), g);
        JPanel passRow = new JPanel(new GridLayout(1, 2, 8, 0));
        passRow.setOpaque(false);
        passRow.add(regPassField);
        passRow.add(regConfirmPassField);
        g.gridy = 6; g.ipady = 2; g.insets = new Insets(2, 0, 3, 0); p.add(passRow, g);

        regSubmitBtn = new RoundedButton("Tạo tài khoản mới",
                CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER, Color.WHITE, 12);
        regSubmitBtn.setFont(new Font("Segoe UI", Font.BOLD, 14));
        regSubmitBtn.addActionListener(e -> submitRegister());

        g.gridy = 7; g.ipady = 8; g.insets = new Insets(14, 0, 4, 0);
        p.add(regSubmitBtn, g);
        g.gridy = 8; g.weighty = 1.0; p.add(Box.createGlue(), g);
        return p;
    }

    private void submitLogin() {
        if (listener == null) return;
        String uid = AccountCredentials.normalizeUserId(loginIdField.getText().trim());
        String pass = new String(loginPassField.getPassword());
        if (!AccountCredentials.isValidUserId(uid)) {
            showFeedback("User ID không hợp lệ (VD: @userA).", true);
            return;
        }
        if (pass.isEmpty()) {
            showFeedback("Vui lòng nhập mật khẩu.", true);
            return;
        }
        listener.onLoginRequested(uid, pass, serverIpField.getText().trim(), parsePort());
    }

    private void submitRegister() {
        if (listener == null) return;
        String uid = regIdField.getText().trim();
        String name = regDisplayNameField.getText().trim();
        String pass = new String(regPassField.getPassword());
        String confirm = new String(regConfirmPassField.getPassword());

        if (!AccountCredentials.isValidUserId(uid)) {
            showFeedback("User ID phải bắt đầu bằng @ (3-24 ký tự chữ, số, _).", true);
            return;
        }
        if (name.isEmpty()) {
            showFeedback("Vui lòng nhập tên hiển thị.", true);
            return;
        }
        if (pass.length() < 4) {
            showFeedback("Mật khẩu phải có ít nhất 4 ký tự.", true);
            return;
        }
        if (!pass.equals(confirm)) {
            showFeedback("Mật khẩu xác nhận không khớp.", true);
            return;
        }
        listener.onRegisterRequested(uid, name, pass, serverIpField.getText().trim(), parsePort());
    }

    public void switchToLoginTab() {
        cardLayout.show(formCards, "LOGIN");
        loginTabBtn.setColors(CustomComponents.ACCENT_BLUE, CustomComponents.ACCENT_BLUE_HOVER);
        loginTabBtn.setForeground(Color.WHITE);
        registerTabBtn.setColors(CustomComponents.BG_INPUT, CustomComponents.BG_HOVER);
        registerTabBtn.setForeground(CustomComponents.TEXT_MUTED);
        showFeedback(" ", false);
    }

    public void switchToRegisterTab() {
        cardLayout.show(formCards, "REGISTER");
        registerTabBtn.setColors(CustomComponents.CALL_GREEN, CustomComponents.CALL_GREEN_HOVER);
        registerTabBtn.setForeground(Color.WHITE);
        loginTabBtn.setColors(CustomComponents.BG_INPUT, CustomComponents.BG_HOVER);
        loginTabBtn.setForeground(CustomComponents.TEXT_MUTED);
        showFeedback(" ", false);
    }

    public void prefillLoginId(String userId) {
        loginIdField.setText(userId);
        loginPassField.setText("");
        loginPassField.requestFocusInWindow();
    }

    public void showFeedback(String message, boolean isError) {
        feedbackLabel.setText(message);
        feedbackLabel.setForeground(isError ? CustomComponents.DANGER_RED : CustomComponents.CALL_GREEN);
    }

    public void setBusy(boolean busy) {
        loginSubmitBtn.setEnabled(!busy);
        regSubmitBtn.setEnabled(!busy);
    }

    private int parsePort() {
        try {
            int p = Integer.parseInt(serverPortField.getText().trim());
            return (p >= 1 && p <= 65535) ? p : CentralServer.DEFAULT_PORT;
        } catch (NumberFormatException ex) {
            return CentralServer.DEFAULT_PORT;
        }
    }

    private JLabel makeFieldLabel(String text) {
        JLabel l = new JLabel(text);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        l.setForeground(CustomComponents.TEXT_PRIMARY);
        return l;
    }
}
