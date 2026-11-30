package com.animeswipe.party;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sıfır sunucu maliyetiyle aynı Wi-Fi / hotspot üzerindeki cihazları gerçek zamanlı
 * TCP JSON satır protokolüyle birbirine bağlayan {@link SwipePartyTransport}.
 */
public class LanSocketPartyTransport implements SwipePartyTransport {
    private static final int CONNECT_TIMEOUT_MS = 5000;

    private final ExecutorService executor = Executors.newCachedThreadPool();
    private final List<ClientLink> links = new CopyOnWriteArrayList<>();
    private volatile ServerSocket serverSocket;
    private volatile boolean closed = false;

    @Override
    public String startHost(Callback callback) throws IOException {
        closed = false;
        serverSocket = new ServerSocket(0);
        int port = serverSocket.getLocalPort();
        String ip = detectLocalIpv4();

        executor.execute(() -> {
            while (!closed && serverSocket != null && !serverSocket.isClosed()) {
                try {
                    Socket socket = serverSocket.accept();
                    attachSocket(socket, callback);
                } catch (IOException e) {
                    if (!closed && callback != null) {
                        callback.onDisconnected("Oda kapatıldı.");
                    }
                    break;
                }
            }
        });
        return ip + ":" + port;
    }

    @Override
    public void connect(String host, int port, Callback callback) throws IOException {
        closed = false;
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        attachSocket(socket, callback);
    }

    private void attachSocket(Socket socket, Callback callback) throws IOException {
        ClientLink link = new ClientLink(socket);
        links.add(link);
        if (callback != null) {
            callback.onPeerConnected(socket.getRemoteSocketAddress().toString());
        }
        executor.execute(() -> {
            try {
                String line;
                while (!closed && (line = link.reader.readLine()) != null) {
                    SwipePartyMessage msg = SwipePartyMessage.fromJson(line);
                    if (msg != null && callback != null) {
                        callback.onMessageReceived(msg);
                    }
                }
            } catch (IOException ignored) {
                // Bağlantı kapandı
            } finally {
                links.remove(link);
                link.closeQuietly();
                if (!closed && callback != null) {
                    callback.onDisconnected("Arkadaşının bağlantısı koptu.");
                }
            }
        });
    }

    @Override
    public void send(SwipePartyMessage message) {
        if (message == null || closed) return;
        String payload = message.toJson();
        executor.execute(() -> {
            for (ClientLink link : links) {
                try {
                    synchronized (link.writer) {
                        link.writer.write(payload);
                        link.writer.newLine();
                        link.writer.flush();
                    }
                } catch (IOException e) {
                    links.remove(link);
                    link.closeQuietly();
                }
            }
        });
    }

    @Override
    public void close() {
        closed = true;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
            serverSocket = null;
        }
        for (ClientLink link : links) {
            link.closeQuietly();
        }
        links.clear();
    }

    public static String detectLocalIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            for (NetworkInterface nif : Collections.list(ifaces)) {
                if (nif.isLoopback() || !nif.isUp()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    private static final class ClientLink {
        final Socket socket;
        final BufferedReader reader;
        final BufferedWriter writer;

        ClientLink(Socket socket) throws IOException {
            this.socket = socket;
            this.reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            this.writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
        }

        void closeQuietly() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
