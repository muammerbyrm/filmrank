/**
 * AnimeSwipe Google Play Store Güvenli API Proxy (Cloudflare Workers - Ücretsiz 100.000 istek/gün)
 *
 * Kurulum (2 dakika):
 * 1. Cloudflare Dashboard -> Workers & Pages -> Create Worker -> bu kodu yapıştır.
 * 2. Settings -> Variables & Secrets:
 *      TMDB_API_KEY   = <TMDB v3 API anahtarın>
 *      GEMINI_API_KEY = <Opsiyonel Gemini API anahtarın>
 * 3. local.properties dosyana sadece Worker adresini yaz (APK içine HİÇBİR gizli anahtar gömülmez!):
 *      TMDB_PROXY_BASE_URL=https://animeswipe-proxy.SENINHESABIN.workers.dev/tmdb
 *      GEMINI_PROXY_BASE_URL=https://animeswipe-proxy.SENINHESABIN.workers.dev/gemini
 */
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const cors = {
      "Access-Control-Allow-Origin": "*",
      "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
      "Access-Control-Allow-Headers": "Content-Type",
    };

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: cors });
    }

    // TMDB v3 Proxy: /tmdb/movie/550/videos?language=tr-TR
    if (url.pathname.startsWith("/tmdb/")) {
      if (!env.TMDB_API_KEY) {
        return new Response(JSON.stringify({ error: "TMDB_API_KEY missing" }), { status: 500, headers: cors });
      }
      const tmdbPath = url.pathname.replace(/^\/tmdb/, "");
      const target = new URL("https://api.themoviedb.org/3" + tmdbPath);
      url.searchParams.forEach((v, k) => target.searchParams.set(k, v));
      target.searchParams.set("api_key", env.TMDB_API_KEY);

      const upstream = await fetch(target.toString(), {
        headers: { "Accept": "application/json" },
        cf: { cacheTtl: 3600, cacheEverything: true },
      });
      const body = await upstream.text();
      return new Response(body, {
        status: upstream.status,
        headers: { ...cors, "Content-Type": "application/json; charset=utf-8" },
      });
    }

    // Gemini Proxy: POST /gemini
    if (url.pathname === "/gemini" && request.method === "POST") {
      if (!env.GEMINI_API_KEY) {
        return new Response(JSON.stringify({ error: "GEMINI_API_KEY missing" }), { status: 500, headers: cors });
      }
      const target = `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=${env.GEMINI_API_KEY}`;
      const upstream = await fetch(target, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: await request.text(),
      });
      const body = await upstream.text();
      return new Response(body, {
        status: upstream.status,
        headers: { ...cors, "Content-Type": "application/json; charset=utf-8" },
      });
    }

    return new Response(JSON.stringify({ status: "AnimeSwipe Proxy OK" }), {
      status: 200,
      headers: { ...cors, "Content-Type": "application/json" },
    });
  },
};
