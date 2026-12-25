package com.moinul.vexlo;

import static org.junit.Assert.*;
import org.junit.Test;
import java.util.Arrays;
import java.util.List;

public class VexloUnitTest {
    private static final String CFG = repeat("QUJD", 60); // 240 chars fake base64
    private static String repeat(String s, int n) { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(s); return b.toString(); }

    private static String row(String host, String score, String ping, String speed,
                              String country, String code, String message) {
        return host + ",1.2.3.4," + score + "," + ping + "," + speed + "," + country + "," + code
                + ",10,12345,999,888,2weeks,Some Operator," + message + "," + CFG;
    }

    @Test public void parsesCsvWithCommasInMessage() {
        String csv = "*vpn_servers\n"
                + "#HostName,IP,Score,Ping,Speed,CountryLong,CountryShort,NumVpnSessions,Uptime,TotalUsers,TotalTraffic,LogType,Operator,Message,OpenVPN_ConfigData_Base64\n"
                + row("public-vpn-1", "1000", "20", "50000000", "Japan", "JP", "Hello, world, this has commas") + "\n"
                + row("public-vpn-2", "2000", "5", "90000000", "South Korea", "KR", "") + "\n"
                + "garbage line without enough fields\n";
        List<Server> servers = Server.parseCsv(csv);
        assertEquals(2, servers.size());
        assertEquals("public-vpn-1", servers.get(0).hostName);
        assertEquals("Hello, world, this has commas", servers.get(0).message);
        assertEquals(CFG, servers.get(0).configBase64);
        assertEquals("JP", servers.get(0).countryShort);
        assertEquals(20, servers.get(0).pingMs);
        assertEquals(50.0, servers.get(0).speedMbps(), 0.001);
    }

    @Test public void sortingByScorePingSpeed() {
        List<Server> in = Server.parseCsv(
                row("a", "100", "50", "10000000", "Japan", "JP", "") + "\n"
              + row("b", "300", "10", "30000000", "Japan", "JP", "") + "\n"
              + row("c", "200", "-1", "20000000", "Canada", "CA", "") + "\n");
        assertEquals("b", Server.sorted(in, Server.Sort.SCORE).get(0).hostName);
        List<Server> byPing = Server.sorted(in, Server.Sort.PING);
        assertEquals("b", byPing.get(0).hostName);
        assertEquals("c", byPing.get(2).hostName); // unknown ping last
        assertEquals("b", Server.sorted(in, Server.Sort.SPEED).get(0).hostName);
    }

    @Test public void fallbackPrefersSameCountry() {
        List<Server> in = Server.parseCsv(
                row("jp-low", "100", "50", "10000000", "Japan", "JP", "") + "\n"
              + row("kr-high", "999", "10", "30000000", "South Korea", "KR", "") + "\n"
              + row("jp-high", "500", "10", "30000000", "Japan", "JP", "") + "\n");
        Server first = in.get(0);
        List<Server> chain = Server.fallbackChain(in, first, 3);
        assertEquals(3, chain.size());
        assertEquals("jp-low", chain.get(0).hostName);
        assertEquals("jp-high", chain.get(1).hostName); // same country before higher-scored KR
        assertEquals("kr-high", chain.get(2).hostName);
    }

    @Test public void flagEmoji() {
        assertEquals("\uD83C\uDDEF\uD83C\uDDF5", Server.flagEmoji("JP"));
        assertEquals("\uD83C\uDDE7\uD83C\uDDE9", Server.flagEmoji("bd"));
        assertEquals("\uD83C\uDF10", Server.flagEmoji(""));
        assertEquals("\uD83C\uDF10", Server.flagEmoji(null));
        assertEquals("\uD83C\uDF10", Server.flagEmoji("J1"));
    }

    @Test public void configProtoAndDnsRewrite() {
        String ovpn = "client\ndev tun\nproto tcp\nremote 1.2.3.4 443\ndhcp-option DNS 8.8.8.8\n<ca>\nproto udp\n</ca>\n";
        String out = ConfigEditor.apply(ovpn, "udp", Arrays.asList("94.140.14.14", "94.140.15.15"));
        assertTrue(out.contains("\nproto udp\n"));
        assertFalse(out.contains("proto tcp"));
        assertFalse(out.contains("8.8.8.8"));
        assertTrue(out.contains("dhcp-option DNS 94.140.14.14"));
        assertTrue(out.contains("dhcp-option DNS 94.140.15.15"));
        // inside <ca> untouched: still exactly the original block content present once as-is
        assertTrue(out.contains("<ca>\nproto udp\n</ca>"));
    }

    @Test public void configAutoKeepsProtoAndDns() {
        String ovpn = "client\nproto tcp\ndhcp-option DNS 1.1.1.1\n";
        String out = ConfigEditor.apply(ovpn, "auto", null);
        assertTrue(out.contains("proto tcp"));
        assertTrue(out.contains("dhcp-option DNS 1.1.1.1"));
        assertEquals("tcp", ConfigEditor.declaredProto(ovpn));
    }

    @Test public void ipv4Validation() {
        assertTrue(ConfigEditor.isValidIpv4("94.140.14.14"));
        assertTrue(ConfigEditor.isValidIpv4(" 1.1.1.1 "));
        assertFalse(ConfigEditor.isValidIpv4("999.1.1.1"));
        assertFalse(ConfigEditor.isValidIpv4("1.1.1"));
        assertFalse(ConfigEditor.isValidIpv4("dns.example.com"));
        assertFalse(ConfigEditor.isValidIpv4(""));
        assertFalse(ConfigEditor.isValidIpv4(null));
    }
}
