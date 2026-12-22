package __PACKAGE_NAME__;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class AdConfig {
    public static final String MODE_SINGLE = "single";
    public static final String MODE_WEIGHTED = "weighted";
    public static final String MODE_WATERFALL = "waterfall";

    public final boolean enabled;
    @NonNull public final String mode;
    public final int interstitialEvery;
    public final int interstitialMinGapSec;
    public final int rewardedPointsPerView;
    public final int rewardedDailyLimit;
    @NonNull public final List<NetworkConfig> networks;
    @NonNull public final String rawJson;

    public static class NetworkConfig {
        @NonNull public final String code;
        public final boolean enabled;
        @NonNull public final String envMode;
        @NonNull public final String appId;
        public final int weight;
        public final int priority;
        @NonNull public final String bannerUnit;
        @NonNull public final String interstitialUnit;
        @NonNull public final String rewardedUnit;

        public NetworkConfig(
                @NonNull String code,
                boolean enabled,
                @NonNull String envMode,
                @NonNull String appId,
                int weight,
                int priority,
                @NonNull String bannerUnit,
                @NonNull String interstitialUnit,
                @NonNull String rewardedUnit
        ) {
            this.code = code;
            this.enabled = enabled;
            this.envMode = envMode;
            this.appId = appId;
            this.weight = Math.max(0, weight);
            this.priority = Math.max(0, priority);
            this.bannerUnit = bannerUnit;
            this.interstitialUnit = interstitialUnit;
            this.rewardedUnit = rewardedUnit;
        }

        public boolean isTestMode() {
            return "test".equalsIgnoreCase(envMode);
        }

        @NonNull
        public String getUnit(@NonNull String format) {
            if ("banner".equals(format)) return bannerUnit;
            if ("interstitial".equals(format)) return interstitialUnit;
            if ("rewarded".equals(format)) return rewardedUnit;
            return "";
        }

        public boolean hasAnyUnit() {
            return !bannerUnit.isEmpty() || !interstitialUnit.isEmpty() || !rewardedUnit.isEmpty();
        }
    }

    private AdConfig(
            boolean enabled,
            @NonNull String mode,
            int interstitialEvery,
            int interstitialMinGapSec,
            int rewardedPointsPerView,
            int rewardedDailyLimit,
            @NonNull List<NetworkConfig> networks,
            @NonNull String rawJson
    ) {
        this.enabled = enabled;
        this.mode = mode;
        this.interstitialEvery = Math.max(1, interstitialEvery);
        this.interstitialMinGapSec = Math.max(0, interstitialMinGapSec);
        this.rewardedPointsPerView = Math.max(0, rewardedPointsPerView);
        this.rewardedDailyLimit = Math.max(0, rewardedDailyLimit);
        this.networks = Collections.unmodifiableList(networks);
        this.rawJson = rawJson;
    }

    @Nullable
    public static AdConfig parse(@Nullable String rawJson) {
        if (rawJson == null) return null;
        String trimmed = rawJson.trim();
        if (trimmed.isEmpty() || !trimmed.startsWith("{")) return null;

        try {
            JSONObject root = new JSONObject(trimmed);
            boolean enabled = root.optBoolean("enabled", false);

            String rawMode = optCleanString(root, "mode").toLowerCase(Locale.ROOT);
            String mode;
            if (MODE_SINGLE.equals(rawMode) || MODE_WEIGHTED.equals(rawMode) || MODE_WATERFALL.equals(rawMode)) {
                mode = rawMode;
            } else {
                mode = MODE_WATERFALL;
            }

            JSONObject inter = root.optJSONObject("interstitial");
            int every = inter != null ? safeInt(inter, "everyNActions", 3) : 3;
            int minGap = inter != null ? safeInt(inter, "minGapSeconds", 60) : 60;

            JSONObject rew = root.optJSONObject("rewarded");
            int points = rew != null ? safeInt(rew, "pointsPerView", 0) : 0;
            int dailyLimit = rew != null ? safeInt(rew, "dailyLimit", 0) : 0;

            List<NetworkConfig> list = new ArrayList<>();
            JSONArray nets = root.optJSONArray("networks");
            if (nets != null) {
                for (int i = 0; i < nets.length(); i++) {
                    JSONObject obj = nets.optJSONObject(i);
                    if (obj == null) continue;
                    String code = optCleanString(obj, "code").toLowerCase(Locale.ROOT);
                    if (code.isEmpty()) continue;

                    boolean netEnabled = obj.optBoolean("enabled", false);
                    String envRaw = optCleanString(obj, "envMode").toLowerCase(Locale.ROOT);
                    String envMode = "test".equals(envRaw) ? "test" : "live";
                    String appId = optCleanString(obj, "appId");
                    int weight = safeInt(obj, "weight", 1);
                    int priority = safeInt(obj, "priority", 999);

                    JSONObject units = obj.optJSONObject("units");
                    String banner = units != null ? optCleanString(units, "banner") : "";
                    String interstitial = units != null ? optCleanString(units, "interstitial") : "";
                    String rewarded = units != null ? optCleanString(units, "rewarded") : "";

                    list.add(new NetworkConfig(
                            code, netEnabled, envMode, appId, weight, priority, banner, interstitial, rewarded
                    ));
                }
            }

            return new AdConfig(enabled, mode, every, minGap, points, dailyLimit, list, root.toString());
        } catch (JSONException e) {
            return null;
        }
    }

    @NonNull
    public JSONObject toGameBridgeConfigJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("adsEnabled", enabled);
            obj.put("interstitialEvery", interstitialEvery);
            obj.put("interstitialMinGapSec", interstitialMinGapSec);
            obj.put("firstInterstitialLevel", 0);
        } catch (JSONException ignored) {}
        return obj;
    }

    @NonNull
    private static String optCleanString(@NonNull JSONObject obj, @NonNull String key) {
        if (!obj.has(key) || obj.isNull(key)) return "";
        Object val = obj.opt(key);
        if (val == null) return "";
        String s = String.valueOf(val).trim();
        return "null".equalsIgnoreCase(s) ? "" : s;
    }

    private static int safeInt(@NonNull JSONObject obj, @NonNull String key, int fallback) {
        if (!obj.has(key) || obj.isNull(key)) return fallback;
        Object val = obj.opt(key);
        if (val instanceof Number) {
            double d = ((Number) val).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) return fallback;
            return (int) Math.round(d);
        }
        try {
            return Integer.parseInt(String.valueOf(val).trim());
        } catch (Exception e) {
            return fallback;
        }
    }
}
