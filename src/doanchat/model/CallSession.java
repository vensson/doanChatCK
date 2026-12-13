package doanchat.model;

import java.util.UUID;

/**
 * Holds the runtime state of an active or pending P2P Voice/Video call session.
 */
public class CallSession {
    private final String callId;
    private final PeerInfo remotePeer;
    private final CallType callType;
    private CallState state;
    private long startTimeMillis;
    private boolean micMuted;
    private boolean cameraEnabled;
    private String remoteIp;
    private int remoteAudioUdpPort;
    private int remoteVideoUdpPort;

    public CallSession(PeerInfo remotePeer, CallType callType, CallState initialState) {
        this.callId = UUID.randomUUID().toString();
        this.remotePeer = remotePeer;
        this.callType = callType;
        this.state = initialState;
        this.micMuted = false;
        this.cameraEnabled = (callType == CallType.VIDEO);
        this.remoteIp = remotePeer.getIpAddress();
        this.remoteAudioUdpPort = remotePeer.getAudioUdpPort();
        this.remoteVideoUdpPort = remotePeer.getVideoUdpPort();
    }

    public String getCallId() {
        return callId;
    }

    public PeerInfo getRemotePeer() {
        return remotePeer;
    }

    public CallType getCallType() {
        return callType;
    }

    public CallState getState() {
        return state;
    }

    public void setState(CallState state) {
        this.state = state;
    }

    public long getStartTimeMillis() {
        return startTimeMillis;
    }

    public void markConnectedNow() {
        this.startTimeMillis = System.currentTimeMillis();
        this.state = CallState.IN_CALL;
    }

    public boolean isMicMuted() {
        return micMuted;
    }

    public void setMicMuted(boolean micMuted) {
        this.micMuted = micMuted;
    }

    public boolean isCameraEnabled() {
        return cameraEnabled;
    }

    public void setCameraEnabled(boolean cameraEnabled) {
        this.cameraEnabled = cameraEnabled;
    }

    public String getRemoteIp() {
        return remoteIp;
    }

    public void setRemoteIp(String remoteIp) {
        this.remoteIp = remoteIp;
    }

    public int getRemoteAudioUdpPort() {
        return remoteAudioUdpPort;
    }

    public void setRemoteAudioUdpPort(int remoteAudioUdpPort) {
        this.remoteAudioUdpPort = remoteAudioUdpPort;
    }

    public int getRemoteVideoUdpPort() {
        return remoteVideoUdpPort;
    }

    public void setRemoteVideoUdpPort(int remoteVideoUdpPort) {
        this.remoteVideoUdpPort = remoteVideoUdpPort;
    }
}

