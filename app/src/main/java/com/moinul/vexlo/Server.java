package com.moinul.vexlo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** One VPNGate volunteer relay server. Pure Java (unit-testable). */
public final class Server {
    public final String hostName;
    public final String ip;
    public final long score;
    public final int pingMs;          // -1 when unknown
    public final long speedBps;       // VPNGate-reported line speed, bits/sec
    public final String countryLong;
    public final String countryShort; // ISO code, e.g. JP
    public final int sessions;
    public final String operator;
    public final String message;
    public final String configBase64;

    public Server(String hostName, String ip, long score, int pingMs, long speedBps,
                  String countryLong, String countryShort, int sessions,
                  String operator, String message, String configBase64) {
        this.hostName = hostName; this.ip = ip; this.score = score; this.pingMs = pingMs;
        this.speedBps = speedBps; this.countryLong = countryLong;
        this.countryShort = countryShort == null ? "" : countryShort.trim().toUpperCase(Locale.US);
        this.sessions = sessions; this.operator = operator; this.message = message;
        this.configBase64 = configBase64;
    }

    /**
     * Parse VPNGate /api/iphone/ CSV. 15 columns; the Message column (14th)
     * may itself contain commas, so split with limit 15 keeps the base64
     * config (15th) intact only if message has no commas... In practice
     * VPNGate messages can contain commas, which would shift columns.
     * Safer approach: the base64 config is the LAST field and contains no
     * commas, so take everything after the last comma as config, and the
     * first 13 fields by position; the remainder is the message.
     */
    public static List<Server> parseCsv(String csv) {
        List<Server> out = new ArrayList<>();
        if (csv == null) return out;
        for (String rawLine : csv.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("*") || line.startsWith("#")) continue;
            int lastComma = line.lastIndexOf(',');
            if (lastComma < 0) continue;
            String config = line.substring(lastComma + 1).trim();
            String head = line.substring(0, lastComma);
            String[] f = head.split(",", 14); // 13 fixed + message (may hold commas)
            if (f.length < 13) continue;
            if (config.length() < 100) continue; // real configs are several KB of base64
            try {
                String message = f.length > 13 ? f[13] : "";
                out.add(new Server(
                        f[0].trim(), f[1].trim(),
                        parseLong(f[2]), (int) parseLong(f[3], -1), parseLong(f[4]),
                        f[5].trim(), f[6].trim(), (int) parseLong(f[7]),
                        f[12].trim(), message.trim(), config));
            } catch (RuntimeException ignored) {
                // skip malformed row, keep the rest of the list usable
            }
        }
        return out;
    }

    private static long parseLong(String s) { return parseLong(s, 0); }
    private static long parseLong(String s, long def) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return def; }
    }

    public double speedMbps() { return speedBps / 1_000_000.0; }

    public String flagEmoji() { return flagEmoji(countryShort); }

    /** Regional-indicator flag from a 2-letter ISO code; globe fallback. */
    public static String flagEmoji(String iso) {
        if (iso == null) return "\uD83C\uDF10";
        String c = iso.trim().toUpperCase(Locale.US);
        if (c.length() != 2) return "\uD83C\uDF10";
        char a = c.charAt(0), b = c.charAt(1);
        if (a < 'A' || a > 'Z' || b < 'A' || b > 'Z') return "\uD83C\uDF10";
        int base = 0x1F1E6;
        return new String(Character.toChars(base + (a - 'A')))
             + new String(Character.toChars(base + (b - 'A')));
    }

    public enum Sort { SCORE, PING, SPEED }

    public static Comparator<Server> comparator(Sort sort) {
        switch (sort) {
            case PING:
                return Comparator.comparingInt((Server s) -> s.pingMs < 0 ? Integer.MAX_VALUE : s.pingMs)
                        .thenComparing(Comparator.comparingLong((Server s) -> s.score).reversed());
            case SPEED:
                return Comparator.comparingLong((Server s) -> s.speedBps).reversed();
            case SCORE:
            default:
                return Comparator.comparingLong((Server s) -> s.score).reversed();
        }
    }

    public static List<Server> sorted(List<Server> in, Sort sort) {
        List<Server> copy = new ArrayList<>(in);
        copy.sort(comparator(sort));
        return copy;
    }

    /** Next-best fallbacks: same country first (by score), then any country. */
    public static List<Server> fallbackChain(List<Server> all, Server first, int max) {
        List<Server> chain = new ArrayList<>();
        if (first == null) return chain;
        chain.add(first);
        List<Server> byScore = sorted(all, Sort.SCORE);
        for (Server s : byScore) {
            if (chain.size() >= max) break;
            if (!s.hostName.equals(first.hostName) && s.countryShort.equals(first.countryShort)) chain.add(s);
        }
        for (Server s : byScore) {
            if (chain.size() >= max) break;
            boolean present = false;
            for (Server c : chain) if (c.hostName.equals(s.hostName)) { present = true; break; }
            if (!present) chain.add(s);
        }
        return chain;
    }
}
