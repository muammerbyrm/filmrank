package com.animeswipe.streaming;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Bir yapımın Türkiye'deki anlık platform erişim özeti.
 */
public final class StreamingAvailability {
    public static final StreamingAvailability EMPTY = new StreamingAvailability(Collections.emptyList(), true);

    private final List<StreamingOffer> offers;
    private final boolean resolved;
    private final String officialTurkishTitle;
    private final String originalTitle;

    public StreamingAvailability(List<StreamingOffer> offers, boolean resolved) {
        this(offers, resolved, null, null);
    }

    public StreamingAvailability(List<StreamingOffer> offers, boolean resolved, String officialTurkishTitle) {
        this(offers, resolved, officialTurkishTitle, null);
    }

    public StreamingAvailability(List<StreamingOffer> offers, boolean resolved,
                                 String officialTurkishTitle, String originalTitle) {
        this.offers = offers == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(offers));
        this.resolved = resolved;
        this.officialTurkishTitle = (officialTurkishTitle == null || officialTurkishTitle.trim().isEmpty())
                ? null
                : officialTurkishTitle.trim();
        this.originalTitle = (originalTitle == null || originalTitle.trim().isEmpty())
                ? null
                : originalTitle.trim();
    }

    public List<StreamingOffer> getOffers() {
        return offers;
    }

    public boolean isResolved() {
        return resolved;
    }

    /** JustWatch Türkiye kataloğundaki resmi Türkçe dağıtım adı (yoksa null). */
    public String getOfficialTurkishTitle() {
        return officialTurkishTitle;
    }

    /** JustWatch kaydındaki orijinal yapım adı (ör. "Money Heist" -> "La casa de papel"). */
    public String getOriginalTitle() {
        return originalTitle;
    }

    public boolean isEmpty() {
        return offers.isEmpty();
    }

    public Set<TurkeyPlatform> getPlatforms() {
        EnumSet<TurkeyPlatform> set = EnumSet.noneOf(TurkeyPlatform.class);
        for (StreamingOffer offer : offers) {
            set.add(offer.getPlatform());
        }
        return set;
    }

    /** Kullanıcının abone olduğu platformlardan en az birinde erişilebilir mi? */
    public boolean matchesAnySubscribed(Set<TurkeyPlatform> subscribed) {
        if (subscribed == null || subscribed.isEmpty()) {
            return true;
        }
        for (StreamingOffer offer : offers) {
            if (subscribed.contains(offer.getPlatform())) {
                return true;
            }
        }
        return false;
    }

    public boolean hasTurkishAudio() {
        for (StreamingOffer o : offers) {
            if (o.hasTurkishAudio()) return true;
        }
        return false;
    }

    public boolean hasTurkishSubtitle() {
        for (StreamingOffer o : offers) {
            if (o.hasTurkishSubtitle()) return true;
        }
        return false;
    }

    public List<StreamingOffer> getOffersPrioritizedFor(Set<TurkeyPlatform> subscribed) {
        List<StreamingOffer> prioritized = new ArrayList<>();
        List<StreamingOffer> others = new ArrayList<>();
        for (StreamingOffer offer : offers) {
            if (subscribed != null && subscribed.contains(offer.getPlatform())) {
                prioritized.add(offer);
            } else {
                others.add(offer);
            }
        }
        prioritized.addAll(others);
        return prioritized;
    }
}
