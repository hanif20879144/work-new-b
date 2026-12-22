package __PACKAGE_NAME__;

import android.Manifest;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.webkit.WebView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.getcapacitor.BridgeActivity;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.ref.WeakReference;

public class MainActivity extends BridgeActivity {
    private static final String TAG = "DailyDropMain";

    private static WeakReference<MainActivity> activeInstance = new WeakReference<>(null);
    private static JSONObject pendingTokenDetail = null;
    private static JSONObject pendingPushOpenDetail = null;

    private boolean bridgeReady = false;
    private String pendingPermissionReqId = null;

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                String reqId = pendingPermissionReqId;
                pendingPermissionReqId = null;
                if (reqId != null) {
                    resolveJsCallback(reqId, granted);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        activeInstance = new WeakReference<>(this);

        DailyDropMessagingService.ensureNotificationChannel(getApplicationContext());

        if (this.bridge != null && this.bridge.getWebView() != null) {
            WebView webView = this.bridge.getWebView();
            webView.addJavascriptInterface(new GameBridgeNative(this), "__GB_NATIVE__");
        }

        handlePushIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handlePushIntent(intent);
    }

    @Override
    public void onDestroy() {
        MainActivity current = activeInstance.get();
        if (current == this) {
            activeInstance.clear();
        }
        bridgeReady = false;
        super.onDestroy();
    }

    void markBridgeReady() {
        runOnUiThread(() -> {
            bridgeReady = true;
            flushPendingEvents();
        });
    }

    void requestNotificationPermission(@NonNull String reqId) {
        runOnUiThread(() -> {
            if (pendingPermissionReqId != null) {
                resolveJsCallback(pendingPermissionReqId, false);
            }
            pendingPermissionReqId = reqId;
            try {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            } catch (Exception e) {
                pendingPermissionReqId = null;
                resolveJsCallback(reqId, false);
            }
        });
    }

    private void handlePushIntent(@Nullable Intent intent) {
        if (intent == null) return;
        Bundle extras = intent.getExtras();
        if (extras == null) return;

        String screen = readExtraString(extras, "screen");
        String ref = readExtraString(extras, "ref");
        String link = readExtraString(extras, "link");
        boolean fromPush = extras.getBoolean("from_push", false);

        if (!fromPush && screen == null && ref == null && link == null) {
            return;
        }

        // Consume extras so screen rotation or resuming does not re-fire the same tap
        intent.removeExtra("from_push");
        intent.removeExtra("screen");
        intent.removeExtra("ref");
        intent.removeExtra("link");

        try {
            JSONObject detail = new JSONObject();
            detail.put("screen", screen != null ? screen : JSONObject.NULL);
            detail.put("ref", ref != null ? ref : JSONObject.NULL);
            detail.put("link", link != null ? link : JSONObject.NULL);
            pendingPushOpenDetail = detail;
            flushPendingEvents();
        } catch (JSONException e) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Could not serialize push-open event", e);
            }
        }
    }

    @Nullable
    private String readExtraString(@NonNull Bundle extras, @NonNull String key) {
        if (!extras.containsKey(key)) return null;
        Object val = extras.get(key);
        if (val == null) return null;
        String s = String.valueOf(val).trim();
        return s.isEmpty() ? null : s;
    }

    static void dispatchOrQueueToken(@NonNull JSONObject detail) {
        MainActivity activity = activeInstance.get();
        if (activity != null && activity.bridgeReady) {
            activity.dispatchJsEvent("gamebridge:token", detail);
        } else {
            pendingTokenDetail = detail;
        }
    }

    private void flushPendingEvents() {
        if (!bridgeReady) return;
        if (pendingTokenDetail != null) {
            JSONObject token = pendingTokenDetail;
            pendingTokenDetail = null;
            dispatchJsEvent("gamebridge:token", token);
        }
        if (pendingPushOpenDetail != null) {
            JSONObject push = pendingPushOpenDetail;
            pendingPushOpenDetail = null;
            dispatchJsEvent("gamebridge:push-open", push);
        }
    }

    void dispatchJsEvent(@NonNull String eventName, @NonNull JSONObject detail) {
        runOnUiThread(() -> {
            if (this.bridge == null || this.bridge.getWebView() == null) return;
            String js = "(function(){try{" +
                    "if(window.__GB_EMIT__){window.__GB_EMIT__(" + JSONObject.quote(eventName) + "," + detail.toString() + ");}" +
                    "else{window.dispatchEvent(new CustomEvent(" + JSONObject.quote(eventName) + ",{detail:" + detail.toString() + "}));}" +
                    "}catch(e){}})();";
            this.bridge.getWebView().evaluateJavascript(js, null);
        });
    }

    void resolveJsCallback(@NonNull String reqId, @Nullable Object value) {
        runOnUiThread(() -> {
            if (this.bridge == null || this.bridge.getWebView() == null) return;
            String serialized;
            if (value == null) {
                serialized = "null";
            } else if (value instanceof Boolean) {
                serialized = ((Boolean) value) ? "true" : "false";
            } else if (value instanceof Number) {
                serialized = String.valueOf(value);
            } else {
                serialized = JSONObject.quote(String.valueOf(value));
            }
            String js = "(function(){try{" +
                    "if(window.__GB_RESOLVE__){window.__GB_RESOLVE__(" + JSONObject.quote(reqId) + "," + serialized + ");}" +
                    "}catch(e){}})();";
            this.bridge.getWebView().evaluateJavascript(js, null);
        });
    }
}
