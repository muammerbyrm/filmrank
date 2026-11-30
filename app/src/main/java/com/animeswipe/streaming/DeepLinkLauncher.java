package com.animeswipe.streaming;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

/**
 * Türkiye yayın platformlarının Android uygulamalarına doğrudan derin bağlantı (deep link) ile açılış yapar;
 * ilgili uygulama telefonda yüklü değilse güvenli şekilde tarayıcı bağlantısına düşer.
 */
public final class DeepLinkLauncher {
    private DeepLinkLauncher() {
    }

    public static void open(Context context, StreamingOffer offer, String fallbackTitle) {
        if (context == null || offer == null) return;
        String url = offer.getDeepLinkUrl();
        if (url == null || url.isEmpty()) {
            url = offer.getPlatform().buildFallbackSearchUrl(fallbackTitle);
        }
        openUrlForPlatform(context, offer.getPlatform(), url);
    }

    public static void openPlatformSearch(Context context, TurkeyPlatform platform, String title) {
        if (context == null || platform == null) return;
        openUrlForPlatform(context, platform, platform.buildFallbackSearchUrl(title));
    }

    private static void openUrlForPlatform(Context context, TurkeyPlatform platform, String url) {
        Uri uri = Uri.parse(url);

        // 1. Önce doğrudan platformun Android uygulamasında (deep link) açmayı dene
        String pkg = platform.getAndroidPackage();
        if (pkg != null && !pkg.isEmpty()) {
            Intent appIntent = new Intent(Intent.ACTION_VIEW, uri);
            appIntent.setPackage(pkg);
            appIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(appIntent);
                return;
            } catch (ActivityNotFoundException ignored) {
                // Uygulama yüklü değilse tarayıcı/App Link üzerinden aç
            }
        }

        // 2. Yedek: Android App Links veya tarayıcı üzerinden aç
        Intent webIntent = new Intent(Intent.ACTION_VIEW, uri);
        webIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(webIntent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, platform.getDisplayName() + " bağlantısı açılamadı.", Toast.LENGTH_SHORT).show();
        }
    }
}
