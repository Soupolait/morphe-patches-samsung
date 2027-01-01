<div align="center">

# Samsung Health Morphe Patches

**Dex-only Morphe patches for Samsung Health on Knox-tripped Samsung phones. Runtime switches for promotions, identified telemetry and OpenStreetMap maps, without a custom keystore; optional root mount for stock package identity.**

[![Morphe](https://img.shields.io/badge/Morphe-Patches-8B5CF6?style=for-the-badge&logo=github)](https://morphe.software)

</div>

---

## Add to Morphe

### [Add Samsung Health Patches to Morphe Manager](https://morphe.software/add-source?github=Soupolait/morphe-patches-samsung)

Or add this remote patch source manually in Morphe Manager:

```text
https://github.com/Soupolait/morphe-patches-samsung
```

> [!NOTE]
> Patches are **dex-only**. No apktool, resource decoding, PC, or Termux scripts are required. Samsung Health is ~300–340 MB; set **Process runtime** to **1280 MB** before patching on-device.

> [!IMPORTANT]
> The current development revision targets **Health 7.1.4.003** and is **desktop/static-verified only**; it still needs an on-device test. Watch4/7 and cloud synchronization are **not guaranteed**; root mount is the recommended candidate for the identified signature gates. See [Watch synchronization](#watch-synchronization).
>
> Development builds must be selected as the local `patches-*.mpp` built from the intended revision. **Add to Morphe** serves the latest published bundle and does not necessarily contain a PR branch; check the version and download URL in `patches-bundle.json` before patching.

## Who this is for

- Samsung phones with **Knox tripped** (0x1), rooted or unrooted.
- Users who want runtime controls for identified promotions and telemetry in Samsung Health.
- Users patching Health 7.1.4.003 who accept the verification and coverage limits below; root mount is recommended when Watch signature compatibility matters.

## Patches

<!-- PATCHES_START EXPANDED -->
> **[v1.3.0](https://github.com/Soupolait/morphe-patches-samsung/releases/tag/v1.3.0)**&nbsp;&nbsp;•&nbsp;&nbsp;`main`&nbsp;&nbsp;•&nbsp;&nbsp;8 patches total
<details open>
<summary>📦 Samsung Health&nbsp;&nbsp;•&nbsp;&nbsp;8 patches</summary>
<br>

**🎯 Supported versions:**

| 7.1.4.003 | 7.00.6.011 | 7.00.0.107 | 6.32.0.001 | 6.31.3.013 |
| :---: | :---: | :---: | :---: | :---: |

🧪 **Any other build** (experimental): Unconfirmed build — not verified to work. Try it and please report back.

| 💊&nbsp;Patch | 📜&nbsp;Description | ⚙️&nbsp;Options |
|----------|----------------|-----------|
| [Bypass Samsung Account provider checks](#bypass-samsung-account-provider-checks) | Runtime-configurable account provider stubs and interface package resolution. Real account, token and sync services are preserved; root mount is recommended. The account switch may require an app restart. |  |
| [Disable Knox integrity checks](#disable-knox-integrity-checks) | Bypass Knox, root, warranty bit, and SAK checks so Samsung Health runs on Knox-tripped devices (0x1) without root. |  |
| [Disable Samsung diagnostics](#disable-samsung-diagnostics) | Adds runtime switches for identified Samsung Atlas, DiagMon, Health/UEP/Insight, Firebase, OpenTelemetry/BWell, AI/Healix, HTTP logging and precise-location paths on Health 7.1.4.003. Default-on; missing or drifted anchors no-op without affecting the other patches. |  |
| [Health data sharing on non-Samsung phones](#health-data-sharing-on-non-samsung-phones) | Lets Health data sharing open on non-Samsung phones: the sharing screens' device-maker checks read as Samsung while every other maker check is untouched, and Samsung's country check stays. No-op on Samsung phones and on builds where the sharing checks are absent or shaped differently. |  |
| [Hide home promotion panel](#hide-home-promotion-panel) | Runtime-blocks the identified Home/Discover+ promotions, Promotions menu, Calm Premium and coupon surfaces on Health 7.1.4.003, including view reinflation and network responses. Missing or drifted anchors no-op on other builds. |  |
| [Morphe runtime settings](#morphe-runtime-settings) | Adds a Patchs Morphe row to Samsung Health settings with persistent runtime toggles. |  |
| [OpenStreetMap maps](#openstreetmap-maps) | Replaces identified embedded Google base maps with a runtime-switchable Leaflet/OpenStreetMap view on Health 7.1.4.003. Retains Samsung polylines, markers and circles, restores the stock map on failure or when disabled, and requires network access to unpkg and OpenStreetMap tiles. |  |
| [Return to Health after browser sign-in](#return-to-health-after-browser-sign-in) | After you sign in through the browser tab, Health stays behind the tab until you close it. Brings Health back to the front as soon as the browser hands the result back, dismissing the tab. No-ops on builds where the sign-in hand-off is shaped differently. |  |

</details>

<!-- PATCHES_END -->

All patches default **on**. The new commercial/telemetry hooks are verified only on **7.1.4.003**. Older targets retain their previous fail-soft behavior but are not verified for this revision.

## Runtime settings

Enable **Morphe runtime settings** when building the patched APK, then open:

**Samsung Health → Settings → General → Patchs Morphe**

The row is inserted at the top of the **General** section using Samsung's own settings layout and section builder, so its colors, rounded corners, dividers and recycling match the neighboring rows. It opens an edge-to-edge, OneUI-style submenu with a back button, scrollable rounded cards, one native switch per function, and content padding that keeps it clear of the status and navigation bars:

| Switch | Behavior when enabled |
| :--- | :--- |
| **Contournement Knox** | Conditional Knox/root/SAK/OOBE stubs |
| **Contournement du compte Samsung** | Conditional provider stubs and interface-only package resolution; real account, token and sync services are preserved |
| **Masquer les promotions (cartes et menu)** | Hides identified commercial views and the **Promotions** menu entry, and blocks their identified requests/responses |
| **Bloquer les diagnostics Samsung** | Conditional Atlas and DiagMon blocks |
| **Partage de données hors Samsung** | Conditional maker-check override only inside sharing screens |
| **Retour après la connexion Web** | Conditional sign-in re-front block |
| **Bloquer Health/UEP et Insight analytics** | Blocks the identified UEP post/queue/URL, sync telemetry worker, Insight URLs and Insight log writers |
| **Bloquer Firebase analytics** | Blocks the three Firebase Messaging analytics paths and three automatic data-collection reads |
| **Bloquer OpenTelemetry/BWell** | Returns BWell's existing no-op OpenTelemetry singleton |
| **Bloquer les données santé de l’assistant AI** | Blocks the three identified AI/Healix session calls carrying health data; the AI assistant may be unavailable |
| **Bloquer les journaux réseau HTTP** | Bypasses the identified HTTP body/header logging interceptor on every request |
| **Bloquer la localisation précise** | Blocks the three identified weather requests containing precise coordinates |
| **Utiliser OpenStreetMap** | Replaces identified Google base tiles with Leaflet/OpenStreetMap, retains captured GPS overlays and restores the stock map on failure or when disabled; network required |

**Tout activer** and **Tout désactiver** are also provided. Preferences are private to Health and persist across restarts. Knox/account changes can require an app restart because Android or Samsung SDK state may already be cached. A runtime switch controls bytecode already installed by Morphe; it does not add a patch that was excluded at patch time.

### Promotion coverage and limits

On Health 7.1.4.003, the promotion switch covers the identified:

- Discover+ home card load path and explicit view hiding during state changes and reinflation;
- **Promotions** entry in the dashboard menu, with Samsung's requested visibility remembered and restored when blocking is disabled;
- Home promotion requests, responses, push messages, tab/detail activities and second WebView;
- Discover+ base cards;
- Calm Premium subscription card;
- GoodRx/1mg coupon card, coupon activity/entry point and identified partner click-through.

This is **not a guarantee of zero advertising everywhere**. Future server-driven formats, every partner-service card, and promotional content inside user-requested web pages are outside the verified scope. The stock visibility of each tracked view and of the Promotions menu item is restored when blocking is disabled.

### Privacy coverage and limits

The privacy switches target only the identified senders in this APK. They do **not** block every AI, location, or personalization path; all Firebase SDK traffic; other Samsung apps; or system-wide telemetry. They are bytecode guards, not a firewall. See [PRIVACY.md](PRIVACY.md) for the French data-flow audit, the 47 proven AI/Healix categories, implemented hooks, effectiveness checks and residual paths, and [FEASIBILITY.md](FEASIBILITY.md) for the original feasibility study.

### OpenStreetMap coverage and limits

**Utiliser OpenStreetMap** wraps identified embedded Google map views with a Leaflet 1.9.4 WebView and captures Samsung polylines, markers and circles. It is the eighth patch and the thirteenth runtime switch (`open_street_map`, default on). The stock view remains attached for lifecycle compatibility; disabling the switch or a Leaflet/WebView failure restores the previous Google map type.

This requires network access to **unpkg.com** for Leaflet and **tile.openstreetmap.org** for tiles. Tile requests expose the IP address, zoom and displayed area to the tile service. The Google SDK is not removed, so this is not a guarantee that all Google traffic stops. Custom gestures, live location, camera synchronization, some marker actions and multi-map association remain limited. See [OSM.md](OSM.md) for the architecture, data flows, verification evidence and complete limitations. No device or network test has been performed.

## Quick start

1. Install [Morphe Manager](https://github.com/MorpheApp/morphe-manager/releases/latest).
2. Select the **bundle built from the intended revision** (local `patches-*.mpp`, or the corresponding fork release). Do not assume [Add to Morphe](#add-to-morphe) contains an unpublished PR branch.
3. Set **Settings → Advanced → Process runtime** to **1280 MB**.
4. Obtain a Samsung Health **7.1.4.003** APK.
5. Enable the desired patches, including **Morphe runtime settings**.
6. Choose the install mode **before patching**:
   - **Standard:** patch, uninstall stock Health because of the signature mismatch, then install the patched APK. Samsung Account services and the identified Watch signature gates can reject the re-signed package.
   - **Root mount (rooted device):** select **Root mount mode**, keep or install the exact stock 7.1.4.003 APK, patch in that mode, then tap **Mount**. This preserves the stock PackageManager identity and is the recommended candidate for cloud and Watch synchronization.
7. Open **Health → Settings → General → Patchs Morphe** (the first row in General) to change runtime options.

Morphe's default keystore is sufficient; no custom JKS is required. Turn off Health auto-update after installation. A standard patched APK cannot be converted to root mount afterwards: patch again in root mount mode.

## How the main patches work

### Disable Knox integrity checks

Stable Knox/SAK fingerprints and content-scanned OOBE/root gates are guarded by the runtime Knox switch. Knox/login stubs fail loudly if their required target drifts; convenience patches fail soft.

### Bypass Samsung Account provider checks

Provider gates and account-ID fetches are conditional. Interface intents resolve Samsung Account strings at runtime in both directions between `com.osp.app.signin` and `com.notsamsung.dummy`; the DEX is not permanently rewritten.

The resolver no longer touches privileged Health account/configuration classes, Samsung Mobile Service, or server-side account/token/sync classes. This preserves the real Android account type and the explicit ODC service binding to `com.osp.app.signin/com.msc.sa.service.RequestService`. The previous global rewrite sent that binding to the nonexistent dummy package and could produce sync error `-4`, displayed as « Service unavailable ».

Real Samsung services can still enforce the stock application signature. **Root mount is therefore recommended for cloud synchronization**; preserving the real package strings is a static fix, not a device-level guarantee. Sync-adapter XML can still reference `com.osp.app.signin`. No manifest or resource patch is reintroduced because resource decoding can OOM on this APK.

### Health data sharing on non-Samsung phones

Only the maker-check results inside the identified sharing screens are conditionally overridden. The original `move-result` remains in place, the app-wide maker check is untouched, and Samsung's country rules still apply.

### Return to Health after browser sign-in

After the redirect receiver hands the result to the waiting sign-in screen, the conditional block starts that screen with `CLEAR_TOP | SINGLE_TOP` and finishes the receiver. When the switch is off, execution branches to the stock `finish()` path. Register categories and branch targets are statically checked.

## Watch synchronization

**Watch4/7 synchronization is not guaranteed by this phone-only DEX patch. Root mount is the recommended candidate for the signature gates identified in Health 7.1.4.003.**

The phone manifest declares `wear-trusted-peer-packages`. More importantly, `WearableMessageLibBroadcastManager` calls `WearableMessageLibSignatureCheckerLib.checkSignature()` for `com.sec.android.app.shealth` and stops with `signature false` when it fails. That checker reads `PackageManager.getPackageInfo(..., 64).signatures` and compares them with five embedded Samsung certificates. `WearableService` has another PackageManager/SHA-256 allowlist check. A standard Morphe re-sign therefore fails these identified phone-side gates.

With [Morphe root mount](https://github.com/MorpheApp/morphe-manager/blob/main/docs/installers.md#root-mount-in-detail), the exact stock APK remains installed and Morphe bind-mounts the patched APK over it. Android continues to report the **stock package, stock PackageManager certificate and stock data directory**, which can satisfy those checks.

This does **not** mean the modified APK bytes have a Samsung signature: they remain signed by Morphe. A watch or service that verifies those bytes directly, another Samsung/Knox gate, or a server-side restriction can still block synchronization. The watch-side implementation has not been device-verified here.

Use root mount mode **before patching**, keep the exact stock **7.1.4.003** underneath, then tap **Mount**. Test the specific phone, Android/One UI version, watch model and Health versions before declaring sync fixed. Galaxy Fit3 uses another path and is not evidence for Watch4/7. Certificate hashes and the complete evidence are recorded in [FEASIBILITY.md](FEASIBILITY.md#synchronisation-watch--issue-7).

## Troubleshooting

### « Patchs Morphe » is missing

Confirm that the installed APK was built with the intended bundle and **Morphe runtime settings**, not an older bundle cached by Morphe Manager. The entry is the first row of the **General** section, not a floating button or a row above Samsung Account. Rebuild/reinstall from the intended bundle and send the Morphe patch log if it is still absent; desktop verification cannot prove what is installed on a phone.

### « Service inaccessible » during backup or synchronization

Use a bundle containing the account-sync fix and select **root mount** before patching. Keep the exact stock 7.1.4.003 APK underneath and sign in with the real Samsung Account. The fix preserves the real account type and ODC/token service paths; it does not bypass Samsung's server-side or signature checks.

If the error persists, provide logcat around `SHEALTH#HomeSyncNowHelper`, `SyncStatusListener`, `Health.Server.Data`, `Server.Account.TokenManager` and `SamsungAccountOdcConnection`, together with the install mode and enabled Morphe switches. The message is a fallback for several unhandled nonzero sync codes, so the text alone does not identify the failing service.

### Morphe runs out of memory

Set **Process runtime** to **1280 MB**, close other apps, and keep the bundle dex-only. Do not enable manifest/resource patching for the account bypass.

### Login still fails

Confirm that the account and runtime-settings patches were enabled at patch time, then check **Patchs Morphe → Contournement du compte Samsung** and restart Health. Logcat signs of the original provider problem include `AccountManagerProvider` and `SignatureInfoDbHelper … mismatched`.

Samsung's web sign-in can require stock **Google Chrome** or **Samsung Internet** and an updated **Android System WebView**. Other browsers can be rejected by Samsung's sign-in SDK.

### A promotion or telemetry path is still present

Check that the corresponding runtime switch is enabled and restart the screen. The verified scope is limited to the anchors listed above and in [FEASIBILITY.md](FEASIBILITY.md). A new Health version can change obfuscated names and server-driven layouts; report the version and surface rather than assuming every path is covered.

## Verification

The current development revision passed sequentially:

- **52 unit tests** with `python3 -m unittest discover -s scripts/tests`;
- `:patches:buildAndroid generatePatchesList` — **BUILD SUCCESSFUL**, with **8 patches** in `patches-list.json`;
- stock-APK preflight on 7.1.4.003 — **PASS**, all hard checks OK, including **20 required account/sync anchors** and the General section anchor;
- Morphe Desktop 2.9.0 with `java -Xmx2g` — all 8 patches applied, **90 classes changed**, completed in **69.3 s with exit code 0**;
- `dexdump/d8` verification of 11 DEX files, cross-DEX hierarchy checks, signed APK verification, and direct `apksigner verify` (v2 Morphe signature, one signer);
- `scripts/verify_patched.py` — **PASS**, including 20 preserved account/sync anchors, **28 interface resolver calls**, one settings row at the top of General through its local section list, the native Samsung row layout, edge-to-edge window flags and system-bar insets, five menu visibility gateways, Insight 6/6, Firebase 6, AI/Healix 3/3, HTTP logging 1 and precise location 3/3;
- OpenStreetMap verification — **PASS** for fragment=3, GoogleMap=7, direct MapView=1, **14 onMapReady callbacks**, runtime strings and attach-state cleanup; the stock APK is rejected by the OSM negative control;
- direct DEX readback — `createItem` is between the General header and `Unités de mesure`, uses the same local list register, and has no direct insertion into the global settings list; OSM fragment owner capture and snapshot branch targets were also read back;
- regression checks — the previous settings APK is rejected for its global row injection and floating dialog, and the stock APK is separately rejected by every new Insight/Firebase/AI/HTTP/location privacy guard;
- targeted stock-versus-patched disassembly diffs — **empty** for `SamsungAccountOdcConnection` and its inner classes, `SamsungAccountConstants`, `RxOdcSamsungAccount`, `SyncTimeStore`, `HealthSyncAdapter`, and `SeMobileServiceBindManager$ServiceHandler`.

The verified local bundle was `patches-1.3.0.mpp`; this branch artifact is **not** a published release. Select the bundle built from the intended revision rather than relying on its local version number.

These are **desktop/static checks only**. A user logcat identified the null-layout-params OSM failure, which is fixed in this revision but still needs an on-device retest. Device screenshots exposed the earlier row duplication and window-layout bugs, but they do not validate this corrected APK. Swipe down/up reconstruction, the native General row style, edge-to-edge layout behind the system bars, all thirteen switches and bulk actions, real Samsung Account login, cloud backup/sync using root mount, runtime switching, purchases, Watch synchronization, actual network blocking by the new privacy switches, and OSM tile loading/route rendering/hot switching still need device testing. No runtime network capture has been performed; see [PRIVACY.md](PRIVACY.md) and [OSM.md](OSM.md) for the exact evidence and residual coverage.

## Building

Java 21 and an Android SDK are required:

```bash
./gradlew :patches:buildAndroid generatePatchesList
python3 -m unittest discover -s scripts/tests
```

Output: `patches/build/libs/patches-*.mpp` and the common `extensions/shealth.mpe` packaged into the bundle.

## Related projects

| Project | Notes |
| :--- | :--- |
| [Upstream patch bundle](https://github.com/bigyank/morphe-patches-samsung) | Original project and earlier device-verified work |
| [SamsungAppsPatcher](https://github.com/bigyank/SamsungAppsPatcher) | PC apktool predecessor and wearable references |
| [Morphe documentation](https://github.com/MorpheApp/morphe-documentation) | Patching guide and FAQ |
| [jadx-morphe](https://github.com/hoo-dles/jadx-morphe) | JADX plugin for fingerprint work |

See [CONTRIBUTING.md](CONTRIBUTING.md), [AUDIT.md](AUDIT.md), and the detailed [FEASIBILITY.md](FEASIBILITY.md).

## License

GPLv3. See [LICENSE](LICENSE) and [NOTICE](NOTICE). Not affiliated with Samsung or Morphe.
