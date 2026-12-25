package com.moinul.vexlo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Edits a decoded .ovpn config: protocol + DNS. Pure Java (unit-testable). */
public final class ConfigEditor {
    private ConfigEditor() {}

    public static final String[] ADGUARD_DNS = {"94.140.14.14", "94.140.15.15"};

    /**
     * @param proto "auto" (keep server default), "udp" or "tcp"
     * @param dnsServers DNS servers to force via dhcp-option, or null/empty to keep server DNS
     */
    public static String apply(String ovpn, String proto, List<String> dnsServers) {
        if (ovpn == null) return "";
        boolean setProto = proto != null && (proto.equalsIgnoreCase("udp") || proto.equalsIgnoreCase("tcp"));
        boolean setDns = dnsServers != null && !dnsServers.isEmpty();
        List<String> out = new ArrayList<>();
        boolean protoWritten = false;
        boolean inBlock = false; // inside <ca>/<cert>/<key> — never touch
        for (String line : ovpn.split("\\r?\\n", -1)) {
            String t = line.trim().toLowerCase(Locale.US);
            if (t.startsWith("<ca>") || t.startsWith("<cert>") || t.startsWith("<key>")
                    || t.startsWith("<tls-crypt>") || t.startsWith("<tls-auth>")) inBlock = true;
            if (!inBlock && setProto && (t.startsWith("proto ") || t.equals("proto"))) {
                if (!protoWritten) { out.add("proto " + proto.toLowerCase(Locale.US)); protoWritten = true; }
                continue;
            }
            if (!inBlock && setDns && t.startsWith("dhcp-option dns")) continue; // replaced below
            out.add(line);
            if (t.startsWith("</ca>") || t.startsWith("</cert>") || t.startsWith("</key>")
                    || t.startsWith("</tls-crypt>") || t.startsWith("</tls-auth>")) inBlock = false;
        }
        StringBuilder sb = new StringBuilder(String.join("\n", out));
        if (setProto && !protoWritten) sb.append("\nproto ").append(proto.toLowerCase(Locale.US));
        if (setDns) {
            for (String dns : dnsServers) {
                if (isValidIpv4(dns)) sb.append("\ndhcp-option DNS ").append(dns.trim());
            }
        }
        sb.append("\n");
        return sb.toString();
    }

    /** Protocol declared in the config ("udp"/"tcp"/"" if absent). */
    public static String declaredProto(String ovpn) {
        if (ovpn == null) return "";
        for (String line : ovpn.split("\\r?\\n")) {
            String t = line.trim().toLowerCase(Locale.US);
            if (t.startsWith("proto ")) return t.substring(6).trim().split("\\s+")[0];
        }
        return "";
    }

    public static boolean isValidIpv4(String s) {
        if (s == null) return false;
        String[] parts = s.trim().split("\\.");
        if (parts.length != 4) return false;
        for (String p : parts) {
            if (p.isEmpty() || p.length() > 3) return false;
            for (char c : p.toCharArray()) if (!Character.isDigit(c)) return false;
            int v;
            try { v = Integer.parseInt(p); } catch (NumberFormatException e) { return false; }
            if (v < 0 || v > 255) return false;
        }
        return true;
    }
}
