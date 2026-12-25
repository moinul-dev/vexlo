package com.moinul.vexlo;

import android.content.Context;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Fetches the free public VPNGate volunteer-relay list.
 * HTTPS first; if that fails (some networks block it), falls back to the
 * official HTTP endpoint — cleartext is allowed ONLY for vpngate.net via
 * network_security_config.xml. Raw list is cached in filesDir so the app
 * still works offline / when the fetch fails. No fake servers are bundled.
 */
public final class VpnGateClient {
    private static final String HTTPS_URL = "https://www.vpngate.net/api/iphone/";
    private static final String HTTP_URL = "http://www.vpngate.net/api/iphone/";
    private static final String CACHE_FILE = "vpngate_cache.csv";

    public static final class Result {
        public final List<Server> servers;
        public final String error;      // null on success
        public final boolean fromCache;
        public final long fetchedAtMs;  // cache mtime or now
        Result(List<Server> s, String e, boolean c, long t) {
            servers = s; error = e; fromCache = c; fetchedAtMs = t;
        }
    }

    private final Context ctx;
    public VpnGateClient(Context ctx) { this.ctx = ctx.getApplicationContext(); }

    public Result loadCache() {
        File f = new File(ctx.getFilesDir(), CACHE_FILE);
        if (!f.exists()) return new Result(java.util.Collections.emptyList(), null, true, 0);
        try {
            String csv = readAll(new FileInputStream(f));
            return new Result(Server.parseCsv(csv), null, true, f.lastModified());
        } catch (Exception e) {
            return new Result(java.util.Collections.emptyList(), "Cache unreadable", true, 0);
        }
    }

    /** Blocking — call from a background thread. */
    public Result fetch() {
        String httpsError = null;
        try {
            String csv = download(HTTPS_URL);
            return saveAndParse(csv);
        } catch (Exception e) {
            httpsError = friendly(e);
        }
        try {
            String csv = download(HTTP_URL);
            return saveAndParse(csv);
        } catch (Exception e) {
            Result cache = loadCache();
            String msg = "Could not reach VPNGate (" + friendly(e) + ")."
                    + (cache.servers.isEmpty()
                        ? " No cached server list yet — check your connection and tap Refresh."
                        : " Showing the last downloaded list.");
            return new Result(cache.servers, msg, true, cache.fetchedAtMs);
        }
    }

    private Result saveAndParse(String csv) {
        List<Server> servers = Server.parseCsv(csv);
        if (servers.isEmpty()) {
            Result cache = loadCache();
            return new Result(cache.servers,
                    "VPNGate returned an empty list." + (cache.servers.isEmpty() ? "" : " Showing the last downloaded list."),
                    true, cache.fetchedAtMs);
        }
        try (FileOutputStream out = new FileOutputStream(new File(ctx.getFilesDir(), CACHE_FILE))) {
            out.write(csv.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) { }
        return new Result(servers, null, false, System.currentTimeMillis());
    }

    private static String download(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("User-Agent", "Vexlo/1.0 (Android)");
        int code = conn.getResponseCode();
        if (code != 200) throw new java.io.IOException("HTTP " + code);
        return readAll(conn.getInputStream());
    }

    private static String readAll(java.io.InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            char[] buf = new char[8192]; int n;
            while ((n = r.read(buf)) > 0) sb.append(buf, 0, n);
        }
        return sb.toString();
    }

    private static String friendly(Exception e) {
        String m = e.getMessage();
        return (m == null || m.isEmpty()) ? e.getClass().getSimpleName() : m;
    }
}
