package doanchat.controller;

import doanchat.model.CallSession;
import doanchat.model.CallState;
import doanchat.model.CallType;
import doanchat.model.PeerInfo;
import doanchat.model.User;
import doanchat.network.P2PMessageSender;
import doanchat.network.VideoCallManager;
import doanchat.network.VoiceCallManager;
import doanchat.view.CallWindow;
import doanchat.view.IncomingCallDialog;
import doanchat.view.MainChatFrame;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.function.BiConsumer;
import java.util.function.Function;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/**
 * MVC Controller for P2P Voice & Video Calls.
 * Starts local video preview immediately when calling, displays both prominent IncomingCallDialog
 * and inline incoming call banner so Accept/Reject buttons are always visible.
 */
public class CallController implements CallWindow.CallControlListener {

    private final User localUser;
    private final MainChatFrame mainFrame;
    private final P2PMessageSender sender;
    private final VoiceCallManager voiceManager;
    private final VideoCallManager videoManager;
    private final ExecutorService networkExecutor;
    private final Function<String, PeerInfo> peerLookup;
    private final BiConsumer<String, String> systemNoticeCallback;

    private CallSession activeSession;
    private CallWindow callWindow;
    private IncomingCallDialog incomingDialog;
    private Timer durationTimer;

    public CallController(User localUser,
                          MainChatFrame mainFrame,
                          P2PMessageSender sender,
                          VoiceCallManager voiceManager,
                          VideoCallManager videoManager,
                          ExecutorService networkExecutor,
                          Function<String, PeerInfo> peerLookup,
                          BiConsumer<String, String> systemNoticeCallback) {
        this.localUser = localUser;
        this.mainFrame = mainFrame;
        this.sender = sender;
        this.voiceManager = voiceManager;
        this.videoManager = videoManager;
        this.networkExecutor = networkExecutor;
        this.peerLookup = peerLookup;
        this.systemNoticeCallback = systemNoticeCallback;

        this.voiceManager.setStatusListener(warn -> SwingUtilities.invokeLater(() -> {
            if (activeSession != null) {
                systemNoticeCallback.accept(activeSession.getRemotePeer().getUserId(), warn);
            }
        }));

        this.videoManager.setFrameListener(new VideoCallManager.VideoFrameListener() {
            @Override
            public void onLocalFrame(BufferedImage frame) {
                CallWindow w = callWindow;
                if (w != null) w.updateLocalFrame(frame);
            }

            @Override
            public void onRemoteFrame(BufferedImage frame) {
                CallWindow w = callWindow;
                if (w != null) w.updateRemoteFrame(frame);
            }
        });
    }

    public boolean isBusy() {
        return activeSession != null && activeSession.getState() != CallState.IDLE && activeSession.getState() != CallState.ENDED;
    }

    public void startOutgoingCall(PeerInfo target, CallType callType) {
        if (target == null || !target.isOnline()) {
            JOptionPane.showMessageDialog(mainFrame, "Người dùng hiện đang Offline.", "Không thể gọi", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (isBusy()) {
            JOptionPane.showMessageDialog(mainFrame, "Bạn đang trong một cuộc gọi khác.", "Đang bận", JOptionPane.WARNING_MESSAGE);
            return;
        }

        activeSession = new CallSession(target, callType, CallState.CALLING);
        openCallWindow(target.getDisplayName(), target.getUserId(), callType, "Đang đổ chuông...");
        if (callType == CallType.VIDEO) {
            videoManager.startLocalPreview();
        }
        systemNoticeCallback.accept(target.getUserId(), "Đang " + callType.getDisplayName().toLowerCase() + " tới " + target.getDisplayName() + "...");

        networkExecutor.submit(() -> {
            try {
                sender.sendCallRequest(
                        target,
                        localUser.getUserId(),
                        localUser.getDisplayName(),
                        localUser.getIpAddress(),
                        localUser.getTcpPort(),
                        voiceManager.getLocalUdpPort(),
                        videoManager.getLocalUdpPort(),
                        callType
                );
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    systemNoticeCallback.accept(target.getUserId(), "Không thể kết nối cuộc gọi: " + ex.getMessage());
                    cleanupSession();
                });
            }
        });
    }

    public void handleIncomingCall(String callerId, String callerDisplayName, String callerIp,
                                   int callerTcpPort, int audioUdpPort, int videoUdpPort, CallType callType) {
        SwingUtilities.invokeLater(() -> {
            PeerInfo cached = peerLookup.apply(callerId);
            int resolvedTcp = callerTcpPort > 0 ? callerTcpPort : (cached != null ? cached.getTcpPort() : 0);
            PeerInfo callerPeer = new PeerInfo(callerId, callerDisplayName, callerIp, resolvedTcp, audioUdpPort, videoUdpPort, true);

            if (isBusy()) {
                networkExecutor.submit(() -> {
                    try {
                        sender.sendCallReject(callerPeer, localUser.getUserId(), "Đang bận cuộc gọi khác");
                    } catch (IOException ignored) {}
                });
                return;
            }

            activeSession = new CallSession(callerPeer, callType, CallState.RINGING);
            activeSession.setRemoteIp(callerIp);
            activeSession.setRemoteAudioUdpPort(audioUdpPort);
            activeSession.setRemoteVideoUdpPort(videoUdpPort);

            systemNoticeCallback.accept(callerId, callType.getDisplayName() + " đến từ " + callerDisplayName + "...");
            mainFrame.showIncomingCallBanner(callerDisplayName, callType);

            closeIncomingDialog();
            incomingDialog = new IncomingCallDialog(
                    mainFrame,
                    callerDisplayName,
                    callerId,
                    callerIp,
                    callType,
                    this::acceptIncomingCall,
                    this::rejectIncomingCall
            );
            incomingDialog.setVisible(true);
            incomingDialog.toFront();
            incomingDialog.requestFocus();
        });
    }

    public void acceptIncomingCall() {
        if (activeSession == null || activeSession.getState() != CallState.RINGING) return;
        closeIncomingDialog();
        mainFrame.hideIncomingCallBanner();

        CallSession session = activeSession;
        PeerInfo caller = session.getRemotePeer();
        openCallWindow(caller.getDisplayName(), caller.getUserId(), session.getCallType(), "Đang kết nối P2P UDP...");
        startMediaStreams(session);
        session.markConnectedNow();
        if (callWindow != null) callWindow.setCallStatus("Đang đàm thoại P2P UDP");
        startDurationTimer();
        systemNoticeCallback.accept(caller.getUserId(), "Đã chấp nhận " + session.getCallType().getDisplayName() + " với " + caller.getDisplayName() + ".");

        networkExecutor.submit(() -> {
            try {
                sender.sendCallAccept(
                        caller,
                        localUser.getUserId(),
                        localUser.getDisplayName(),
                        localUser.getIpAddress(),
                        voiceManager.getLocalUdpPort(),
                        videoManager.getLocalUdpPort(),
                        session.getCallType()
                );
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    systemNoticeCallback.accept(caller.getUserId(), "Lỗi phản hồi chấp nhận cuộc gọi: " + ex.getMessage());
                    cleanupSession();
                });
            }
        });
    }

    public void rejectIncomingCall() {
        CallSession session = activeSession;
        cleanupSession();
        if (session != null) {
            PeerInfo caller = session.getRemotePeer();
            systemNoticeCallback.accept(caller.getUserId(), "Bạn đã từ chối cuộc gọi từ " + caller.getDisplayName() + ".");
            networkExecutor.submit(() -> {
                try {
                    sender.sendCallReject(caller, localUser.getUserId(), "Người nhận đã từ chối");
                } catch (IOException ignored) {}
            });
        }
    }

    public void handleCallAccepted(String calleeId, String calleeDisplayName, String calleeIp,
                                   int audioUdpPort, int videoUdpPort, CallType callType) {
        SwingUtilities.invokeLater(() -> {
            if (activeSession == null || activeSession.getState() != CallState.CALLING
                    || !activeSession.getRemotePeer().getUserId().equalsIgnoreCase(calleeId)) {
                return;
            }
            activeSession.setRemoteIp(calleeIp);
            activeSession.setRemoteAudioUdpPort(audioUdpPort);
            activeSession.setRemoteVideoUdpPort(videoUdpPort);
            startMediaStreams(activeSession);
            activeSession.markConnectedNow();
            if (callWindow != null) {
                callWindow.setCallStatus("Đang đàm thoại P2P UDP");
            }
            startDurationTimer();
            systemNoticeCallback.accept(calleeId, calleeDisplayName + " đã chấp nhận " + callType.getDisplayName() + ".");
        });
    }

    public void handleCallRejected(String calleeId, String reason) {
        SwingUtilities.invokeLater(() -> {
            if (activeSession != null && activeSession.getRemotePeer().getUserId().equalsIgnoreCase(calleeId)) {
                systemNoticeCallback.accept(calleeId, "Cuộc gọi bị từ chối (" + reason + ").");
                cleanupSession();
            }
        });
    }

    public void handleCallEnded(String peerId) {
        SwingUtilities.invokeLater(() -> {
            if (activeSession != null && activeSession.getRemotePeer().getUserId().equalsIgnoreCase(peerId)) {
                systemNoticeCallback.accept(peerId, activeSession.getRemotePeer().getDisplayName() + " đã kết thúc cuộc gọi.");
                cleanupSession();
            }
        });
    }

    private void startMediaStreams(CallSession session) {
        String targetIp = session.getRemoteIp();
        int audioPort = session.getRemoteAudioUdpPort();
        int videoPort = session.getRemoteVideoUdpPort();
        CallType type = session.getCallType();
        String remoteId = session.getRemotePeer().getUserId();

        networkExecutor.submit(() -> {
            // 1. Start UDP Video stream FIRST (independent of audio hardware)
            if (type == CallType.VIDEO) {
                try {
                    videoManager.startVideoCall(targetIp, videoPort);
                } catch (Exception ex) {
                    SwingUtilities.invokeLater(() ->
                            systemNoticeCallback.accept(remoteId, "Lỗi mở luồng Video UDP: " + ex.getMessage()));
                }
            }
            // 2. Start UDP Audio stream in its own isolated try/catch so audio hardware never kills video
            try {
                voiceManager.startCall(targetIp, audioPort);
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() ->
                        systemNoticeCallback.accept(remoteId, "Cảnh báo âm thanh UDP: " + ex.getMessage()));
            }
        });
    }

    private void openCallWindow(String displayName, String userId, CallType type, String statusText) {
        if (callWindow != null) callWindow.dispose();
        callWindow = new CallWindow(displayName, userId, type, this);
        callWindow.setCallStatus(statusText);
        callWindow.setVisible(true);
    }

    private void startDurationTimer() {
        stopDurationTimer();
        durationTimer = new Timer(1000, e -> {
            if (activeSession != null && callWindow != null) {
                long sec = Math.max(0, (System.currentTimeMillis() - activeSession.getStartTimeMillis()) / 1000L);
                callWindow.setDurationText(String.format("%02d:%02d", sec / 60, sec % 60));
            }
        });
        durationTimer.start();
    }

    private void stopDurationTimer() {
        if (durationTimer != null) {
            durationTimer.stop();
            durationTimer = null;
        }
    }

    private void closeIncomingDialog() {
        if (incomingDialog != null) {
            incomingDialog.closeDialog();
            incomingDialog = null;
        }
    }

    @Override
    public void onToggleMic() {
        if (activeSession == null) return;
        boolean next = !activeSession.isMicMuted();
        activeSession.setMicMuted(next);
        voiceManager.setMuted(next);
        if (callWindow != null) callWindow.setMicMuted(next);
    }

    @Override
    public void onToggleCamera() {
        if (activeSession == null || activeSession.getCallType() != CallType.VIDEO) return;
        boolean next = !activeSession.isCameraEnabled();
        activeSession.setCameraEnabled(next);
        videoManager.setCameraEnabled(next);
        if (callWindow != null) callWindow.setCameraEnabled(next);
    }

    @Override
    public void onToggleVideoSource() {
        if (activeSession == null || activeSession.getCallType() != CallType.VIDEO) return;
        boolean toScreen = videoManager.getSourceMode() == VideoCallManager.VideoSourceMode.DEVICE_WEBCAM;
        videoManager.setSourceMode(toScreen
                ? VideoCallManager.VideoSourceMode.SCREEN_SHARE
                : VideoCallManager.VideoSourceMode.DEVICE_WEBCAM);
        if (callWindow != null) {
            callWindow.setScreenShareActive(toScreen);
        }
    }

    @Override
    public void onEndCall() {
        endActiveCall();
    }

    public void endActiveCall() {
        CallSession session = activeSession;
        cleanupSession();
        if (session != null) {
            PeerInfo remote = session.getRemotePeer();
            systemNoticeCallback.accept(remote.getUserId(), "Đã kết thúc cuộc gọi.");
            networkExecutor.submit(() -> {
                try {
                    sender.sendCallEnd(remote, localUser.getUserId());
                } catch (IOException ignored) {}
            });
        }
    }

    private void cleanupSession() {
        closeIncomingDialog();
        mainFrame.hideIncomingCallBanner();
        stopDurationTimer();
        voiceManager.stopCall();
        videoManager.stopVideoCall();
        if (callWindow != null) {
            callWindow.dispose();
            callWindow = null;
        }
        activeSession = null;
    }

    public void shutdown() {
        endActiveCall();
        voiceManager.shutdown();
        videoManager.shutdown();
    }
}
