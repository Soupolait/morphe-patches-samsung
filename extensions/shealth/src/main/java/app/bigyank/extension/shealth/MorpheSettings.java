package app.bigyank.extension.shealth;

import android.app.Activity;
import android.app.AlertDialog;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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
    };

    private static final String[] LABELS = {
            "Contournement Knox",
            "Contournement du compte Samsung",
            "Masquer les promotions (cartes et menu)",
            "Bloquer les diagnostics Samsung",
            "Partage de données hors Samsung",
            "Retour après la connexion Web",
            "Bloquer Health/UEP analytics",
            "Bloquer Firebase analytics",
            "Bloquer OpenTelemetry/BWell",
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
                        return createRow(activity);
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
        boolean[] checked = new boolean[KEYS.length];
        for (int index = 0; index < KEYS.length; index++) {
            checked[index] = MorpheRuntime.isEnabled(KEYS[index]);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(activity);
        builder.setTitle("Patchs Morphe");
        builder.setMessage("Knox et le compte Samsung peuvent nécessiter un redémarrage de l’application.");
        builder.setMultiChoiceItems(LABELS, checked, (dialog, index, selected) ->
                MorpheRuntime.setEnabled(KEYS[index], selected));
        builder.setPositiveButton("Fermer", null);
        builder.setNegativeButton("Tout désactiver", (dialog, which) -> {
            for (String key : KEYS) {
                MorpheRuntime.setEnabled(key, false);
            }
        });
        builder.setNeutralButton("Tout activer", (dialog, which) -> {
            for (String key : KEYS) {
                MorpheRuntime.setEnabled(key, true);
            }
        });
        builder.show();
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
