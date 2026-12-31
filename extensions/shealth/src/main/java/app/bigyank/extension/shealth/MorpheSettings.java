package app.bigyank.extension.shealth;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.reflect.Proxy;

public final class MorpheSettings {
    private static final String[] KEYS = {
            MorpheRuntime.KEY_KNOX,
            MorpheRuntime.KEY_ACCOUNT,
            MorpheRuntime.KEY_PROMOTIONS,
            MorpheRuntime.KEY_DIAGNOSTICS,
            MorpheRuntime.KEY_HEALTH_SHARING,
            MorpheRuntime.KEY_SIGNIN_RETURN,
            MorpheRuntime.KEY_HEALTH_ANALYTICS,
            MorpheRuntime.KEY_FIREBASE_ANALYTICS,
            MorpheRuntime.KEY_OPEN_TELEMETRY,
            MorpheRuntime.KEY_AI_HEALTH_DATA,
            MorpheRuntime.KEY_NETWORK_LOGS,
            MorpheRuntime.KEY_PRECISE_LOCATION,
            MorpheRuntime.KEY_OPEN_STREET_MAP,
    };

    private static final String[] LABELS = {
            "Contournement Knox",
            "Contournement du compte Samsung",
            "Masquer les promotions (cartes et menu)",
            "Bloquer les diagnostics Samsung",
            "Partage de données hors Samsung",
            "Retour après la connexion Web",
            "Bloquer Health/UEP et Insight analytics",
            "Bloquer Firebase analytics",
            "Bloquer OpenTelemetry/BWell",
            "Bloquer les données santé de l’assistant AI",
            "Bloquer les journaux réseau HTTP",
            "Bloquer la localisation précise",
            "Utiliser OpenStreetMap",
    };

    private static final String[] SUMMARIES = {
            "Désactiver les contrôles d’intégrité Knox",
            "Contourner les contrôles du fournisseur de compte",
            "Masquer les cartes et l’onglet Promotions",
            "Bloquer Atlas, DiagMon et les diagnostics",
            "Autoriser le partage hors appareils Samsung",
            "Rouvrir Health après la connexion Web",
            "Bloquer Health/UEP, Insight et la télémétrie de synchronisation",
            "Bloquer les mesures d’audience et la collecte automatique Firebase",
            "Utiliser l’instance OpenTelemetry/BWell sans opération",
            "Empêcher l’envoi Healix à Samsung Health AI (assistant AI limité)",
            "Ne pas journaliser les en-têtes et corps des requêtes",
            "Empêcher les requêtes météo identifiées avec coordonnées GPS",
            "Remplacer les tuiles Google par Leaflet et OpenStreetMap (réseau requis)",
    };

    private MorpheSettings() {
    }

    public static Object createItem(Activity activity) {
        MorpheRuntime.initialize(activity);
        Class<?> settingInterface;
        try {
            settingInterface = Class.forName("bnx");
        } catch (ClassNotFoundException error) {
            throw new IllegalStateException("Samsung Health settings interface is unavailable", error);
        }
        View[] cachedRow = new View[1];
        return Proxy.newProxyInstance(
                settingInterface.getClassLoader(),
                new Class<?>[]{settingInterface},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        switch (method.getName()) {
                            case "toString":
                                return "Patchs Morphe";
                            case "hashCode":
                                return System.identityHashCode(proxy);
                            case "equals":
                                return proxy == args[0];
                            default:
                                return null;
                        }
                    }
                    Class<?> returnType = method.getReturnType();
                    if (returnType == View.class) {
                        if (cachedRow[0] == null) {
                            cachedRow[0] = createRow(activity);
                        }
                        return cachedRow[0];
                    }
                    if (returnType == Boolean.TYPE) {
                        return true;
                    }
                    if (returnType == Void.TYPE) {
                        return null;
                    }
                    if (returnType.isEnum()) {
                        return returnType.getField("ITEM").get(null);
                    }
                    return null;
                });
    }

    private static View createRow(Activity activity) {
        View stockRow = createStockRow(activity);
        return stockRow != null ? stockRow : createFallbackRow(activity);
    }

    private static View createStockRow(Activity activity) {
        int layoutId = resourceId(activity, "home_settings_main_item_layout", "layout");
        int titleId = resourceId(activity, "title", "id");
        if (layoutId == 0 || titleId == 0) {
            return null;
        }
        View row;
        try {
            row = LayoutInflater.from(activity).inflate(layoutId, null, false);
        } catch (Resources.NotFoundException error) {
            return null;
        }
        TextView title = row.findViewById(titleId);
        if (title == null) {
            return null;
        }
        title.setText("Patchs Morphe");
        hideStockView(activity, row, "sub_text");
        hideStockView(activity, row, "sub_text_with_color");
        hideStockView(activity, row, "switch_layout");
        row.setFocusable(true);
        row.setOnClickListener(view -> show(activity));
        return row;
    }

    private static void hideStockView(Activity activity, View row, String name) {
        int id = resourceId(activity, name, "id");
        if (id == 0) {
            return;
        }
        View view = row.findViewById(id);
        if (view != null) {
            view.setVisibility(View.GONE);
        }
    }

    private static int resourceId(Activity activity, String name, String type) {
        return activity.getResources().getIdentifier(name, type, activity.getPackageName());
    }

    private static View createFallbackRow(Activity activity) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        int horizontal = dp(activity, 20);
        row.setPadding(horizontal, dp(activity, 12), horizontal, dp(activity, 12));
        row.setMinimumHeight(dp(activity, 56));
        row.setClickable(true);
        row.setFocusable(true);
        TypedValue background = new TypedValue();
        if (activity.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackground, background, true)) {
            row.setBackgroundResource(background.resourceId);
        }

        TextView title = new TextView(activity);
        title.setText("Patchs Morphe");
        title.setTextSize(16);
        row.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView summary = new TextView(activity);
        summary.setText("Activer ou désactiver les patchs à chaud");
        summary.setTextSize(13);
        LinearLayout.LayoutParams summaryLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        summaryLayout.topMargin = dp(activity, 2);
        row.addView(summary, summaryLayout);
        row.setOnClickListener(view -> show(activity));
        return row;
    }

    private static void show(Activity activity) {
        int theme = isNight(activity)
                ? android.R.style.Theme_DeviceDefault_NoActionBar
                : android.R.style.Theme_DeviceDefault_Light_NoActionBar;
        Dialog dialog = new Dialog(activity, theme);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        Switch[] switches = new Switch[KEYS.length];
        dialog.setContentView(createScreen(activity, dialog, switches));
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            int screenColor = screenColor(activity);
            window.clearFlags(
                    WindowManager.LayoutParams.FLAG_DIM_BEHIND
                            | WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                            | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
            window.addFlags(
                    WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
            window.setLayout(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(screenColor));
            window.setStatusBarColor(screenColor);
            window.setNavigationBarColor(screenColor);
            if (Build.VERSION.SDK_INT >= 28) {
                window.setNavigationBarDividerColor(screenColor);
                WindowManager.LayoutParams attributes = window.getAttributes();
                attributes.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                window.setAttributes(attributes);
            }
            if (Build.VERSION.SDK_INT >= 30) {
                window.setDecorFitsSystemWindows(false);
            } else {
                window.getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
            }
            window.getDecorView().requestApplyInsets();
        }
    }

    private static View createScreen(Activity activity, Dialog dialog, Switch[] switches) {
        int screenColor = screenColor(activity);
        int primaryColor = themeColor(
                activity,
                android.R.attr.textColorPrimary,
                isNight(activity) ? Color.WHITE : Color.rgb(24, 26, 30));
        int secondaryColor = themeColor(
                activity,
                android.R.attr.textColorSecondary,
                isNight(activity) ? Color.rgb(179, 181, 188) : Color.rgb(103, 108, 118));

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(screenColor);
        root.setFitsSystemWindows(false);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            applyWindowInsets(view, insets);
            return insets;
        });
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        TextView back = new TextView(activity);
        back.setText("←");
        back.setContentDescription("Retour");
        back.setTextColor(primaryColor);
        back.setTextSize(28);
        back.setGravity(Gravity.CENTER);
        back.setBackgroundResource(selectableBorderless(activity));
        back.setOnClickListener(view -> dialog.dismiss());
        LinearLayout.LayoutParams backLayout = new LinearLayout.LayoutParams(
                dp(activity, 56),
                dp(activity, 48));
        backLayout.leftMargin = dp(activity, 8);
        backLayout.topMargin = dp(activity, 8);
        root.addView(back, backLayout);

        TextView title = new TextView(activity);
        title.setText("Patchs Morphe");
        title.setTextColor(primaryColor);
        title.setTextSize(28);
        title.setTypeface(title.getTypeface(), Typeface.BOLD);
        LinearLayout.LayoutParams titleLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLayout.leftMargin = dp(activity, 24);
        titleLayout.rightMargin = dp(activity, 24);
        titleLayout.topMargin = dp(activity, 8);
        root.addView(title, titleLayout);

        TextView subtitle = new TextView(activity);
        subtitle.setText("Activer ou désactiver chaque fonction");
        subtitle.setTextColor(secondaryColor);
        subtitle.setTextSize(14);
        LinearLayout.LayoutParams subtitleLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleLayout.leftMargin = dp(activity, 24);
        subtitleLayout.rightMargin = dp(activity, 24);
        subtitleLayout.topMargin = dp(activity, 4);
        subtitleLayout.bottomMargin = dp(activity, 16);
        root.addView(subtitle, subtitleLayout);

        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout.LayoutParams scrollLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1.0f);
        root.addView(scroll, scrollLayout);

        LinearLayout cards = new LinearLayout(activity);
        cards.setOrientation(LinearLayout.VERTICAL);
        cards.setPadding(dp(activity, 16), 0, dp(activity, 16), dp(activity, 8));
        scroll.addView(cards, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        for (int index = 0; index < KEYS.length; index++) {
            addSwitchCard(activity, cards, index, switches, primaryColor, secondaryColor);
        }

        TextView restart = new TextView(activity);
        restart.setText("Knox et le compte Samsung peuvent nécessiter un redémarrage de l’application.");
        restart.setTextColor(secondaryColor);
        restart.setTextSize(12);
        LinearLayout.LayoutParams restartLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        restartLayout.leftMargin = dp(activity, 24);
        restartLayout.rightMargin = dp(activity, 24);
        restartLayout.topMargin = dp(activity, 4);
        restartLayout.bottomMargin = dp(activity, 4);
        root.addView(restart, restartLayout);

        LinearLayout actions = new LinearLayout(activity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(activity, 8), 0, dp(activity, 8), dp(activity, 8));
        root.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        int accentColor = themeColor(
                activity,
                android.R.attr.colorControlActivated,
                isNight(activity) ? Color.rgb(98, 183, 255) : Color.rgb(0, 104, 180));
        addActionButton(activity, actions, "Tout désactiver", accentColor,
                view -> setAll(switches, false));
        addActionButton(activity, actions, "Tout activer", accentColor,
                view -> setAll(switches, true));
        return root;
    }

    private static void applyWindowInsets(View view, WindowInsets insets) {
        if (Build.VERSION.SDK_INT >= 30) {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return;
        }
        view.setPadding(
                insets.getSystemWindowInsetLeft(),
                insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),
                insets.getSystemWindowInsetBottom());
    }

    private static void addSwitchCard(
            Activity activity,
            LinearLayout parent,
            int index,
            Switch[] switches,
            int primaryColor,
            int secondaryColor) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(activity, 20), dp(activity, 14), dp(activity, 20), dp(activity, 14));
        card.setMinimumHeight(dp(activity, 72));
        card.setClickable(true);
        card.setFocusable(true);
        GradientDrawable background = new GradientDrawable();
        background.setColor(themeColor(
                activity,
                android.R.attr.colorBackgroundFloating,
                isNight(activity) ? Color.rgb(28, 28, 30) : Color.WHITE));
        background.setCornerRadius(dp(activity, 24));
        card.setBackground(background);
        LinearLayout.LayoutParams cardLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLayout.bottomMargin = dp(activity, 12);
        parent.addView(card, cardLayout);

        LinearLayout text = new LinearLayout(activity);
        text.setOrientation(LinearLayout.VERTICAL);
        card.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        TextView title = new TextView(activity);
        title.setText(LABELS[index]);
        title.setTextColor(primaryColor);
        title.setTextSize(16);
        text.addView(title, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView summary = new TextView(activity);
        summary.setText(SUMMARIES[index]);
        summary.setTextColor(secondaryColor);
        summary.setTextSize(13);
        LinearLayout.LayoutParams summaryLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        summaryLayout.topMargin = dp(activity, 3);
        text.addView(summary, summaryLayout);

        Switch toggle = new Switch(activity);
        toggle.setContentDescription(LABELS[index]);
        toggle.setChecked(MorpheRuntime.isEnabled(KEYS[index]));
        toggle.setOnCheckedChangeListener((button, enabled) ->
                MorpheRuntime.setEnabled(KEYS[index], enabled));
        LinearLayout.LayoutParams toggleLayout = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        toggleLayout.leftMargin = dp(activity, 16);
        card.addView(toggle, toggleLayout);
        switches[index] = toggle;
        card.setOnClickListener(view -> toggle.toggle());
    }

    private static void addActionButton(
            Activity activity,
            LinearLayout parent,
            String label,
            int color,
            View.OnClickListener listener) {
        Button button = new Button(activity);
        button.setText(label);
        button.setTextColor(color);
        button.setTextSize(14);
        button.setAllCaps(false);
        button.setMinHeight(dp(activity, 48));
        button.setBackgroundResource(selectableBorderless(activity));
        button.setOnClickListener(listener);
        parent.addView(button, new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1.0f));
    }

    private static void setAll(Switch[] switches, boolean enabled) {
        for (int index = 0; index < KEYS.length; index++) {
            MorpheRuntime.setEnabled(KEYS[index], enabled);
            switches[index].setChecked(enabled);
        }
    }

    private static int screenColor(Activity activity) {
        return themeColor(
                activity,
                android.R.attr.colorBackground,
                isNight(activity) ? Color.BLACK : Color.rgb(244, 245, 247));
    }

    private static boolean isNight(Activity activity) {
        int nightMode = activity.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return nightMode == Configuration.UI_MODE_NIGHT_YES;
    }

    private static int themeColor(Activity activity, int attribute, int fallback) {
        TypedValue value = new TypedValue();
        if (!activity.getTheme().resolveAttribute(attribute, value, true)) {
            return fallback;
        }
        if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data;
        }
        return value.resourceId == 0 ? fallback : activity.getColor(value.resourceId);
    }

    private static int selectableBorderless(Activity activity) {
        TypedValue background = new TypedValue();
        return activity.getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless,
                background,
                true) ? background.resourceId : 0;
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
