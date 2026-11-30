package com.animeswipe.sync;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.animeswipe.R;
import com.animeswipe.data.JsonUserRepository;
import com.animeswipe.data.anilist.AniListAiringFetcher;
import com.animeswipe.model.LibraryEntry;
import com.animeswipe.model.User;
import com.animeswipe.model.WatchStatus;

import java.io.File;
import java.util.List;

/**
 * "İzliyorum" listesindeki animeler için AniList {@code nextAiringEpisode} bilgisini kontrol edip
 * yeni bölüm yayınlandığında yerel Android bildirimi gönderen periyodik WorkManager görevi.
 */
public class EpisodeReleaseWorker extends Worker {
    public static final String UNIQUE_WORK_NAME = "animeswipe_episode_alerts";
    public static final String CHANNEL_ID = "animeswipe_episodes";
    private static final String PREFS_NAME = "animeswipe_prefs";
    private static final String KEY_ACTIVE_USER_ID = "active_user_id";

    public EpisodeReleaseWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        JsonUserRepository userRepo = new JsonUserRepository(new File(ctx.getFilesDir(), "user.json"));
        List<User> all = userRepo.findAll();
        if (all.isEmpty()) {
            return Result.success();
        }
        String activeId = prefs.getString(KEY_ACTIVE_USER_ID, all.get(0).getId());
        User user = userRepo.findById(activeId).orElse(all.get(0));

        AniListAiringFetcher fetcher = new AniListAiringFetcher();
        boolean updated = false;
        for (LibraryEntry entry : user.getLibraryEntries()) {
            if (entry.getStatus() != WatchStatus.WATCHING) continue;
            // Sadece AniList aralığındaki anime ID'leri (Cinemeta >= 1.000.000.000)
            if (entry.getAnimeId() <= 0 || entry.getAnimeId() >= 1_000_000_000) continue;

            AniListAiringFetcher.AiringInfo info = fetcher.fetchAiringInfo(entry.getAnimeId());
            if (info == null) continue;
            if (info.getTotalEpisodes() > 0) {
                entry.setTotalEpisodes(info.getTotalEpisodes());
            }
            int latestAired = info.getLatestAiredEpisode();
            int baseline = Math.max(entry.getWatchedEpisodes(), entry.getLastNotifiedEpisode());
            if (latestAired > baseline) {
                postNotification(ctx, entry.getAnimeId(), info.getTitle(), latestAired);
                entry.setLastNotifiedEpisode(latestAired);
                updated = true;
            }
        }
        if (updated) {
            userRepo.save(user);
        }
        return Result.success();
    }

    private static void postNotification(Context ctx, int animeId, String title, int episodeNumber) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Yeni Bölüm Bildirimleri",
                    NotificationManager.IMPORTANCE_DEFAULT
            );
            channel.setDescription("İzliyorum listesindeki animelerin yeni bölüm bildirimleri");
            nm.createNotificationChannel(channel);
        }

        String displayTitle = (title == null || title.isEmpty()) ? "Takip Ettiğin Anime" : title;
        NotificationCompat.Builder builder = new NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Reelix • Yeni Bölüm Yayınlandı!")
                .setContentText(displayTitle + " — " + episodeNumber + ". bölüm artık yayında.")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true);
        nm.notify(50000 + (animeId % 10000), builder.build());
    }
}
