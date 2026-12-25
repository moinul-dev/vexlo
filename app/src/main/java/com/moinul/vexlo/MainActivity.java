package com.moinul.vexlo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.TrafficStats;
import android.net.VpnService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.tim.basevpn.connection.VpnServiceConnection;
import com.tim.basevpn.state.ConnectionState;
import com.tim.openvpn.OpenVPNConfigParser;
import com.tim.openvpn.configuration.OpenVPNConfig;
import com.tim.openvpn.service.OpenVPNService;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import kotlin.Unit;
import kotlinx.coroutines.CoroutineScopeKt;

/**
 * Vexlo — free VPN using public VPNGate volunteer relays.
 * No account, no ads, no analytics. Status always reflects the real
 * OpenVPN connection state; "Connected" is shown only on CONNECTED.
 */
public final class MainActivity extends Activity {
    // Palette: deep navy + teal/lime (own identity)
    static final int BG = Color.rgb(8, 17, 32);
    static final int CARD = Color.rgb(16, 29, 51);
    static final int CARD2 = Color.rgb(21, 38, 66);
    static final int TEAL = Color.rgb(45, 226, 196);
    static final int LIME = Color.rgb(184, 241, 53);
    static final int TEXT = Color.rgb(238, 245, 255);
    static final int MUTED = Color.rgb(148, 170, 199);
    static final int AMBER = Color.rgb(255, 183, 77);
    static final int RED = Color.rgb(255, 107, 107);

    private static final int REQ_VPN = 1001;
    private static final int REQ_NOTIF = 1002;
    private static final long CONNECT_TIMEOUT_MS = 25_000;
    private static final int MAX_ATTEMPTS = 3;

    private SharedPreferences prefs;
    private SessionStore sessionStore;
    private VpnGateClient gateClient;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private List<Server> servers = new ArrayList<>();
    private Server selected;
    private Server.Sort sortMode = Server.Sort.SCORE;
    private String searchQuery = "";
    private boolean favouritesOnly = false;
    private String listError;
    private long listFetchedAt;

    private VpnServiceConnection connection;
    private ConnectionState state = ConnectionState.IDLE;
    private List<Server> attemptChain = new ArrayList<>();
    private int attemptIndex = 0;
    private boolean userStop = false;
    private boolean attemptInFlight = false;
    private Server activeServer;
    private long sessionStartMs = 0;
    private long baseRx = 0, baseTx = 0, lastRx = 0, lastTx = 0, lastTickMs = 0;
    private long sessionDown = 0, sessionUp = 0;

    // Home views
    private TextView statusText, statusSub, timerText, speedText, totalsText, exitText;
    private TextView selectedTitle, selectedSub, errorText;
    private Button powerBtn;
    private SpeedGraphView graph;
    // Locations views
    private TextView locationsHeader, locationsError;
    private ListView serverList;
    private ArrayAdapter<Server> serverAdapter;
    private final List<Server> visibleServers = new ArrayList<>();
    // Insights views
    private LinearLayout insightsBody;
    private TextView speedTestResult;
    private Button speedTestBtn;
    // Nav
    private final List<View> pages = new ArrayList<>();
    private final List<TextView> navItems = new ArrayList<>();
    private int currentPage = 0;
    private boolean autoConnectDone = false;

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("vexlo", MODE_PRIVATE);
        sessionStore = new SessionStore(this);
        gateClient = new VpnGateClient(this);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        }
        setContentView(buildUi());
        // Cache first (instant), then refresh from VPNGate.
        VpnGateClient.Result cache = gateClient.loadCache();
        if (!cache.servers.isEmpty()) {
            servers = cache.servers;
            listFetchedAt = cache.fetchedAtMs;
            afterServersLoaded(false);
        }
        refreshServers();
    }

    // ------------------------------------------------------------------ UI build
    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView tv(String text, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, float radiusDp, int strokeColor, int strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp((int) radiusDp));
        if (strokeDp > 0) d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(rounded(CARD, 18, Color.argb(40, 255, 255, 255), 1));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), dp(8), dp(16), dp(8));
        c.setLayoutParams(lp);
        return c;
    }

    private Button pillButton(String label, int bg, int fg) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setAllCaps(false);
        b.setBackground(rounded(bg, 24, 0, 0));
        b.setPadding(dp(18), dp(10), dp(18), dp(10));
        return b;
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        FrameLayout content = new FrameLayout(this);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        pages.add(buildHomePage());
        pages.add(buildLocationsPage());
        pages.add(buildInsightsPage());
        pages.add(buildSettingsPage());
        for (View p : pages) content.addView(p);
        root.addView(content);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.rgb(11, 22, 40));
        nav.setPadding(dp(8), dp(10), dp(8), dp(14));
        String[] labels = {"Home", "Locations", "Insights", "Settings"};
        String[] icons = {"⌂", "◎", "▦", "⚙"};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView item = tv(icons[i] + "\n" + labels[i], 12, MUTED, false);
            item.setGravity(Gravity.CENTER);
            item.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            item.setOnClickListener(v -> showPage(idx));
            navItems.add(item);
            nav.addView(item);
        }
        root.addView(nav);
        showPage(0);
        return root;
    }

    private void showPage(int idx) {
        currentPage = idx;
        for (int i = 0; i < pages.size(); i++) pages.get(i).setVisibility(i == idx ? View.VISIBLE : View.GONE);
        for (int i = 0; i < navItems.size(); i++) {
            navItems.get(i).setTextColor(i == idx ? TEAL : MUTED);
            navItems.get(i).setTypeface(i == idx ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        if (idx == 2) refreshInsights();
    }

    private ScrollView scrollPage(LinearLayout inner) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(inner);
        return s;
    }

    private LinearLayout pageColumn() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, dp(20), 0, dp(24));
        return l;
    }

    private TextView pageTitle(String title, String sub) {
        TextView t = tv(title, 26, TEXT, true);
        t.setPadding(dp(20), 0, dp(20), dp(2));
        if (sub != null) {
            // caller adds sub separately; kept simple
        }
        return t;
    }

    private View buildHomePage() {
        LinearLayout col = pageColumn();
        TextView brand = tv("VEXLO", 30, TEXT, true);
        brand.setPadding(dp(20), 0, dp(20), 0);
        col.addView(brand);
        TextView tag = tv("Free VPN · public volunteer relays · no account, no ads", 13, MUTED, false);
        tag.setPadding(dp(20), dp(2), dp(20), dp(10));
        col.addView(tag);

        // Selected server card
        LinearLayout sel = card();
        TextView selLabel = tv("SELECTED SERVER", 11, MUTED, true);
        sel.addView(selLabel);
        selectedTitle = tv("Loading servers…", 20, TEXT, true);
        selectedTitle.setPadding(0, dp(4), 0, 0);
        sel.addView(selectedTitle);
        selectedSub = tv("", 13, MUTED, false);
        sel.addView(selectedSub);
        Button changeBtn = pillButton("Change location", CARD2, TEAL);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cbLp.setMargins(0, dp(10), 0, 0);
        changeBtn.setLayoutParams(cbLp);
        changeBtn.setOnClickListener(v -> showPage(1));
        sel.addView(changeBtn);
        col.addView(sel);

        // Power button + status
        LinearLayout powerWrap = new LinearLayout(this);
        powerWrap.setOrientation(LinearLayout.VERTICAL);
        powerWrap.setGravity(Gravity.CENTER_HORIZONTAL);
        powerWrap.setPadding(0, dp(18), 0, dp(6));
        powerBtn = new Button(this);
        powerBtn.setText("⏻");
        powerBtn.setTextSize(54);
        powerBtn.setTextColor(MUTED);
        int size = dp(168);
        powerBtn.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        powerBtn.setBackground(rounded(CARD, 84, MUTED, 3));
        powerBtn.setOnClickListener(v -> onPowerTap());
        powerWrap.addView(powerBtn);
        statusText = tv("Not connected", 22, TEXT, true);
        statusText.setGravity(Gravity.CENTER);
        statusText.setPadding(0, dp(16), 0, 0);
        powerWrap.addView(statusText);
        statusSub = tv("Tap the power button to connect", 13, MUTED, false);
        statusSub.setGravity(Gravity.CENTER);
        powerWrap.addView(statusSub);
        timerText = tv("00:00", 15, TEAL, true);
        timerText.setGravity(Gravity.CENTER);
        timerText.setPadding(0, dp(6), 0, 0);
        powerWrap.addView(timerText);
        col.addView(powerWrap);

        errorText = tv("", 13, RED, false);
        errorText.setGravity(Gravity.CENTER);
        errorText.setPadding(dp(24), dp(4), dp(24), 0);
        errorText.setVisibility(View.GONE);
        col.addView(errorText);

        // Live traffic card
        LinearLayout traffic = card();
        traffic.addView(tv("LIVE TRAFFIC (THIS DEVICE)", 11, MUTED, true));
        speedText = tv("↓ 0 B/s    ↑ 0 B/s", 17, TEXT, true);
        speedText.setPadding(0, dp(6), 0, dp(4));
        traffic.addView(speedText);
        graph = new SpeedGraphView(this);
        graph.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(72)));
        traffic.addView(graph);
        totalsText = tv("Session: ↓ 0 B · ↑ 0 B", 13, MUTED, false);
        totalsText.setPadding(0, dp(6), 0, 0);
        traffic.addView(totalsText);
        exitText = tv("Exit IP: —", 13, MUTED, false);
        traffic.addView(exitText);
        col.addView(traffic);

        TextView honesty = tv("Servers are free public relays run by VPNGate volunteers. "
                + "Speed and availability vary, and the relay operator can see your traffic "
                + "metadata — Vexlo makes no \"no-logs\" claim for them. The app itself has "
                + "no account, no ads and no analytics.", 12, MUTED, false);
        honesty.setPadding(dp(20), dp(10), dp(20), 0);
        col.addView(honesty);
        return scrollPage(col);
    }

    private View buildLocationsPage() {
        LinearLayout col = pageColumn();
        col.addView(pageTitle("Locations", null));
        locationsHeader = tv("Loading…", 13, MUTED, false);
        locationsHeader.setPadding(dp(20), 0, dp(20), dp(8));
        col.addView(locationsHeader);

        EditText search = new EditText(this);
        search.setHint("Search country or server");
        search.setHintTextColor(MUTED);
        search.setTextColor(TEXT);
        search.setBackground(rounded(CARD, 14, Color.argb(40, 255, 255, 255), 1));
        search.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sLp.setMargins(dp(16), 0, dp(16), dp(8));
        search.setLayoutParams(sLp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                searchQuery = s.toString().trim().toLowerCase(Locale.US);
                refreshServerList();
            }
            public void afterTextChanged(Editable s) {}
        });
        col.addView(search);

        LinearLayout sortRow = new LinearLayout(this);
        sortRow.setOrientation(LinearLayout.HORIZONTAL);
        sortRow.setPadding(dp(16), 0, dp(16), dp(8));
        sortRow.addView(sortChip("Best score", Server.Sort.SCORE));
        sortRow.addView(sortChip("Lowest ping", Server.Sort.PING));
        sortRow.addView(sortChip("Fastest", Server.Sort.SPEED));
        Button favChip = pillButton("★ Favourites", CARD, MUTED);
        favChip.setOnClickListener(v -> {
            favouritesOnly = !favouritesOnly;
            favChip.setTextColor(favouritesOnly ? LIME : MUTED);
            refreshServerList();
        });
        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fLp.setMargins(dp(8), 0, 0, 0);
        favChip.setLayoutParams(fLp);
        sortRow.addView(favChip);
        col.addView(sortRow);

        locationsError = tv("", 13, AMBER, false);
        locationsError.setPadding(dp(20), 0, dp(20), dp(8));
        locationsError.setVisibility(View.GONE);
        col.addView(locationsError);

        serverList = new ListView(this);
        serverList.setDivider(null);
        serverList.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        serverAdapter = new ArrayAdapter<Server>(this, 0, visibleServers) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                return serverRow(getItem(position));
            }
        };
        serverList.setAdapter(serverAdapter);
        col.addView(serverList);

        Button refresh = pillButton("↻  Refresh server list", TEAL, Color.rgb(4, 26, 22));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.setMargins(dp(16), dp(10), dp(16), 0);
        refresh.setLayoutParams(rLp);
        refresh.setOnClickListener(v -> { toast("Refreshing from VPNGate…"); refreshServers(); });
        col.addView(refresh);
        return col;
    }

    private Button sortChip(String label, Server.Sort mode) {
        Button b = pillButton(label, CARD, sortMode == mode ? TEAL : MUTED);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(8), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(v -> { sortMode = mode; refreshServerList(); });
        return b;
    }

    private View serverRow(Server s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        boolean isSel = selected != null && s.hostName.equals(selected.hostName);
        row.setBackground(rounded(isSel ? CARD2 : CARD, 16, isSel ? TEAL : Color.argb(30, 255, 255, 255), isSel ? 2 : 1));
        row.setPadding(dp(16), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), dp(4), dp(16), dp(4));
        row.setLayoutParams(lp);

        TextView flag = tv(s.flagEmoji(), 26, TEXT, false);
        row.addView(flag);
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(dp(12), 0, dp(8), 0);
        mid.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        mid.addView(tv(s.countryLong + (isSel ? "  ✓" : ""), 16, TEXT, true));
        String ping = s.pingMs >= 0 ? s.pingMs + " ms" : "ping —";
        mid.addView(tv(s.hostName + " · " + ping + " · "
                + String.format(Locale.US, "%.0f Mbps", s.speedMbps())
                + " · " + s.sessions + " online", 12, MUTED, false));
        row.addView(mid);

        TextView star = tv(isFavourite(s) ? "★" : "☆", 24, isFavourite(s) ? LIME : MUTED, false);
        star.setPadding(dp(8), dp(4), dp(8), dp(4));
        star.setOnClickListener(v -> { toggleFavourite(s); refreshServerList(); });
        row.addView(star);

        row.setOnClickListener(v -> {
            selected = s;
            prefs.edit().putString("selectedHost", s.hostName).apply();
            updateSelectedCard();
            refreshServerList();
            toast("Selected " + s.countryLong + " · " + s.hostName);
            showPage(0);
        });
        return row;
    }

    private View buildInsightsPage() {
        LinearLayout col = pageColumn();
        col.addView(pageTitle("Insights", null));
        insightsBody = new LinearLayout(this);
        insightsBody.setOrientation(LinearLayout.VERTICAL);
        col.addView(insightsBody);

        LinearLayout speedCard = card();
        speedCard.addView(tv("SPEED TEST", 11, MUTED, true));
        TextView note = tv("Downloads a 10 MB test file from Cloudflare and measures it. "
                + "If the VPN is connected, this measures your VPN speed. Download only.", 13, MUTED, false);
        note.setPadding(0, dp(6), 0, dp(10));
        speedCard.addView(note);
        speedTestResult = tv("Not run yet", 18, TEXT, true);
        speedCard.addView(speedTestResult);
        speedTestBtn = pillButton("Run speed test", TEAL, Color.rgb(4, 26, 22));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.setMargins(0, dp(12), 0, 0);
        speedTestBtn.setLayoutParams(bLp);
        speedTestBtn.setOnClickListener(v -> runSpeedTest());
        speedCard.addView(speedTestBtn);
        col.addView(speedCard);
        return scrollPage(col);
    }

    private void refreshInsights() {
        if (insightsBody == null) return;
        insightsBody.removeAllViews();
        List<SessionStore.Session> history = sessionStore.load();
        long todayDown = 0, todayUp = 0, totalDown = 0, totalUp = 0, totalSec = 0;
        for (SessionStore.Session s : history) {
            totalDown += s.downBytes; totalUp += s.upBytes; totalSec += s.durationSec;
            if (SessionStore.isToday(s.startMs)) { todayDown += s.downBytes; todayUp += s.upBytes; }
        }
        LinearLayout usage = card();
        usage.addView(tv("DATA USAGE (THIS DEVICE, VPN SESSIONS)", 11, MUTED, true));
        usage.addView(bigLine("Today", "↓ " + SessionStore.fmtBytes(todayDown) + "   ↑ " + SessionStore.fmtBytes(todayUp)));
        usage.addView(bigLine("All time", "↓ " + SessionStore.fmtBytes(totalDown) + "   ↑ " + SessionStore.fmtBytes(totalUp)));
        usage.addView(bigLine("Sessions", history.size() + "  ·  total time " + SessionStore.fmtDuration(totalSec)));
        insightsBody.addView(usage);

        LinearLayout hist = card();
        hist.addView(tv("SESSION HISTORY", 11, MUTED, true));
        if (history.isEmpty()) {
            TextView empty = tv("No sessions yet. Connect once and your history will appear here.", 13, MUTED, false);
            empty.setPadding(0, dp(8), 0, 0);
            hist.addView(empty);
        } else {
            int shown = 0;
            for (SessionStore.Session s : history) {
                if (shown++ >= 30) break;
                TextView line = tv(SessionStore.fmtDate(s.startMs) + "  ·  " + s.server + "\n"
                        + SessionStore.fmtDuration(s.durationSec) + "  ·  ↓ " + SessionStore.fmtBytes(s.downBytes)
                        + "  ·  ↑ " + SessionStore.fmtBytes(s.upBytes), 13, TEXT, false);
                line.setPadding(0, dp(10), 0, 0);
                hist.addView(line);
            }
            Button clear = pillButton("Clear history", CARD2, RED);
            LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cLp.setMargins(0, dp(14), 0, 0);
            clear.setLayoutParams(cLp);
            clear.setOnClickListener(v -> { sessionStore.clear(); refreshInsights(); toast("History cleared"); });
            hist.addView(clear);
        }
        insightsBody.addView(hist);
    }

    private TextView bigLine(String label, String value) {
        TextView t = tv(label + ":   " + value, 16, TEXT, false);
        t.setPadding(0, dp(8), 0, 0);
        return t;
    }

    private View buildSettingsPage() {
        LinearLayout col = pageColumn();
        col.addView(pageTitle("Settings", null));

        // DNS card
        LinearLayout dns = card();
        dns.addView(tv("DNS & AD BLOCKING", 11, MUTED, true));
        Switch adBlock = switchRow(dns, "Ad-blocking DNS (AdGuard)",
                "Uses 94.140.14.14 / 94.140.15.15 inside the tunnel. Applies on next connect.");
        adBlock.setChecked(prefs.getBoolean("adBlockDns", false));
        adBlock.setOnCheckedChangeListener((b, checked) ->
                prefs.edit().putBoolean("adBlockDns", checked).apply());
        TextView customLabel = tv("Custom DNS (optional, overrides ad-blocking DNS)", 13, TEXT, false);
        customLabel.setPadding(0, dp(14), 0, dp(6));
        dns.addView(customLabel);
        LinearLayout dnsRow = new LinearLayout(this);
        dnsRow.setOrientation(LinearLayout.HORIZONTAL);
        EditText customDns = new EditText(this);
        customDns.setHint("e.g. 1.1.1.1");
        customDns.setHintTextColor(MUTED);
        customDns.setTextColor(TEXT);
        customDns.setText(prefs.getString("customDns", ""));
        customDns.setBackground(rounded(CARD2, 12, Color.argb(40, 255, 255, 255), 1));
        customDns.setPadding(dp(14), dp(10), dp(14), dp(10));
        customDns.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        dnsRow.addView(customDns);
        Button saveDns = pillButton("Save", TEAL, Color.rgb(4, 26, 22));
        LinearLayout.LayoutParams sdLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sdLp.setMargins(dp(10), 0, 0, 0);
        saveDns.setLayoutParams(sdLp);
        saveDns.setOnClickListener(v -> {
            String value = customDns.getText().toString().trim();
            if (!value.isEmpty() && !ConfigEditor.isValidIpv4(value)) {
                toast("That is not a valid IPv4 DNS address");
                return;
            }
            prefs.edit().putString("customDns", value).apply();
            toast(value.isEmpty() ? "Custom DNS cleared" : "Custom DNS saved — applies on next connect");
        });
        dnsRow.addView(saveDns);
        dns.addView(dnsRow);
        col.addView(dns);

        // Protocol card
        LinearLayout proto = card();
        proto.addView(tv("PROTOCOL", 11, MUTED, true));
        TextView protoNote = tv("Auto keeps each server's own setting (recommended — most VPNGate "
                + "relays listen on one protocol only, so forcing the other can fail to connect). "
                + "Applies on next connect.", 13, MUTED, false);
        protoNote.setPadding(0, dp(6), 0, dp(8));
        proto.addView(protoNote);
        RadioGroup group = new RadioGroup(this);
        String current = prefs.getString("protocol", "auto");
        String[][] options = {{"auto", "Auto (server default)"}, {"udp", "UDP"}, {"tcp", "TCP"}};
        for (String[] opt : options) {
            RadioButton rb = new RadioButton(this);
            rb.setText(opt[1]);
            rb.setTextColor(TEXT);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(TEAL));
            rb.setChecked(opt[0].equals(current));
            rb.setOnClickListener(v -> {
                prefs.edit().putString("protocol", opt[0]).apply();
                updateSelectedCard();
            });
            group.addView(rb);
        }
        proto.addView(group);
        col.addView(proto);

        // Split tunneling + auto-connect + kill switch
        LinearLayout conn = card();
        conn.addView(tv("CONNECTION", 11, MUTED, true));
        Switch auto = switchRow(conn, "Auto-connect on launch",
                "Connects to your selected server when the app opens.");
        auto.setChecked(prefs.getBoolean("autoConnect", false));
        auto.setOnCheckedChangeListener((b, checked) ->
                prefs.edit().putBoolean("autoConnect", checked).apply());
        Button split = pillButton("Split tunneling — choose bypass apps", CARD2, TEAL);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spLp.setMargins(0, dp(14), 0, 0);
        split.setLayoutParams(spLp);
        split.setOnClickListener(v -> showSplitTunnelingDialog());
        conn.addView(split);
        TextView splitNote = tv("Checked apps bypass the VPN and use your normal connection. "
                + "Applies on next connect.", 12, MUTED, false);
        splitNote.setPadding(0, dp(8), 0, 0);
        conn.addView(splitNote);
        Button kill = pillButton("Kill switch — Android VPN settings", CARD2, TEAL);
        LinearLayout.LayoutParams kLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        kLp.setMargins(0, dp(14), 0, 0);
        kill.setLayoutParams(kLp);
        kill.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_VPN_SETTINGS)); }
            catch (Exception e) { toast("Could not open Android VPN settings"); }
        });
        conn.addView(kill);
        TextView killNote = tv("Android controls the kill switch: open VPN settings, tap Vexlo, "
                + "and enable \"Always-on VPN\" + \"Block connections without VPN\". "
                + "Note: Vexlo's OpenVPN library does not support always-on mode, so Android "
                + "may not offer it — if it doesn't, traffic is not blocked when the VPN drops.", 12, MUTED, false);
        killNote.setPadding(0, dp(8), 0, 0);
        conn.addView(killNote);
        col.addView(conn);

        // About card
        LinearLayout about = card();
        about.addView(tv("ABOUT & PRIVACY", 11, MUTED, true));
        TextView aboutText = tv("Vexlo 1.0 — free VPN by Moinul Islam.\n\n"
                + "• Servers are free public relays from VPNGate (vpngate.net), run by volunteers "
                + "worldwide. They are not Vexlo servers.\n"
                + "• The relay operator can see your traffic metadata and unencrypted traffic. "
                + "VPNGate relays keep logs (each server shows its log policy on vpngate.net). "
                + "Vexlo makes no \"no-logs\" claim.\n"
                + "• The app itself: no account, no ads, no analytics, no tracking. Session "
                + "history and settings stay on your phone.\n"
                + "• Your IP address is sent to VPNGate to download the server list, and to "
                + "api.ipify.org to show your exit IP. The speed test downloads from Cloudflare.\n"
                + "• OpenVPN engine: tim06/VPNProtocols library (Apache License 2.0), "
                + "based on OpenVPN. Server list © VPNGate / SoftEther project.\n"
                + "• Privacy policy: https://vexlo.pages.dev/privacy", 13, MUTED, false);
        aboutText.setPadding(0, dp(8), 0, 0);
        about.addView(aboutText);
        col.addView(about);
        return scrollPage(col);
    }

    private Switch switchRow(LinearLayout parent, String title, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, 0);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        texts.addView(tv(title, 15, TEXT, false));
        texts.addView(tv(sub, 12, MUTED, false));
        row.addView(texts);
        Switch sw = new Switch(this);
        row.addView(sw);
        parent.addView(row);
        return sw;
    }

    private void showSplitTunnelingDialog() {
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = getPackageManager().queryIntentActivities(intent, 0);
        // Dedupe by package, sort by label
        java.util.Map<String, String> byPkg = new java.util.TreeMap<>();
        for (ResolveInfo ri : apps) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(getPackageName())) continue;
            byPkg.put(pkg, String.valueOf(ri.loadLabel(getPackageManager())));
        }
        List<String> pkgs = new ArrayList<>(byPkg.keySet());
        pkgs.sort((a, b) -> byPkg.get(a).compareToIgnoreCase(byPkg.get(b)));
        CharSequence[] labels = new CharSequence[pkgs.size()];
        boolean[] checked = new boolean[pkgs.size()];
        Set<String> excluded = new HashSet<>(prefs.getStringSet("excludedApps", new HashSet<>()));
        for (int i = 0; i < pkgs.size(); i++) {
            labels[i] = byPkg.get(pkgs.get(i));
            checked[i] = excluded.contains(pkgs.get(i));
        }
        new AlertDialog.Builder(this)
                .setTitle("Apps that bypass the VPN")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Save", (dialog, which) -> {
                    Set<String> result = new HashSet<>();
                    for (int i = 0; i < pkgs.size(); i++) if (checked[i]) result.add(pkgs.get(i));
                    prefs.edit().putStringSet("excludedApps", result).apply();
                    toast(result.size() + " app(s) will bypass the VPN");
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    // ------------------------------------------------------------- server list
    private void refreshServers() {
        new Thread(() -> {
            VpnGateClient.Result result = gateClient.fetch();
            ui.post(() -> {
                if (!result.servers.isEmpty()) {
                    servers = result.servers;
                    listFetchedAt = result.fetchedAtMs;
                }
                listError = result.error;
                afterServersLoaded(true);
            });
        }).start();
    }

    private void afterServersLoaded(boolean fromFetch) {
        if (selected == null || findServer(selected.hostName) == null) {
            String saved = prefs.getString("selectedHost", null);
            Server found = saved != null ? findServer(saved) : null;
            if (found == null && !servers.isEmpty()) found = Server.sorted(servers, Server.Sort.SCORE).get(0);
            selected = found;
        } else {
            selected = findServer(selected.hostName);
        }
        updateSelectedCard();
        refreshServerList();
        if (fromFetch && !autoConnectDone) {
            autoConnectDone = true;
            if (prefs.getBoolean("autoConnect", false) && selected != null
                    && state != ConnectionState.CONNECTED && state != ConnectionState.CONNECTING) {
                startConnectFlow();
            }
        }
    }

    private Server findServer(String host) {
        for (Server s : servers) if (s.hostName.equals(host)) return s;
        return null;
    }

    private void updateSelectedCard() {
        if (selected == null) {
            selectedTitle.setText(servers.isEmpty() ? "No servers yet" : "Pick a server");
            selectedSub.setText(listError != null ? listError
                    : "Tap Refresh in Locations to download the free server list.");
            return;
        }
        selectedTitle.setText(selected.flagEmoji() + "  " + selected.countryLong);
        String proto = prefs.getString("protocol", "auto");
        selectedSub.setText(selected.hostName + " · " + selected.ip
                + " · " + ("auto".equals(proto) ? "Auto protocol" : proto.toUpperCase(Locale.US))
                + (selected.pingMs >= 0 ? " · " + selected.pingMs + " ms" : ""));
    }

    private void refreshServerList() {
        visibleServers.clear();
        Set<String> favs = prefs.getStringSet("favourites", new HashSet<>());
        List<Server> sorted = Server.sorted(servers, sortMode);
        // Favourites pinned first, keeping chosen sort inside each group
        List<Server> ordered = new ArrayList<>();
        for (Server s : sorted) if (favs.contains(s.hostName)) ordered.add(s);
        for (Server s : sorted) if (!favs.contains(s.hostName)) ordered.add(s);
        for (Server s : ordered) {
            if (favouritesOnly && !favs.contains(s.hostName)) continue;
            if (!searchQuery.isEmpty()
                    && !s.countryLong.toLowerCase(Locale.US).contains(searchQuery)
                    && !s.hostName.toLowerCase(Locale.US).contains(searchQuery)
                    && !s.countryShort.toLowerCase(Locale.US).equals(searchQuery)) continue;
            visibleServers.add(s);
        }
        if (serverAdapter != null) serverAdapter.notifyDataSetChanged();
        Set<String> countries = new HashSet<>();
        for (Server s : servers) countries.add(s.countryShort);
        String when = listFetchedAt > 0
                ? " · updated " + SessionStore.fmtDate(listFetchedAt) : "";
        locationsHeader.setText(servers.isEmpty()
                ? "No servers downloaded yet"
                : servers.size() + " free servers · " + countries.size() + " countries" + when
                        + "\nVolunteer relays via VPNGate — availability changes often.");
        if (listError != null) {
            locationsError.setText("⚠ " + listError);
            locationsError.setVisibility(View.VISIBLE);
        } else {
            locationsError.setVisibility(View.GONE);
        }
    }

    private boolean isFavourite(Server s) {
        return prefs.getStringSet("favourites", new HashSet<>()).contains(s.hostName);
    }

    private void toggleFavourite(Server s) {
        Set<String> favs = new HashSet<>(prefs.getStringSet("favourites", new HashSet<>()));
        if (!favs.remove(s.hostName)) favs.add(s.hostName);
        prefs.edit().putStringSet("favourites", favs).apply();
    }

    // ------------------------------------------------------------- connection
    private void onPowerTap() {
        if (state == ConnectionState.CONNECTED || state == ConnectionState.CONNECTING
                || attemptInFlight) {
            userStop = true;
            attemptInFlight = false;
            ui.removeCallbacks(connectTimeout);
            setStatus("Disconnecting…", "Stopping the VPN tunnel", AMBER);
            if (connection != null) {
                connection.stop();
                ui.postDelayed(() -> { if (connection != null) connection.stopServiceIfNeed(true); }, 900);
            }
            return;
        }
        if (selected == null) {
            toast(servers.isEmpty()
                    ? "No servers yet — check your connection and tap Refresh in Locations"
                    : "Pick a server in Locations first");
            showPage(1);
            return;
        }
        startConnectFlow();
    }

    private void startConnectFlow() {
        Intent prepare = VpnService.prepare(this);
        if (prepare != null) {
            startActivityForResult(prepare, REQ_VPN);
        } else {
            beginAttempts();
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_VPN) {
            if (resultCode == RESULT_OK) beginAttempts();
            else showError("VPN permission was not granted, so Vexlo cannot connect.");
        }
    }

    private void beginAttempts() {
        if (selected == null) return;
        userStop = false;
        attemptChain = Server.fallbackChain(servers, selected, MAX_ATTEMPTS);
        attemptIndex = 0;
        hideError();
        startAttempt();
    }

    private void ensureConnection() {
        if (connection != null) return;
        connection = new VpnServiceConnection(
                getApplicationContext(),
                OpenVPNService.class,
                s -> { ui.post(() -> onConnectionState(s)); return Unit.INSTANCE; },
                CoroutineScopeKt.MainScope()) {};
    }

    private void startAttempt() {
        if (attemptIndex >= attemptChain.size()) {
            attemptInFlight = false;
            setStatus("Not connected", "Tap the power button to try again", MUTED);
            showError("Could not connect after " + attemptChain.size()
                    + " attempt(s). Free relays are often busy or offline — "
                    + "pick another server in Locations and try again.");
            return;
        }
        Server server = attemptChain.get(attemptIndex);
        activeServer = server;
        attemptInFlight = true;
        setStatus("Connecting…",
                server.flagEmoji() + " " + server.countryLong + " · " + server.hostName
                        + "  (attempt " + (attemptIndex + 1) + " of " + attemptChain.size() + ")",
                AMBER);
        try {
            String ovpn = new String(Base64.decode(server.configBase64, Base64.DEFAULT),
                    StandardCharsets.UTF_8);
            List<String> dns = dnsServers();
            String edited = ConfigEditor.apply(ovpn, prefs.getString("protocol", "auto"), dns);
            OpenVPNConfig config = OpenVPNConfigParser.INSTANCE.parse(edited);
            ensureConnection();
            Set<String> excluded = new HashSet<>(prefs.getStringSet("excludedApps", new HashSet<>()));
            connection.start(config, excluded, server.countryLong + " · " + server.hostName);
            ui.removeCallbacks(connectTimeout);
            ui.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS);
        } catch (Exception e) {
            attemptFailed("Config error: " + e.getMessage());
        }
    }

    private List<String> dnsServers() {
        String custom = prefs.getString("customDns", "").trim();
        if (!custom.isEmpty() && ConfigEditor.isValidIpv4(custom)) return Arrays.asList(custom);
        if (prefs.getBoolean("adBlockDns", false)) return Arrays.asList(ConfigEditor.ADGUARD_DNS);
        return null;
    }

    private final Runnable connectTimeout = () -> {
        if (attemptInFlight && state != ConnectionState.CONNECTED && !userStop) {
            attemptFailed("Timed out after 25 seconds");
        }
    };

    private void attemptFailed(String reason) {
        ui.removeCallbacks(connectTimeout);
        if (userStop) return;
        if (connection != null) connection.stop();
        attemptIndex++;
        if (attemptIndex < attemptChain.size()) {
            Server next = attemptChain.get(attemptIndex);
            setStatus("Trying another server…",
                    reason + " — switching to " + next.flagEmoji() + " " + next.countryLong
                            + " · " + next.hostName, AMBER);
            ui.postDelayed(() -> { if (!userStop) startAttempt(); }, 1500);
        } else {
            attemptInFlight = false;
            setStatus("Not connected", "Tap the power button to try again", MUTED);
            showError("Could not connect (" + reason + "). Free relays are often busy or "
                    + "offline — pick another server in Locations and try again.");
        }
    }

    private void onConnectionState(ConnectionState newState) {
        ConnectionState previous = state;
        state = newState;
        switch (newState) {
            case CONNECTED:
                ui.removeCallbacks(connectTimeout);
                attemptInFlight = false;
                sessionStartMs = System.currentTimeMillis();
                baseRx = lastRx = TrafficStats.getTotalRxBytes();
                baseTx = lastTx = TrafficStats.getTotalTxBytes();
                lastTickMs = sessionStartMs;
                sessionDown = 0; sessionUp = 0;
                graph.clear();
                String where = activeServer != null
                        ? activeServer.flagEmoji() + " " + activeServer.countryLong
                                + " · " + activeServer.hostName : "";
                setStatus("Connected", where, TEAL);
                hideError();
                ui.removeCallbacks(ticker);
                ui.post(ticker);
                fetchExitIp();
                break;
            case CONNECTING:
                if (activeServer != null) {
                    setStatus("Connecting…",
                            activeServer.flagEmoji() + " " + activeServer.countryLong
                                    + " · " + activeServer.hostName, AMBER);
                }
                break;
            case DISCONNECTING:
                setStatus("Disconnecting…", "", AMBER);
                break;
            case DISCONNECTED:
            case IDLE:
                ui.removeCallbacks(ticker);
                if (previous == ConnectionState.CONNECTED) {
                    finalizeSession();
                    setStatus("Not connected", "Tap the power button to connect", MUTED);
                    exitText.setText("Exit IP: —");
                    speedText.setText("↓ 0 B/s    ↑ 0 B/s");
                } else if (attemptInFlight && !userStop) {
                    attemptFailed("Server refused or dropped the connection");
                } else if (userStop) {
                    setStatus("Not connected", "Tap the power button to connect", MUTED);
                    timerText.setText("00:00");
                    exitText.setText("Exit IP: —");
                    speedText.setText("↓ 0 B/s    ↑ 0 B/s");
                }
                break;
            case PERMISSION_NOT_GRANTED:
                attemptInFlight = false;
                setStatus("Not connected", "VPN permission needed", RED);
                showError("Android VPN permission was not granted. Tap the power button and allow it.");
                break;
            case READYFORCONNECT:
            default:
                break;
        }
        updatePowerButton();
    }

    private void finalizeSession() {
        long durationSec = Math.max(0, (System.currentTimeMillis() - sessionStartMs) / 1000);
        sessionDown = Math.max(0, TrafficStats.getTotalRxBytes() - baseRx);
        sessionUp = Math.max(0, TrafficStats.getTotalTxBytes() - baseTx);
        if (durationSec >= 2 && activeServer != null) {
            sessionStore.add(new SessionStore.Session(sessionStartMs, durationSec,
                    sessionDown, sessionUp,
                    activeServer.flagEmoji() + " " + activeServer.countryLong
                            + " · " + activeServer.hostName));
        }
        timerText.setText("00:00");
    }

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (state != ConnectionState.CONNECTED) return;
            long now = System.currentTimeMillis();
            long rx = TrafficStats.getTotalRxBytes();
            long tx = TrafficStats.getTotalTxBytes();
            double dt = Math.max(0.2, (now - lastTickMs) / 1000.0);
            long downRate = Math.max(0, (long) ((rx - lastRx) / dt));
            long upRate = Math.max(0, (long) ((tx - lastTx) / dt));
            lastRx = rx; lastTx = tx; lastTickMs = now;
            sessionDown = Math.max(0, rx - baseRx);
            sessionUp = Math.max(0, tx - baseTx);
            timerText.setText(SessionStore.fmtDuration((now - sessionStartMs) / 1000));
            speedText.setText("↓ " + SessionStore.fmtBytes(downRate) + "/s    ↑ "
                    + SessionStore.fmtBytes(upRate) + "/s");
            totalsText.setText("Session: ↓ " + SessionStore.fmtBytes(sessionDown)
                    + " · ↑ " + SessionStore.fmtBytes(sessionUp));
            graph.addSample(downRate);
            ui.postDelayed(this, 1000);
        }
    };

    private void fetchExitIp() {
        exitText.setText("Exit IP: checking…");
        new Thread(() -> {
            long start = System.currentTimeMillis();
            String result;
            try {
                HttpURLConnection conn = (HttpURLConnection)
                        new URL("https://api.ipify.org").openConnection();
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                String ip = readStream(conn.getInputStream()).trim();
                long ms = System.currentTimeMillis() - start;
                result = "Exit IP: " + ip + "   ·   IP check: " + ms + " ms";
            } catch (Exception e) {
                result = "Exit IP: could not check (" + e.getMessage() + ")";
            }
            String text = result;
            ui.post(() -> { if (state == ConnectionState.CONNECTED) exitText.setText(text); });
        }).start();
    }

    // ------------------------------------------------------------- speed test
    private void runSpeedTest() {
        speedTestBtn.setEnabled(false);
        speedTestResult.setText("Testing download…");
        new Thread(() -> {
            String result;
            try {
                long start = System.nanoTime();
                HttpURLConnection conn = (HttpURLConnection) new URL(
                        "https://speed.cloudflare.com/__down?bytes=10000000").openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);
                long total = 0;
                try (InputStream in = conn.getInputStream()) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) total += n;
                }
                double seconds = (System.nanoTime() - start) / 1e9;
                double mbps = total * 8.0 / seconds / 1_000_000.0;
                result = String.format(Locale.US, "↓ %.1f Mbps", mbps)
                        + (state == ConnectionState.CONNECTED ? "  (via VPN)" : "  (no VPN)")
                        + "\n" + SessionStore.fmtBytes(total) + " in "
                        + String.format(Locale.US, "%.1f", seconds) + " s";
            } catch (Exception e) {
                result = "Speed test failed: " + e.getMessage();
            }
            String text = result;
            ui.post(() -> {
                speedTestResult.setText(text);
                speedTestBtn.setEnabled(true);
            });
        }).start();
    }

    // ------------------------------------------------------------- helpers
    private void setStatus(String title, String sub, int color) {
        statusText.setText(title);
        statusText.setTextColor(color == MUTED ? TEXT : color);
        statusSub.setText(sub);
        updatePowerButton();
    }

    private void updatePowerButton() {
        int ring;
        if (state == ConnectionState.CONNECTED) ring = TEAL;
        else if (state == ConnectionState.CONNECTING || attemptInFlight) ring = AMBER;
        else ring = MUTED;
        powerBtn.setTextColor(ring);
        powerBtn.setBackground(rounded(state == ConnectionState.CONNECTED ? CARD2 : CARD, 84, ring, 3));
    }

    private void showError(String message) {
        errorText.setText(message);
        errorText.setVisibility(View.VISIBLE);
    }

    private void hideError() { errorText.setVisibility(View.GONE); }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static String readStream(InputStream in) throws Exception {
        StringBuilder sb = new StringBuilder();
        byte[] buf = new byte[4096];
        int n;
        try (InputStream stream = in) {
            while ((n = stream.read(buf)) > 0) sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    @Override protected void onDestroy() {
        ui.removeCallbacks(ticker);
        ui.removeCallbacks(connectTimeout);
        super.onDestroy();
    }
}
