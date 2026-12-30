package app.bigyank.extension.shealth;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;

import java.util.Map;
import java.util.WeakHashMap;

public final class MorpheSettings {
    private static final String BUTTON_TAG = "app.bigyank.morphe.settings_BUTTON";
    private static final Map<Activity, Button> BUTTONS = new WeakHashMap<>();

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
            "Masquer les promotions",
            "Bloquer les diagnostics Samsung",
            "Partage de données hors Samsung",
            "Retour après la connexion Web",
            "Bloquer Health/UEP analytics",
            "Bloquer Firebase analytics",
            "Bloquer OpenTelemetry/BWell",
    };

    private MorpheSettings() {
    }

    public static void install(Activity activity) {
        MorpheRuntime.initialize(activity);
        if (BUTTONS.get(activity) != null) {
            return;
        }

        Button button = new Button(activity);
        button.setText("Patchs Morphe");
        button.setTag(BUTTON_TAG);
        button.setAllCaps(false);
        button.setTextColor(Color.WHITE);
        button.setBackgroundColor(Color.DKGRAY);
        button.setElevation(12f);
        int horizontal = dp(activity, 20);
        int vertical = dp(activity, 10);
        button.setPadding(horizontal, vertical, horizontal, vertical);
        button.setOnClickListener(view -> show(activity));

        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        layout.topMargin = dp(activity, 72);
        activity.addContentView(button, layout);
        BUTTONS.put(activity, button);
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
