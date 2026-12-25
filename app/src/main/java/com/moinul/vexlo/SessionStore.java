package com.moinul.vexlo;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Local-only VPN session history (date, server, duration, bytes). */
public final class SessionStore {
    public static final class Session {
        public final long startMs, durationSec, downBytes, upBytes;
        public final String server;
        Session(long s, long d, long down, long up, String server) {
            startMs = s; durationSec = d; downBytes = down; upBytes = up; this.server = server;
        }
    }

    private static final String PREFS = "vexlo_sessions";
    private static final String KEY = "history";
    private static final int MAX = 200;
    private final SharedPreferences prefs;

    public SessionStore(Context ctx) { prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    public synchronized void add(Session s) {
        List<Session> all = load();
        all.add(0, s);
        while (all.size() > MAX) all.remove(all.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (Session x : all) {
            sb.append(x.startMs).append('|').append(x.durationSec).append('|')
              .append(x.downBytes).append('|').append(x.upBytes).append('|')
              .append(x.server.replace('|', ' ').replace('\n', ' ')).append('\n');
        }
        prefs.edit().putString(KEY, sb.toString()).apply();
    }

    public synchronized List<Session> load() {
        List<Session> out = new ArrayList<>();
        String raw = prefs.getString(KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String[] f = line.split("\\|", 5);
            if (f.length < 5) continue;
            try {
                out.add(new Session(Long.parseLong(f[0]), Long.parseLong(f[1]),
                        Long.parseLong(f[2]), Long.parseLong(f[3]), f[4]));
            } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    public synchronized void clear() { prefs.edit().remove(KEY).apply(); }

    public static String fmtBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    public static String fmtDuration(long sec) {
        long h = sec / 3600, m = (sec % 3600) / 60, s = sec % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s)
                     : String.format(Locale.US, "%02d:%02d", m, s);
    }

    public static String fmtDate(long ms) {
        return new SimpleDateFormat("dd MMM, HH:mm", Locale.US).format(new Date(ms));
    }

    public static boolean isToday(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyyMMdd", Locale.US);
        return f.format(new Date(ms)).equals(f.format(new Date()));
    }
}
