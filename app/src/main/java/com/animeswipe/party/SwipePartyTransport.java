package com.animeswipe.party;

import java.io.IOException;

/**
 * Gerçek zamanlı Swipe Party taşıma katmanı (Strategy).
 * Yerel Wi-Fi/LAN TCP soketi ({@link LanSocketPartyTransport}) veya Firebase/WebSocket taşıyıcısı
 * bu arayüzü uygular.
 */
public interface SwipePartyTransport {

    interface Callback {
        void onMessageReceived(SwipePartyMessage message);
        void onPeerConnected(String peerInfo);
        void onDisconnected(String reason);
    }

    /** Host modunda dinleyici başlatır ve bağlanılabilir oda adresini (örn. {@code 192.168.1.42:45821}) döner. */
    String startHost(Callback callback) throws IOException;

    /** Misafir modunda verilen host:port adresine bağlanır. */
    void connect(String host, int port, Callback callback) throws IOException;

    /** Bağlı tüm uçlara mesaj gönderir. */
    void send(SwipePartyMessage message);

    /** Bağlantıyı ve arka plan soketlerini temizler. */
    void close();
}
