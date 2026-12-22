package __PACKAGE_NAME__;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.webkit.JavascriptInterface;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.browser.customtabs.CustomTabColorSchemeParams;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.messaging.FirebaseMessaging;

public class GameBridgeNative {
    private static final String TAG = "GameBridgeNative";
    private static final String KEY_PERMISSION_ASKED = "notif_permission_asked";
    private static final int TOOLBAR_COLOR = Color.parseColor("#6C3CF0");

    private final MainActivity activity;

    public GameBridgeNative(@NonNull MainActivity activity) {
        this.activity = activity;
    }

    @JavascriptInterface
    public void onBridgeReady() {
        activity.markBridgeReady();
    }

    // ---- Multi-network runtime AdManager methods ----

    @JavascriptInterface
    public void setAdConfig(@Nullable String json) {
        AdManager mgr = activity.getAdManager();
        if (mgr != null) {
            mgr.setAdConfig(json);
        }
    }

    @JavascriptInterface
    public String getGameBridgeConfig() {
        AdManager mgr = activity.getAdManager();
        if (mgr != null) {
            return mgr.getGameBridgeConfigJson();
        }
        return "{\"adsEnabled\":false,\"interstitialEvery\":3,\"interstitialMinGapSec\":90,\"firstInterstitialLevel\":0}";
    }

    @JavascriptInterface
    public String getAdDebug() {
        AdManager mgr = activity.getAdManager();
        if (mgr != null) {
            return mgr.getAdDebugJson();
        }
        return "{\"configSource\":\"none\",\"mode\":\"\",\"activeNetwork\":\"\",\"env\":\"\",\"bannerUnit\":\"\",\"lastError\":\"ad_manager_unavailable\"}";
    }

    @JavascriptInterface
    public void showBanner() {
        AdManager mgr = activity.getAdManager();
        if (mgr != null) {
            mgr.showBanner();
        }
    }

    @JavascriptInterface
    public void hideBanner() {
        AdManager mgr = activity.getAdManager();
        if (mgr != null) {
            mgr.hideBanner();
        }
    }

    @JavascriptInterface
    public void showInterstitial(@NonNull String reqId) {
        AdManager mgr = activity.getAdManager();
        if (mgr == null) {
            activity.resolveJsCallback(reqId, null);
            return;
        }
        mgr.showInterstitial(() -> activity.resolveJsCallback(reqId, null));
    }

    @JavascriptInterface
    public void showRewarded(@NonNull String reqId) {
        AdManager mgr = activity.getAdManager();
        if (mgr == null) {
            activity.resolveJsCallback(reqId, false);
            return;
        }
        mgr.showRewarded(rewarded -> activity.resolveJsCallback(reqId, rewarded));
    }

    // ---- Firebase Push Notification methods ----

    @JavascriptInterface
    public String getNotificationPermissionSync() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED) {
                return "granted";
            }
            SharedPreferences prefs = activity.getSharedPreferences(
                    DailyDropMessagingService.PREFS_NAME, MainActivity.MODE_PRIVATE);
            boolean asked = prefs.getBoolean(KEY_PERMISSION_ASKED, false);
            return asked ? "denied" : "default";
        }
        return NotificationManagerCompat.from(activity).areNotificationsEnabled()
                ? "granted"
                : "denied";
    }

    @JavascriptInterface
    public void requestNotificationPermission(@NonNull String reqId) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            activity.resolveJsCallback(reqId, true);
            return;
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
            activity.resolveJsCallback(reqId, true);
            return;
        }
        SharedPreferences prefs = activity.getSharedPreferences(
                DailyDropMessagingService.PREFS_NAME, MainActivity.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_PERMISSION_ASKED, true).apply();
        activity.requestNotificationPermission(reqId);
    }

    @JavascriptInterface
    public void getFcmToken(@NonNull String reqId) {
        try {
            FirebaseMessaging.getInstance().getToken()
                    .addOnCompleteListener(task -> {
                        if (task.isSuccessful() && task.getResult() != null) {
                            String token = task.getResult();
                            DailyDropMessagingService.saveToken(activity.getApplicationContext(), token);
                            if (BuildConfig.DEBUG) {
                                Log.d(TAG, "FCM token: " + token);
                            }
                            activity.resolveJsCallback(reqId, token);
                        } else {
                            String cached = DailyDropMessagingService.getSavedToken(activity.getApplicationContext());
                            activity.resolveJsCallback(reqId, cached);
                        }
                    });
        } catch (Exception e) {
            String cached = DailyDropMessagingService.getSavedToken(activity.getApplicationContext());
            activity.resolveJsCallback(reqId, cached);
        }
    }

    @JavascriptInterface
    public void openNotificationSettings() {
        activity.runOnUiThread(() -> {
            try {
                Intent intent = new Intent();
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    intent.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    intent.putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName());
                } else {
                    intent.setAction("android.settings.APP_NOTIFICATION_SETTINGS");
                    intent.putExtra("app_package", activity.getPackageName());
                    intent.putExtra("app_uid", activity.getApplicationInfo().uid);
                }
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
            } catch (Exception e) {
                try {
                    Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                    fallback.setData(Uri.fromParts("package", activity.getPackageName(), null));
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(fallback);
                } catch (Exception ignored) {}
            }
        });
    }

    // ---- Chrome Custom Tabs ----

    @JavascriptInterface
    public void openLink(@Nullable String rawUrl) {
        if (rawUrl == null) return;
        final String trimmed = rawUrl.trim();
        if (trimmed.isEmpty()) return;

        final Uri uri;
        try {
            uri = Uri.parse(trimmed);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || host.isEmpty()) return;
            if (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http")) return;
        } catch (Exception e) {
            return;
        }

        activity.runOnUiThread(() -> {
            try {
                CustomTabColorSchemeParams colorParams = new CustomTabColorSchemeParams.Builder()
                        .setToolbarColor(TOOLBAR_COLOR)
                        .build();
                CustomTabsIntent customTabsIntent = new CustomTabsIntent.Builder()
                        .setDefaultColorSchemeParams(colorParams)
                        .setShowTitle(true)
                        .setUrlBarHidingEnabled(true)
                        .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
                        .build();
                customTabsIntent.launchUrl(activity, uri);
            } catch (ActivityNotFoundException | SecurityException e) {
                openInSystemBrowser(uri);
            } catch (Exception e) {
                openInSystemBrowser(uri);
            }
        });
    }

    private void openInSystemBrowser(@NonNull Uri uri) {
        try {
            Intent browserIntent = new Intent(Intent.ACTION_VIEW, uri);
            browserIntent.addCategory(Intent.CATEGORY_BROWSABLE);
            browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(browserIntent);
        } catch (Exception ignored) {}
    }
}
