package com.animeswipe.onboarding;

import com.animeswipe.model.TasteProfile;
import com.animeswipe.model.User;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 6 hızlı ikili atmosfer karşılaştırmasıyla saniyeler içinde kullanıcının başlangıç zevk
 * vektörünü ve izleyici arketipini oluşturan oyunlaştırılmış soğuk başlangıç (Cold Start) motoru.
 */
public class ColdStartGameEngine {
    private static final double CONTRAST_SOFT_PENALTY = -0.5;

    private static final class RoundSnapshot {
        final int index;
        final int choicesMade;
        final Map<String, Double> weights;

        RoundSnapshot(int index, int choicesMade, Map<String, Double> weights) {
            this.index = index;
            this.choicesMade = choicesMade;
            this.weights = new LinkedHashMap<>(weights);
        }
    }

    private final List<TasteDuel> duels;
    private final Map<String, Double> accumulatedWeights = new LinkedHashMap<>();
    private final Deque<RoundSnapshot> history = new ArrayDeque<>();
    private int currentIndex = 0;
    private int choicesMade = 0;

    public ColdStartGameEngine() {
        this.duels = buildDefaultDuels();
    }

    public int getTotalRounds() {
        return duels.size();
    }

    public int getCurrentRoundIndex() {
        return currentIndex;
    }

    public int getChoicesMade() {
        return choicesMade;
    }

    public boolean isFinished() {
        return currentIndex >= duels.size();
    }

    public TasteDuel getCurrentDuel() {
        return isFinished() ? null : duels.get(currentIndex);
    }

    public void chooseLeft() {
        if (isFinished()) return;
        history.push(new RoundSnapshot(currentIndex, choicesMade, accumulatedWeights));
        TasteDuel duel = duels.get(currentIndex);
        applyChoice(duel.getLeft(), duel.getRight());
        choicesMade++;
        currentIndex++;
    }

    public void chooseRight() {
        if (isFinished()) return;
        history.push(new RoundSnapshot(currentIndex, choicesMade, accumulatedWeights));
        TasteDuel duel = duels.get(currentIndex);
        applyChoice(duel.getRight(), duel.getLeft());
        choicesMade++;
        currentIndex++;
    }

    public void skip() {
        if (isFinished()) return;
        history.push(new RoundSnapshot(currentIndex, choicesMade, accumulatedWeights));
        currentIndex++;
    }

    public boolean canGoBack() {
        return !history.isEmpty();
    }

    /** Bir önceki tura döner ve o turdaki ağırlık/seçim durumunu birebir geri yükler. */
    public boolean goBack() {
        if (history.isEmpty()) {
            return false;
        }
        RoundSnapshot prev = history.pop();
        currentIndex = prev.index;
        choicesMade = prev.choicesMade;
        accumulatedWeights.clear();
        accumulatedWeights.putAll(prev.weights);
        return true;
    }

    public Map<String, Double> getComputedWeights() {
        return Collections.unmodifiableMap(accumulatedWeights);
    }

    public List<String> getTopGenres(int limit) {
        List<Map.Entry<String, Double>> entries = new ArrayList<>(accumulatedWeights.entrySet());
        entries.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        List<String> top = new ArrayList<>();
        for (Map.Entry<String, Double> e : entries) {
            if (e.getValue() > 0.0) {
                top.add(e.getKey());
                if (top.size() >= limit) break;
            }
        }
        return top;
    }

    /** Oluşan zevk profiline göre eğlenceli izleyici arketipi başlığı üretir. */
    public String getArchetypeTitle() {
        List<String> top = getTopGenres(3);
        if (top.isEmpty()) {
            return "🌟 Çok Yönlü Kaşif";
        }
        String primary = top.get(0);
        if ("Psikolojik".equals(primary) || "Gizem".equals(primary) || "Gerilim".equals(primary)) {
            return "🧠 Karanlık Stratejist";
        }
        if ("Aksiyon".equals(primary) || "Macera".equals(primary)) {
            return "⚡ Adrenalin Avcısı";
        }
        if ("Bilim Kurgu".equals(primary)) {
            return "🚀 Galaktik Kaşif";
        }
        if ("Fantastik".equals(primary) || "Doğaüstü".equals(primary)) {
            return "🐉 Epik Evren Gezgini";
        }
        if ("Komedi".equals(primary) || "Yaşamdan Kesitler".equals(primary)) {
            return "☀️ Pozitif Ruhlu İzleyici";
        }
        if ("Korku".equals(primary)) {
            return "👻 Korku & Gerilim Tutkunu";
        }
        if ("Suç".equals(primary)) {
            return "🕵️ Dedektif & Entrika Uzmanı";
        }
        if ("Dram".equals(primary) || "Romantik".equals(primary)) {
            return "🎭 Derin Hikaye Tutkunu";
        }
        return "🎬 Seçici Sinefil";
    }

    public String getArchetypeSummary() {
        List<String> top = getTopGenres(3);
        if (top.isEmpty()) {
            return "Tüm türlerden dengeli, sürprizlere açık bir akış hazırladık.";
        }
        return "Öne çıkan zevklerin: " + String.join(" • ", top)
                + ". Akışın artık ilk karttan itibaren sana özel sıralanacak!";
    }

    /** Hesaplanan zevk vektörünü kullanıcının profiline uygular. */
    public void applyToProfile(User user) {
        if (user == null) return;
        TasteProfile profile = user.getTasteProfile();
        for (Map.Entry<String, Double> entry : accumulatedWeights.entrySet()) {
            profile.addRawGenreWeight(entry.getKey(), entry.getValue());
        }
    }

    private void applyChoice(TasteDuel.DuelOption picked, TasteDuel.DuelOption other) {
        for (Map.Entry<String, Double> boost : picked.getGenreBoosts().entrySet()) {
            accumulatedWeights.merge(boost.getKey(), boost.getValue(), Double::sum);
        }
        for (String contrastedGenre : other.getGenreBoosts().keySet()) {
            if (!picked.getGenreBoosts().containsKey(contrastedGenre)) {
                accumulatedWeights.merge(contrastedGenre, CONTRAST_SOFT_PENALTY, Double::sum);
            }
        }
    }

    private static List<TasteDuel> buildDefaultDuels() {
        List<TasteDuel> list = new ArrayList<>();

        list.add(new TasteDuel(0, "1/6 • Hangi atmosfer seni daha çok çeker?",
                new TasteDuel.DuelOption(
                        "🌃", "Karanlık & Gizemli",
                        "Sisli atmosfer, gizli sırlar ve yüksek tansiyon",
                        "Gerilim • Psikolojik • Gizem",
                        0xFF141B24, 0xFF28384A,
                        weights("Gerilim", 4.0, "Psikolojik", 4.0, "Gizem", 3.0, "Suç", 2.0)),
                new TasteDuel.DuelOption(
                        "☀️", "Sıcak & Eğlenceli",
                        "Gülümseten karakterler, keyifli tempo ve pozitif enerji",
                        "Komedi • Yaşamdan Kesitler • Romantik",
                        0xFF5C2D12, 0xFFB85A19,
                        weights("Komedi", 4.0, "Yaşamdan Kesitler", 3.0, "Romantik", 3.0, "Aile", 2.0))));

        list.add(new TasteDuel(1, "2/6 • Tempo ve heyecan tercihin hangisi?",
                new TasteDuel.DuelOption(
                        "⚡", "Yüksek Adrenalin & Aksiyon",
                        "Nefes kesen dövüşler, kovalamacalar ve epik sahneler",
                        "Aksiyon • Macera • Savaş",
                        0xFF5A1228, 0xFFA61B44,
                        weights("Aksiyon", 4.0, "Macera", 3.0, "Savaş", 2.0)),
                new TasteDuel.DuelOption(
                        "🧠", "Zihin Oyunları & Strateji",
                        "Akıl dolu hamleler, ters köşeler ve psikolojik düello",
                        "Psikolojik • Gizem • Dram",
                        0xFF0E2942, 0xFF1E5280,
                        weights("Psikolojik", 4.0, "Gizem", 3.0, "Dram", 3.0, "Suç", 2.0))));

        list.add(new TasteDuel(2, "3/6 • Hangi evrende kaybolmak istersin?",
                new TasteDuel.DuelOption(
                        "🚀", "Bilim Kurgu & Fütüristik",
                        "Uzay, zaman yolculuğu, yapay zeka ve distopyalar",
                        "Bilim Kurgu • Gerilim • Gizem",
                        0xFF0B2F3A, 0xFF11697A,
                        weights("Bilim Kurgu", 4.0, "Gerilim", 2.0, "Gizem", 2.0)),
                new TasteDuel.DuelOption(
                        "🐉", "Epik Fantastik & Büyü",
                        "Büyülü diyarlar, efsaneler, kadim güçler ve macera",
                        "Fantastik • Macera • Doğaüstü",
                        0xFF0E2B24, 0xFF1C6654,
                        weights("Fantastik", 4.0, "Macera", 3.0, "Doğaüstü", 2.0))));

        list.add(new TasteDuel(3, "4/6 • Hangi duygu seni ekrana kilitler?",
                new TasteDuel.DuelOption(
                        "💔", "Derin Dram & Duygusal",
                        "Kalbine dokunan, unutulmaz karakter ve yaşam hikayeleri",
                        "Dram • Romantik • Tarih",
                        0xFF4A1830, 0xFF8C2D55,
                        weights("Dram", 4.0, "Romantik", 3.0, "Tarih", 2.0)),
                new TasteDuel.DuelOption(
                        "👻", "Korku & Doğaüstü Gerilim",
                        "Tüyler ürperten gizemli varlıklar ve karanlık heyecan",
                        "Korku • Doğaüstü • Gerilim",
                        0xFF2B1212, 0xFF6E1A1A,
                        weights("Korku", 4.0, "Doğaüstü", 4.0, "Gerilim", 3.0))));

        list.add(new TasteDuel(4, "5/6 • Akşam rahatlamak için hangisini seçersin?",
                new TasteDuel.DuelOption(
                        "🕵️", "Suç, Dedektiflik & Entrika",
                        "Polisiye soruşturmalar, yeraltı dünyası ve zeki planlar",
                        "Suç • Gizem • Gerilim",
                        0xFF1C2434, 0xFF394966,
                        weights("Suç", 4.0, "Gizem", 3.0, "Gerilim", 2.0)),
                new TasteDuel.DuelOption(
                        "😂", "Absürt Mizah & Keyifli Vakit",
                        "Kahkaha garantili diyaloglar, sıcak dostluklar ve hafiflik",
                        "Komedi • Yaşamdan Kesitler • Romantik",
                        0xFF144230, 0xFF207855,
                        weights("Komedi", 4.0, "Yaşamdan Kesitler", 3.0, "Romantik", 2.0))));

        list.add(new TasteDuel(5, "6/6 • Final: Hangi hikaye kurgusu favorin?",
                new TasteDuel.DuelOption(
                        "👑", "Epik Uzun Soluklu Destan",
                        "Geniş evren, büyük yolculuklar ve güçlü karakter gelişimi",
                        "Macera • Fantastik • Aksiyon",
                        0xFF4A310B, 0xFF9C6615,
                        weights("Macera", 3.0, "Fantastik", 3.0, "Aksiyon", 2.0, "Dram", 2.0)),
                new TasteDuel.DuelOption(
                        "🎯", "Sürpriz Sonlu & Çarpıcı",
                        "Her sahnesinde şaşırtan, akıl bükücü gizemli kurgular",
                        "Gerilim • Psikolojik • Bilim Kurgu",
                        0xFF34131B, 0xFF7A1D33,
                        weights("Gerilim", 3.0, "Psikolojik", 3.0, "Gizem", 3.0, "Bilim Kurgu", 2.0))));

        return Collections.unmodifiableList(list);
    }

    private static Map<String, Double> weights(Object... kv) {
        Map<String, Double> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put((String) kv[i], (Double) kv[i + 1]);
        }
        return map;
    }
}
