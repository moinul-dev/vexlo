# Vexlo — Google Play pack

Free VPN app by Moinul Islam. Package: `com.moinul.vexlo` · Version 1.0 (1) · minSdk 24 · targetSdk 35

## What Vexlo honestly is
- Servers are **free public VPNGate volunteer relays** (vpngate.net), not Vexlo-owned servers.
  Speed, countries and availability change often; a relay can be busy or offline.
- **No account, no ads, no analytics/tracking in the app.**
- **No "no-logs" claim**: relay operators can see traffic metadata; VPNGate relays keep logs
  per their published policy. The listing and in-app About say this plainly.
- Status is real: "Connected" only shows when OpenVPN reports CONNECTED. Failed attempts
  auto-retry up to 3 servers, then show an honest error.

## Files
- `output/Vexlo-1.0.apk` — signed release APK (direct install / testing)
- `output/Vexlo-1.0.aab` — signed release bundle for Play upload
- `output/vexlo-source.zip` — source without keystore
- `play-assets/icon-512.png`, `play-assets/feature-graphic-1024x500.png`
- `screenshots/` — HTML mock screenshots (labelled MOCK; replace with real device
  screenshots before publishing)
- `signing/vexlo-release.keystore` + `signing/keystore.properties` — **back these up
  privately, never share/commit.** Losing them means you cannot update the Play listing.

## Store listing (draft, honest)
- **Title:** Vexlo — Free VPN
- **Short description:** Free VPN with public volunteer relays. No account, no ads.
- **Full description:**
  Vexlo connects you to free public VPN relays from the VPNGate project, run by volunteers
  around the world. One tap to connect, live speed graph, session history, ad-blocking DNS
  option, split tunneling, and a built-in speed test.
  No account. No ads. No analytics.
  Please know: these are volunteer relays, not private servers. Speed and availability vary,
  the relay operator can see connection metadata, and VPNGate relays keep logs under their
  own policy — Vexlo does not claim "no-logs". Use HTTPS sites as usual.
- **Category:** Tools
- **Privacy policy URL:** https://getvexlo.pages.dev/privacy (must be live before submitting;
  `privacy-policy.html` in this folder is the text to publish there)

## Data safety form (answers)
- Data collected/shared by the app itself: **none** (no account, analytics, ads).
- Note for reviewers: the user's IP is necessarily visible to VPNGate (server-list download),
  to the chosen relay (that's how a VPN works), to api.ipify.org (exit-IP display) and to
  Cloudflare (speed-test file). Declare IP address as shared for app functionality if the
  form asks, with no collection by the developer.

## VPN declaration (Play Console)
- Vexlo is a VPN client using Android `VpnService` (via the open-source tim06/VPNProtocols
  OpenVPN library, Apache-2.0). Core purpose: encrypted tunnel to a user-chosen relay.
- Complete the Play Console VPN declaration honestly: traffic is redirected to VPNGate
  volunteer relays chosen by the user; no traffic is sold or used for ads/analytics.
- Foreground service type `specialUse` is declared by the library for the VPN service;
  be ready to explain: "maintains the user-initiated VPN tunnel and its notification."

## Before publishing checklist
1. Publish privacy policy at https://getvexlo.pages.dev/privacy.
2. Test on a real phone: connect to 2–3 countries, check exit IP changes, disconnect,
   split tunneling, ad-blocking DNS.
3. Replace mock screenshots with real ones.
4. Back up `signing/` somewhere private.
5. Play Console: one-time $25 developer account (when you decide), VPN declaration,
   data-safety form, content rating.
