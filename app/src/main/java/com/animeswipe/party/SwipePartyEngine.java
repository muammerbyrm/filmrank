package com.animeswipe.party;

import com.animeswipe.model.Anime;
import com.animeswipe.model.Reaction;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Gerçek zamanlı "Birlikte Ne İzlesek?" (Swipe Party) oturum motoru.
 * İki veya daha fazla cihazın aynı kart destesini kaydırmasını ve her iki taraf da aynı
 * yapıma olumlu oy verdiğinde anında <b>"🎉 Ortak Eşleşme!"</b> tetiklenmesini yönetir.
 */
public class SwipePartyEngine implements SwipePartyTransport.Callback {

    public enum Role { IDLE, HOST, GUEST }

    public interface Listener {
        default void onStatusChanged(String statusMessage, int peerCount) {}
        default void onDeckSynchronized(List<Anime> syncedDeck) {}
        default void onMutualMatch(Anime matchedItem, Set<String> voters) {}
    }

    private final SwipePartyTransport transport;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Map<Integer, Anime> deckById = new HashMap<>();
    private final List<Anime> sharedDeck = new ArrayList<>();
    private final Map<Integer, Set<String>> positiveVotesByItem = new HashMap<>();
    private final Set<Integer> matchedItemIds = new HashSet<>();
    private final Set<String> participants = new LinkedHashSet<>();

    private Role role = Role.IDLE;
    private String localUserName = "Ben";
    private String roomCode = "";
    private String roomPin = "";

    public SwipePartyEngine() {
        this(new LanSocketPartyTransport());
    }

    public SwipePartyEngine(SwipePartyTransport transport) {
        this.transport = transport;
    }

    public void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    public synchronized boolean isActive() {
        return role != Role.IDLE;
    }

    public synchronized Role getRole() {
        return role;
    }

    public synchronized String getRoomCode() {
        return roomCode;
    }

    public synchronized int getParticipantCount() {
        return participants.size();
    }

    public synchronized List<Anime> getSharedDeck() {
        return Collections.unmodifiableList(new ArrayList<>(sharedDeck));
    }

    /** Host olarak yeni bir canlı Swipe Party odası kurar ve paylaşılabilir oda kodunu döner. */
    public synchronized String startHostRoom(String userName, List<Anime> initialDeck) throws IOException {
        leaveRoom();
        this.localUserName = sanitizeName(userName);
        this.role = Role.HOST;
        this.roomPin = String.valueOf(1000 + new Random().nextInt(9000));
        this.participants.add(this.localUserName);
        setSharedDeckInternal(initialDeck);

        String endpoint = transport.startHost(this);
        this.roomCode = "PARTY:" + endpoint + ":" + roomPin;
        notifyStatus("Oda hazır (" + roomCode + ") — Arkadaş bekleniyor...", participants.size());
        return roomCode;
    }

    /** Misafir olarak oda koduyla ({@code PARTY:ip:port:pin}) canlı odaya katılır. */
    public synchronized void joinRoom(String userName, String rawRoomCode) throws IOException {
        if (rawRoomCode == null || !rawRoomCode.trim().startsWith("PARTY:")) {
            throw new IllegalArgumentException("Geçersiz oda kodu (PARTY:ip:port:pin bekleniyor).");
        }
        String[] parts = rawRoomCode.trim().split(":");
        if (parts.length < 4) {
            throw new IllegalArgumentException("Eksik oda kodu formatı.");
        }
        String host = parts[1];
        int port = Integer.parseInt(parts[2]);
        String pin = parts[3];

        leaveRoom();
        this.localUserName = sanitizeName(userName);
        this.role = Role.GUEST;
        this.roomCode = rawRoomCode.trim();
        this.roomPin = pin;
        this.participants.add(this.localUserName);

        transport.connect(host, port, this);
        transport.send(SwipePartyMessage.join(this.localUserName, pin));
        notifyStatus("Odaya bağlanıldı! Kart destesi senkronize ediliyor...", participants.size());
    }

    /** Host mevcut desteyi bağlı tüm misafirlere anında gönderir. */
    public synchronized void broadcastDeck(List<Anime> deck) {
        setSharedDeckInternal(deck);
        if (role == Role.HOST) {
            transport.send(SwipePartyMessage.deckSync(localUserName, sharedDeck));
        }
    }

    /** Yerel kullanıcının tepkisini kaydeder, odaya yayınlar ve anlık eşleşme kontrolü yapar. */
    public synchronized boolean recordLocalReaction(Anime anime, Reaction reaction) {
        if (!isActive() || anime == null || reaction == null) {
            return false;
        }
        boolean positive = reaction != Reaction.DISLIKE;
        deckById.put(anime.getId(), anime);
        transport.send(SwipePartyMessage.vote(localUserName, anime.getId(), anime.getTitle(), positive));
        return applyVoteInternal(localUserName, anime.getId(), anime.getTitle(), positive);
    }

    public synchronized void leaveRoom() {
        if (role != Role.IDLE) {
            SwipePartyMessage leave = new SwipePartyMessage();
            leave.type = SwipePartyMessage.TYPE_LEAVE;
            leave.senderName = localUserName;
            transport.send(leave);
        }
        transport.close();
        role = Role.IDLE;
        roomCode = "";
        roomPin = "";
        participants.clear();
        positiveVotesByItem.clear();
        matchedItemIds.clear();
        sharedDeck.clear();
        deckById.clear();
    }

    @Override
    public void onPeerConnected(String peerInfo) {
        notifyStatus("Bir cihaz bağlandı! Eşleşme hazır.", getParticipantCount());
    }

    @Override
    public void onDisconnected(String reason) {
        notifyStatus(reason == null ? "Bağlantı kesildi." : reason, getParticipantCount());
    }

    @Override
    public void onMessageReceived(SwipePartyMessage msg) {
        if (msg == null || msg.type == null) return;
        String sender = sanitizeName(msg.senderName);
        switch (msg.type) {
            case SwipePartyMessage.TYPE_JOIN:
                synchronized (this) {
                    if (role == Role.HOST && (roomPin.isEmpty() || roomPin.equals(msg.roomPin))) {
                        participants.add(sender);
                        transport.send(SwipePartyMessage.deckSync(localUserName, new ArrayList<>(sharedDeck)));
                        notifyStatus(sender + " odaya katıldı! (" + participants.size() + " kişi)", participants.size());
                    }
                }
                break;
            case SwipePartyMessage.TYPE_DECK_SYNC:
                List<Anime> synced;
                synchronized (this) {
                    participants.add(sender);
                    setSharedDeckInternal(msg.deckItems);
                    synced = new ArrayList<>(sharedDeck);
                }
                notifyStatus(sender + " ile deste senkronize edildi (" + synced.size() + " kart)!", getParticipantCount());
                for (Listener l : listeners) {
                    l.onDeckSynchronized(synced);
                }
                break;
            case SwipePartyMessage.TYPE_VOTE:
                synchronized (this) {
                    participants.add(sender);
                    applyVoteInternal(sender, msg.itemId, msg.itemTitle, msg.positive);
                }
                break;
            case SwipePartyMessage.TYPE_MATCH:
                synchronized (this) {
                    if (matchedItemIds.add(msg.itemId)) {
                        Anime item = deckById.get(msg.itemId);
                        if (item != null) {
                            Set<String> voters = new LinkedHashSet<>(participants);
                            notifyMatch(item, voters);
                        }
                    }
                }
                break;
            case SwipePartyMessage.TYPE_LEAVE:
                synchronized (this) {
                    participants.remove(sender);
                }
                notifyStatus(sender + " odadan ayrıldı.", getParticipantCount());
                break;
            default:
                break;
        }
    }

    private boolean applyVoteInternal(String voter, int itemId, String title, boolean positive) {
        if (!positive) return false;
        Set<String> voters = positiveVotesByItem.computeIfAbsent(itemId, k -> new LinkedHashSet<>());
        voters.add(voter);
        if (voters.size() >= 2 && matchedItemIds.add(itemId)) {
            Anime matched = deckById.get(itemId);
            if (matched != null) {
                transport.send(SwipePartyMessage.match(localUserName, itemId, matched.getTitle()));
                notifyMatch(matched, new LinkedHashSet<>(voters));
                return true;
            }
        }
        return false;
    }

    private void setSharedDeckInternal(List<Anime> deck) {
        sharedDeck.clear();
        deckById.clear();
        if (deck != null) {
            for (Anime a : deck) {
                if (a != null) {
                    sharedDeck.add(a);
                    deckById.put(a.getId(), a);
                }
            }
        }
    }

    private void notifyStatus(String message, int count) {
        for (Listener l : listeners) {
            l.onStatusChanged(message, count);
        }
    }

    private void notifyMatch(Anime item, Set<String> voters) {
        for (Listener l : listeners) {
            l.onMutualMatch(item, voters);
        }
    }

    private static String sanitizeName(String name) {
        return (name == null || name.trim().isEmpty()) ? "Misafir" : name.trim();
    }
}
