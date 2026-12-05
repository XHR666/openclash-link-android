package io.github.xhr666.openclashlink;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.concurrent.ExecutorService;

/** Minimal RFC 5389 binding probe used to catch UDP/WebRTC bypass. */
public final class StunProbe {
    public interface Callback {
        void onResult(String mappedIp, String server, String error);
    }

    private static final String[] SERVERS = {
            "stun.l.google.com:19302",
            "stun.cloudflare.com:3478"
    };

    private StunProbe() {
    }

    public static void run(ExecutorService executor, Callback callback) {
        executor.execute(() -> {
            String lastError = "STUN 无响应";
            for (String endpoint : SERVERS) {
                try {
                    String[] parts = endpoint.split(":");
                    String mapped = query(parts[0], Integer.parseInt(parts[1]));
                    if (mapped != null && !mapped.isEmpty()) {
                        callback.onResult(mapped, endpoint, null);
                        return;
                    }
                } catch (Exception e) {
                    lastError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
            }
            callback.onResult(null, null, lastError);
        });
    }

    private static String query(String host, int port) throws Exception {
        byte[] request = new byte[20];
        request[0] = 0x00;
        request[1] = 0x01; // Binding Request
        request[2] = 0x00;
        request[3] = 0x00; // length
        request[4] = 0x21;
        request[5] = 0x12;
        request[6] = (byte) 0xA4;
        request[7] = 0x42;
        for (int i = 8; i < 20; i++) request[i] = (byte) (Math.random() * 255);
        InetAddress address = InetAddress.getByName(host);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setSoTimeout(2500);
            socket.send(new DatagramPacket(request, request.length, address, port));
            byte[] buffer = new byte[1024];
            DatagramPacket response = new DatagramPacket(buffer, buffer.length);
            socket.receive(response);
            return parseXorMappedAddress(buffer, response.getLength());
        }
    }

    private static String parseXorMappedAddress(byte[] data, int length) {
        if (length < 20) return null;
        int type = ((data[0] & 0xff) << 8) | (data[1] & 0xff);
        if (type != 0x0101) return null;
        int attrsLength = ((data[2] & 0xff) << 8) | (data[3] & 0xff);
        int end = Math.min(length, 20 + attrsLength);
        int offset = 20;
        while (offset + 4 <= end) {
            int attrType = ((data[offset] & 0xff) << 8) | (data[offset + 1] & 0xff);
            int attrLen = ((data[offset + 2] & 0xff) << 8) | (data[offset + 3] & 0xff);
            int value = offset + 4;
            if (value + attrLen > end) break;
            // XOR-MAPPED-ADDRESS: 0x0020, MAPPED-ADDRESS: 0x0001
            if ((attrType == 0x0020 || attrType == 0x0001) && attrLen >= 8) {
                int family = data[value + 1] & 0xff;
                if (family == 0x01) {
                    int xport = (((data[value + 2] & 0xff) << 8) | (data[value + 3] & 0xff));
                    int xip = ((data[value + 4] & 0xff) << 24)
                            | ((data[value + 5] & 0xff) << 16)
                            | ((data[value + 6] & 0xff) << 8)
                            | (data[value + 7] & 0xff);
                    if (attrType == 0x0020) {
                        xport ^= 0x2112;
                        xip ^= 0x2112A442;
                    }
                    return ((xip >>> 24) & 0xff) + "." + ((xip >>> 16) & 0xff) + "."
                            + ((xip >>> 8) & 0xff) + "." + (xip & 0xff);
                }
            }
            offset = value + ((attrLen + 3) & ~3);
        }
        return null;
    }
}
