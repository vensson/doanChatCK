package doanchat.controller;

import doanchat.model.CallType;
import doanchat.model.ChatMessage;
import doanchat.model.User;
import doanchat.network.NetworkUtils;
import doanchat.network.P2PMessageListener;
import doanchat.network.RegistryClient;
import doanchat.network.VideoCallManager;
import doanchat.network.VoiceCallManager;
import doanchat.view.AuthFrame;
import java.net.ConnectException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.swing.SwingUtilities;

/**
 * MVC Controller for Client Authentication (connects to standalone ServerMain).
 */
public class AuthController implements AuthFrame.AuthActionListener {

    private final AuthFrame authFrame;
    private final ExecutorService authExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "AuthController-Worker");
        t.setDaemon(true);
        return t;
    });

    public AuthController() {
        this.authFrame = new AuthFrame();
        this.authFrame.setAuthActionListener(this);
    }

    public void show() {
        SwingUtilities.invokeLater(() -> authFrame.setVisible(true));
    }

    @Override
    public void onRegisterRequested(String userId, String displayName, String password,
                                    String serverHost, int serverPort) {
        authFrame.setBusy(true);
        authFrame.showFeedback("Đang đăng ký tài khoản " + userId + "...", false);

        authExecutor.submit(() -> {
            try {
                String host = (serverHost == null || serverHost.isBlank()) ? "127.0.0.1" : serverHost;
                String passHash = NetworkUtils.sha256Hex(password);
                RegistryClient.registerAccount(host, serverPort, userId, displayName, passHash);

                SwingUtilities.invokeLater(() -> {
                    authFrame.setBusy(false);
                    authFrame.switchToLoginTab();
                    authFrame.prefillLoginId(userId);
                    authFrame.showFeedback("Đăng ký thành công! Nhập mật khẩu để đăng nhập.", false);
                });
            } catch (Exception ex) {
                String msg = (ex instanceof ConnectException)
                        ? "Không kết nối được tới Server! Hãy chạy file ServerMain.java trước."
                        : ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    authFrame.setBusy(false);
                    authFrame.showFeedback("Lỗi: " + msg, true);
                });
            }
        });
    }

    @Override
    public void onLoginRequested(String userId, String password, String serverHost, int serverPort) {
        authFrame.setBusy(true);
        authFrame.showFeedback("Đang đăng nhập & khởi tạo cổng P2P...", false);

        authExecutor.submit(() -> {
            VoiceCallManager voiceManager = null;
            VideoCallManager videoManager = null;
            P2PMessageListener p2pListener = null;
            RegistryClient registryClient = null;
            try {
                String host = (serverHost == null || serverHost.isBlank()) ? "127.0.0.1" : serverHost;
                String localLanIp = NetworkUtils.detectLanIpAddress();
                String passHash = NetworkUtils.sha256Hex(password);

                voiceManager = new VoiceCallManager(0);
                int audioUdpPort = voiceManager.getLocalUdpPort();

                final MainChatController[] controllerRef = new MainChatController[1];
                p2pListener = new P2PMessageListener(userId, 0, new P2PMessageListener.P2PEventListener() {
                    @Override public void onDirectMessageReceived(ChatMessage m) {
                        if (controllerRef[0] != null) controllerRef[0].onDirectMessageReceived(m);
                    }
                    @Override public void onGroupMessageReceived(String gid, ChatMessage m) {
                        if (controllerRef[0] != null) controllerRef[0].onGroupMessageReceived(gid, m);
                    }
                    @Override public void onMessageRecalled(String msgId, String senderId, String gid) {
                        if (controllerRef[0] != null) controllerRef[0].onMessageRecalled(msgId, senderId, gid);
                    }
                    @Override public void onFileReceiveStarted(String tid, String sender, String fname, long total) {
                        if (controllerRef[0] != null) controllerRef[0].onFileReceiveStarted(tid, sender, fname, total);
                    }
                    @Override public void onFileReceiveProgress(String tid, long rec, long total) {
                        if (controllerRef[0] != null) controllerRef[0].onFileReceiveProgress(tid, rec, total);
                    }
                    @Override public void onFileReceiveCompleted(String tid, String gid, ChatMessage fm) {
                        if (controllerRef[0] != null) controllerRef[0].onFileReceiveCompleted(tid, gid, fm);
                    }
                    @Override public void onFileReceiveFailed(String tid, String reason) {
                        if (controllerRef[0] != null) controllerRef[0].onFileReceiveFailed(tid, reason);
                    }
                    @Override public void onIncomingCall(String cid, String cname, String ip, int cTcp, int aUdp, int vUdp, CallType t) {
                        if (controllerRef[0] != null) controllerRef[0].onIncomingCall(cid, cname, ip, cTcp, aUdp, vUdp, t);
                    }
                    @Override public void onCallAccepted(String cid, String cname, String ip, int aUdp, int vUdp, CallType t) {
                        if (controllerRef[0] != null) controllerRef[0].onCallAccepted(cid, cname, ip, aUdp, vUdp, t);
                    }
                    @Override public void onCallRejected(String cid, String reason) {
                        if (controllerRef[0] != null) controllerRef[0].onCallRejected(cid, reason);
                    }
                    @Override public void onCallEnded(String pid) {
                        if (controllerRef[0] != null) controllerRef[0].onCallEnded(pid);
                    }
                });
                int tcpPort = p2pListener.start();
                videoManager = new VideoCallManager(0, userId, userId);
                int videoUdpPort = videoManager.getLocalUdpPort();

                registryClient = new RegistryClient(host, serverPort);
                User loggedInUser = registryClient.login(userId, passHash, localLanIp, tcpPort, audioUdpPort, videoUdpPort);

                videoManager.updateIdentity(loggedInUser.getDisplayName(), loggedInUser.getUserId());

                final VoiceCallManager finalVoice = voiceManager;
                final VideoCallManager finalVideo = videoManager;
                final P2PMessageListener finalListener = p2pListener;
                final RegistryClient finalRegistry = registryClient;

                SwingUtilities.invokeLater(() -> {
                    authFrame.setBusy(false);
                    authFrame.setVisible(false);
                    MainChatController mainController = new MainChatController(
                            loggedInUser,
                            finalRegistry,
                            finalListener,
                            finalVoice,
                            finalVideo,
                            () -> {
                                authFrame.showFeedback("Đã đăng xuất thành công.", false);
                                authFrame.setVisible(true);
                            }
                    );
                    controllerRef[0] = mainController;
                    mainController.show();
                });
            } catch (Exception ex) {
                if (registryClient != null) registryClient.logout();
                if (p2pListener != null) p2pListener.stop();
                if (voiceManager != null) voiceManager.shutdown();
                if (videoManager != null) videoManager.shutdown();
                String msg = (ex instanceof ConnectException)
                        ? "Không kết nối được tới Server! Hãy chạy file ServerMain.java trước."
                        : ex.getMessage();
                SwingUtilities.invokeLater(() -> {
                    authFrame.setBusy(false);
                    authFrame.showFeedback("Lỗi: " + msg, true);
                });
            }
        });
    }
}
