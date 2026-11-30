package com.animeswipe.party;

import com.animeswipe.model.Anime;
import com.google.gson.Gson;

import java.util.List;

/**
 * Gerçek zamanlı Swipe Party odası cihazlar arası JSON iletişim protokolü.
 */
public class SwipePartyMessage {
    public static final String TYPE_JOIN = "JOIN";
    public static final String TYPE_DECK_SYNC = "DECK_SYNC";
    public static final String TYPE_VOTE = "VOTE";
    public static final String TYPE_MATCH = "MATCH";
    public static final String TYPE_LEAVE = "LEAVE";

    private static final Gson GSON = new Gson();

    public String type;
    public String senderName;
    public String roomPin;
    public int itemId;
    public String itemTitle;
    public boolean positive;
    public List<Anime> deckItems;

    public SwipePartyMessage() {
    }

    public static SwipePartyMessage join(String senderName, String pin) {
        SwipePartyMessage m = new SwipePartyMessage();
        m.type = TYPE_JOIN;
        m.senderName = senderName;
        m.roomPin = pin;
        return m;
    }

    public static SwipePartyMessage deckSync(String senderName, List<Anime> deck) {
        SwipePartyMessage m = new SwipePartyMessage();
        m.type = TYPE_DECK_SYNC;
        m.senderName = senderName;
        m.deckItems = deck;
        return m;
    }

    public static SwipePartyMessage vote(String senderName, int itemId, String itemTitle, boolean positive) {
        SwipePartyMessage m = new SwipePartyMessage();
        m.type = TYPE_VOTE;
        m.senderName = senderName;
        m.itemId = itemId;
        m.itemTitle = itemTitle;
        m.positive = positive;
        return m;
    }

    public static SwipePartyMessage match(String senderName, int itemId, String itemTitle) {
        SwipePartyMessage m = new SwipePartyMessage();
        m.type = TYPE_MATCH;
        m.senderName = senderName;
        m.itemId = itemId;
        m.itemTitle = itemTitle;
        return m;
    }

    public String toJson() {
        return GSON.toJson(this);
    }

    public static SwipePartyMessage fromJson(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            return GSON.fromJson(json, SwipePartyMessage.class);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
