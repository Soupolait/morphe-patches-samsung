package app.bigyank.extension.shealth;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.MenuItem;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

public final class MorpheRuntime {
    public static final String KEY_KNOX = "knox_bypass";
    public static final String KEY_ACCOUNT = "account_bypass";
    public static final String KEY_PROMOTIONS = "hide_promotions";
    public static final String KEY_DIAGNOSTICS = "block_diagnostics";
    public static final String KEY_HEALTH_SHARING = "health_sharing";
    public static final String KEY_SIGNIN_RETURN = "signin_return";
    public static final String KEY_HEALTH_ANALYTICS = "block_health_analytics";
    public static final String KEY_FIREBASE_ANALYTICS = "block_firebase_analytics";
    public static final String KEY_OPEN_TELEMETRY = "block_open_telemetry";
    public static final String KEY_AI_HEALTH_DATA = "block_ai_health_data";
    public static final String KEY_NETWORK_LOGS = "block_network_logs";
    public static final String KEY_PRECISE_LOCATION = "block_precise_location";
    public static final String KEY_OPEN_STREET_MAP = "open_street_map";

    private static final String PREFERENCES_NAME = "app.bigyank.morphe.preferences";
    private static final String ACCOUNT_PACKAGE = "com.osp.app.signin";
    private static final String DUMMY_ACCOUNT_PACKAGE = "com.notsamsung.dummy";
    private static final int PROMOTION_MENU_ITEM_ID = 0x7f0a10db;
    private static final Map<MenuItem, Boolean> PROMOTION_MENU_VISIBILITY =
            new WeakHashMap<MenuItem, Boolean>();
    private static final Set<WeakReference<View>> PROMOTION_VIEWS =
            Collections.synchronizedSet(new HashSet<WeakReference<View>>());
    private static final Map<View, Integer> PROMOTION_VISIBILITY =
            Collections.synchronizedMap(new WeakHashMap<View, Integer>());

    private static volatile Context context;
    private static volatile SharedPreferences preferences;

    private MorpheRuntime() {
    }

    public static void initialize(Context newContext) {
        if (newContext != null) {
            context = newContext.getApplicationContext();
        }
    }

    private static synchronized Context context() {
        if (context == null) {
            try {
                Class<?> holder = Class.forName(
                        "com.samsung.android.app.shealth.app.helper.ContextHolder");
                context = (Context) holder.getMethod("getContext").invoke(null);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }
        return context;
    }

    private static synchronized SharedPreferences preferences() {
        if (preferences == null) {
            Context current = context();
            if (current == null) {
                return null;
            }
            preferences = current.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE);
            preferences.registerOnSharedPreferenceChangeListener((store, key) -> {
                if (KEY_PROMOTIONS.equals(key)) {
                    applyPromotionVisibility();
                    applyPromotionMenuVisibility();
                }
                if (KEY_OPEN_STREET_MAP.equals(key)) {
                    OsmMapRuntime.applyMode();
                }
            });
        }
        return preferences;
    }

    public static boolean isEnabled(String key) {
        SharedPreferences store = preferences();
        return store == null || store.getBoolean(key, true);
    }

    public static void setEnabled(String key, boolean enabled) {
        SharedPreferences store = preferences();
        if (store != null) {
            store.edit().putBoolean(key, enabled).apply();
        }
        if (KEY_PROMOTIONS.equals(key)) {
            applyPromotionVisibility();
            applyPromotionMenuVisibility();
        }
        if (KEY_OPEN_STREET_MAP.equals(key)) {
            OsmMapRuntime.applyMode();
        }
    }

    public static boolean isKnoxBypassEnabled() {
        return isEnabled(KEY_KNOX);
    }

    public static boolean isAccountBypassEnabled() {
        return isEnabled(KEY_ACCOUNT);
    }

    public static boolean isPromotionBlockingEnabled() {
        return isEnabled(KEY_PROMOTIONS);
    }

    public static boolean isDiagnosticsBlockingEnabled() {
        return isEnabled(KEY_DIAGNOSTICS);
    }

    public static boolean isHealthSharingEnabled() {
        return isEnabled(KEY_HEALTH_SHARING);
    }

    public static boolean isSignInReturnEnabled() {
        return isEnabled(KEY_SIGNIN_RETURN);
    }

    public static boolean isHealthAnalyticsBlockingEnabled() {
        return isEnabled(KEY_HEALTH_ANALYTICS);
    }

    public static boolean isFirebaseAnalyticsBlockingEnabled() {
        return isEnabled(KEY_FIREBASE_ANALYTICS);
    }

    public static boolean isOpenTelemetryBlockingEnabled() {
        return isEnabled(KEY_OPEN_TELEMETRY);
    }

    public static boolean isAiHealthDataBlockingEnabled() {
        return isEnabled(KEY_AI_HEALTH_DATA);
    }

    public static boolean isNetworkLogBlockingEnabled() {
        return isEnabled(KEY_NETWORK_LOGS);
    }

    public static boolean isPreciseLocationBlockingEnabled() {
        return isEnabled(KEY_PRECISE_LOCATION);
    }

    public static boolean isOpenStreetMapEnabled() {
        return isEnabled(KEY_OPEN_STREET_MAP);
    }

    public static String resolveAccountString(String value) {
        if (value == null) {
            return null;
        }
        if (isAccountBypassEnabled()) {
            return value.replace(ACCOUNT_PACKAGE, DUMMY_ACCOUNT_PACKAGE);
        }
        return value.replace(DUMMY_ACCOUNT_PACKAGE, ACCOUNT_PACKAGE);
    }

    public static void setMenuItemVisibility(MenuItem item, boolean stockVisible) {
        if (item == null) {
            return;
        }
        if (item.getItemId() != PROMOTION_MENU_ITEM_ID) {
            item.setVisible(stockVisible);
            return;
        }
        boolean hide = isPromotionBlockingEnabled();
        synchronized (PROMOTION_MENU_VISIBILITY) {
            PROMOTION_MENU_VISIBILITY.put(item, stockVisible);
            item.setVisible(stockVisible && !hide);
        }
    }

    public static void updatePromotionMenuItem(MenuItem item) {
        if (item == null || item.getItemId() != PROMOTION_MENU_ITEM_ID) {
            return;
        }
        boolean hide = isPromotionBlockingEnabled();
        synchronized (PROMOTION_MENU_VISIBILITY) {
            if (!PROMOTION_MENU_VISIBILITY.containsKey(item)) {
                PROMOTION_MENU_VISIBILITY.put(item, item.isVisible());
            }
            Boolean stockVisible = PROMOTION_MENU_VISIBILITY.get(item);
            item.setVisible(stockVisible != null && stockVisible && !hide);
        }
    }

    private static void applyPromotionMenuVisibility() {
        boolean hide = isPromotionBlockingEnabled();
        synchronized (PROMOTION_MENU_VISIBILITY) {
            for (Map.Entry<MenuItem, Boolean> entry : PROMOTION_MENU_VISIBILITY.entrySet()) {
                Boolean stockVisible = entry.getValue();
                entry.getKey().setVisible(stockVisible != null && stockVisible && !hide);
            }
        }
    }

    private static void registerPromotionView(View view) {
        synchronized (PROMOTION_VIEWS) {
            boolean registered = false;
            Iterator<WeakReference<View>> iterator = PROMOTION_VIEWS.iterator();
            while (iterator.hasNext()) {
                View current = iterator.next().get();
                if (current == null) {
                    iterator.remove();
                } else if (current == view) {
                    registered = true;
                }
            }
            if (!registered) {
                PROMOTION_VIEWS.add(new WeakReference<>(view));
            }
        }
    }

    private static void setPromotionVisibility(View view, boolean hide) {
        synchronized (PROMOTION_VISIBILITY) {
            if (hide) {
                if (!PROMOTION_VISIBILITY.containsKey(view)) {
                    PROMOTION_VISIBILITY.put(view, view.getVisibility());
                }
                view.setVisibility(View.GONE);
            } else {
                Integer original = PROMOTION_VISIBILITY.remove(view);
                if (original != null) {
                    view.setVisibility(original);
                }
            }
        }
    }

    public static boolean hidePromotionView(View view) {
        if (view != null) {
            registerPromotionView(view);
        }
        boolean hide = isPromotionBlockingEnabled();
        if (view != null && hide) {
            setPromotionVisibility(view, true);
        }
        return hide;
    }

    private static void applyPromotionVisibility() {
        boolean hide = isPromotionBlockingEnabled();
        synchronized (PROMOTION_VIEWS) {
            Iterator<WeakReference<View>> iterator = PROMOTION_VIEWS.iterator();
            while (iterator.hasNext()) {
                View view = iterator.next().get();
                if (view == null) {
                    iterator.remove();
                } else {
                    setPromotionVisibility(view, hide);
                }
            }
        }
    }

    public static String blockedAtlasEndpoint() {
        return "https://dc.di.atlas.samsung.com.invalid";
    }
}
