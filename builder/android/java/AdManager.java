package __PACKAGE_NAME__;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class AdManager {
    private static final String TAG = "AdManager";
    private static final String KEY_AD_CONFIG_JSON = "ad_config_json";
    private static final long WATERFALL_TIMEOUT_MS = 5000L;

    public interface BannerHeightListener {
        void onBannerHeightChanged(int heightPx);
    }

    public interface AdConfigListener {
        void onAdConfigUpdated(@NonNull JSONObject gameBridgeConfig);
    }

    public interface InterstitialResult {
        void onFinished();
    }

    public interface RewardedResult {
        void onFinished(boolean rewarded);
    }

    private final MainActivity activity;
    private final ViewGroup bannerContainer;
    private final BannerHeightListener bannerHeightListener;
    private final AdConfigListener adConfigListener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final Map<String, AdAdapter> adapters = new HashMap<>();

    @Nullable private AdConfig currentConfig = null;
    @NonNull private String configSource = "none"; // "fresh" | "cached" | "none"
    @NonNull private String activeNetwork = "";
    @NonNull private String activeEnv = "";
    @NonNull private String activeBannerUnit = "";
    @NonNull private String lastError = "";
    private boolean bannerWanted = false;

    private final AtomicInteger bannerAttemptId = new AtomicInteger(0);
    private final AtomicInteger interstitialAttemptId = new AtomicInteger(0);
    private final AtomicInteger rewardedAttemptId = new AtomicInteger(0);

    public AdManager(
            @NonNull MainActivity activity,
            @NonNull ViewGroup bannerContainer,
            @NonNull BannerHeightListener bannerHeightListener,
            @NonNull AdConfigListener adConfigListener
    ) {
        this.activity = activity;
        this.bannerContainer = bannerContainer;
        this.bannerHeightListener = bannerHeightListener;
        this.adConfigListener = adConfigListener;

        AdMobAdapter admob = new AdMobAdapter();
        UnityAdsAdapter unity = new UnityAdsAdapter();
        adapters.put(admob.getCode(), admob);
        adapters.put(unity.getCode(), unity);

        loadCachedConfig();
    }

    private void loadCachedConfig() {
        try {
            SharedPreferences prefs = activity.getSharedPreferences(
                    DailyDropMessagingService.PREFS_NAME, Context.MODE_PRIVATE);
            String saved = prefs.getString(KEY_AD_CONFIG_JSON, null);
            if (saved == null || saved.trim().isEmpty()) {
                configSource = "none";
                currentConfig = null;
                return;
            }
            AdConfig parsed = AdConfig.parse(saved);
            if (parsed == null) {
                configSource = "none";
                currentConfig = null;
                lastError = "cached_config_invalid";
                return;
            }
            currentConfig = parsed;
            configSource = "cached";
            lastError = "";
            if (BuildConfig.DEBUG) Log.d(TAG, "Loaded cached ad config (mode=" + parsed.mode + ", enabled=" + parsed.enabled + ")");
            initializeEnabledNetworks(parsed);
        } catch (Exception e) {
            configSource = "none";
            currentConfig = null;
            lastError = "cached_config_error";
        }
    }

    public void setAdConfig(@Nullable String rawJson) {
        final AdConfig parsed = AdConfig.parse(rawJson);
        if (parsed == null) {
            lastError = "invalid_ad_config";
            if (BuildConfig.DEBUG) Log.w(TAG, "Ignored invalid ad config JSON");
            return;
        }

        mainHandler.post(() -> {
            try {
                SharedPreferences prefs = activity.getSharedPreferences(
                        DailyDropMessagingService.PREFS_NAME, Context.MODE_PRIVATE);
                prefs.edit().putString(KEY_AD_CONFIG_JSON, parsed.rawJson).apply();
            } catch (Exception ignored) {}

            currentConfig = parsed;
            configSource = "fresh";
            lastError = "";

            if (BuildConfig.DEBUG) {
                Log.d(TAG, "Applied fresh ad config (mode=" + parsed.mode + ", enabled=" + parsed.enabled + ")");
            }

            // Emit updated GameBridge.config to JS immediately
            adConfigListener.onAdConfigUpdated(parsed.toGameBridgeConfigJson());

            if (!parsed.enabled) {
                hideBannerInternal(false);
                return;
            }

            initializeEnabledNetworks(parsed);

            // If banner is currently showing from a network that is now disabled, refresh it
            if (bannerWanted) {
                if (!activeNetwork.isEmpty() && !isNetworkEligible(parsed, activeNetwork, "banner")) {
                    hideBannerInternal(true);
                    startBannerFlow(parsed);
                } else if (activeNetwork.isEmpty()) {
                    startBannerFlow(parsed);
                }
            }
        });
    }

    @NonNull
    public String getGameBridgeConfigJson() {
        AdConfig cfg = currentConfig;
        if (cfg == null) {
            JSONObject obj = new JSONObject();
            try {
                obj.put("adsEnabled", false);
                obj.put("interstitialEvery", 3);
                obj.put("interstitialMinGapSec", 90);
                obj.put("firstInterstitialLevel", 0);
            } catch (JSONException ignored) {}
            return obj.toString();
        }
        return cfg.toGameBridgeConfigJson().toString();
    }

    @NonNull
    public String getAdDebugJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("configSource", configSource);
            obj.put("mode", currentConfig != null ? currentConfig.mode : "");
            obj.put("activeNetwork", activeNetwork);
            obj.put("env", activeEnv);
            obj.put("bannerUnit", activeBannerUnit);
            obj.put("lastError", lastError);
        } catch (JSONException ignored) {}
        return obj.toString();
    }

    public void showBanner() {
        mainHandler.post(() -> {
            bannerWanted = true;
            AdConfig cfg = currentConfig;
            if (cfg == null || !cfg.enabled) {
                lastError = cfg == null ? "no_ad_config" : "ads_disabled";
                hideBannerInternal(true);
                return;
            }
            startBannerFlow(cfg);
        });
    }

    public void hideBanner() {
        mainHandler.post(() -> hideBannerInternal(false));
    }

    private void hideBannerInternal(boolean keepWanted) {
        bannerAttemptId.incrementAndGet();
        if (!keepWanted) {
            bannerWanted = false;
        }
        for (AdAdapter adapter : adapters.values()) {
            adapter.hideBanner(activity, bannerContainer);
        }
        bannerContainer.removeAllViews();
        bannerContainer.setVisibility(View.GONE);
        activeNetwork = "";
        activeEnv = "";
        activeBannerUnit = "";
        bannerHeightListener.onBannerHeightChanged(0);
    }

    public void showInterstitial(@NonNull InterstitialResult result) {
        final AtomicBoolean completed = new AtomicBoolean(false);
        final Runnable finishOnce = () -> {
            if (completed.compareAndSet(false, true)) {
                mainHandler.post(result::onFinished);
            }
        };

        mainHandler.post(() -> {
            AdConfig cfg = currentConfig;
            if (cfg == null || !cfg.enabled) {
                lastError = cfg == null ? "no_ad_config" : "ads_disabled";
                finishOnce.run();
                return;
            }
            List<AdConfig.NetworkConfig> candidates = selectCandidates(cfg, "interstitial");
            if (candidates.isEmpty()) {
                lastError = "no_eligible_interstitial_network";
                finishOnce.run();
                return;
            }
            final int attemptId = interstitialAttemptId.incrementAndGet();
            tryInterstitialWaterfall(attemptId, candidates, 0, finishOnce);
        });
    }

    public void showRewarded(@NonNull RewardedResult result) {
        final AtomicBoolean completed = new AtomicBoolean(false);
        final RewardedResult finishOnce = (rewarded) -> {
            if (completed.compareAndSet(false, true)) {
                mainHandler.post(() -> result.onFinished(rewarded));
            }
        };

        mainHandler.post(() -> {
            AdConfig cfg = currentConfig;
            if (cfg == null || !cfg.enabled) {
                lastError = cfg == null ? "no_ad_config" : "ads_disabled";
                finishOnce.onFinished(false);
                return;
            }
            List<AdConfig.NetworkConfig> candidates = selectCandidates(cfg, "rewarded");
            if (candidates.isEmpty()) {
                lastError = "no_eligible_rewarded_network";
                finishOnce.onFinished(false);
                return;
            }
            final int attemptId = rewardedAttemptId.incrementAndGet();
            tryRewardedWaterfall(attemptId, candidates, 0, finishOnce);
        });
    }

    private void initializeEnabledNetworks(@NonNull AdConfig cfg) {
        if (!cfg.enabled) return;
        for (AdConfig.NetworkConfig net : cfg.networks) {
            if (!net.enabled || !net.hasAnyUnit()) continue;
            AdAdapter adapter = adapters.get(net.code);
            if (adapter == null) continue;
            if (UnityAdsAdapter.CODE.equals(net.code) && net.appId.isEmpty()) {
                continue;
            }
            if (!adapter.isInitialized()) {
                adapter.initialize(activity, net, new AdAdapter.InitCallback() {
                    @Override
                    public void onInitialized() {
                        if (BuildConfig.DEBUG) Log.d(TAG, "Network initialized: " + net.code);
                    }

                    @Override
                    public void onInitFailed(@NonNull String error) {
                        lastError = error;
                        if (BuildConfig.DEBUG) Log.w(TAG, "Network init failed: " + net.code + " (" + error + ")");
                    }
                });
            }
        }
    }

    private boolean isNetworkEligible(@NonNull AdConfig cfg, @NonNull String code, @NonNull String format) {
        if (!cfg.enabled) return false;
        for (AdConfig.NetworkConfig net : cfg.networks) {
            if (net.code.equals(code)) {
                return net.enabled && !net.getUnit(format).isEmpty() && adapters.containsKey(net.code);
            }
        }
        return false;
    }

    @NonNull
    private List<AdConfig.NetworkConfig> selectCandidates(@NonNull AdConfig cfg, @NonNull String format) {
        List<AdConfig.NetworkConfig> eligible = new ArrayList<>();
        for (AdConfig.NetworkConfig net : cfg.networks) {
            if (!net.enabled) continue;
            if (!adapters.containsKey(net.code)) continue;
            if (net.getUnit(format).isEmpty()) continue;
            if (UnityAdsAdapter.CODE.equals(net.code) && net.appId.isEmpty()) continue;
            eligible.add(net);
        }
        if (eligible.isEmpty()) return eligible;

        Collections.sort(eligible, Comparator.comparingInt(a -> a.priority));

        if (AdConfig.MODE_SINGLE.equals(cfg.mode)) {
            List<AdConfig.NetworkConfig> single = new ArrayList<>(1);
            single.add(eligible.get(0));
            return single;
        }

        if (AdConfig.MODE_WEIGHTED.equals(cfg.mode)) {
            int totalWeight = 0;
            for (AdConfig.NetworkConfig net : eligible) totalWeight += Math.max(0, net.weight);
            AdConfig.NetworkConfig picked;
            if (totalWeight <= 0) {
                picked = eligible.get(random.nextInt(eligible.size()));
            } else {
                int r = random.nextInt(totalWeight);
                int acc = 0;
                picked = eligible.get(eligible.size() - 1);
                for (AdConfig.NetworkConfig net : eligible) {
                    acc += Math.max(0, net.weight);
                    if (r < acc) {
                        picked = net;
                        break;
                    }
                }
            }
            List<AdConfig.NetworkConfig> weighted = new ArrayList<>(1);
            weighted.add(picked);
            return weighted;
        }

        // Default: waterfall in ascending priority order
        return eligible;
    }

    private void startBannerFlow(@NonNull AdConfig cfg) {
        List<AdConfig.NetworkConfig> candidates = selectCandidates(cfg, "banner");
        if (candidates.isEmpty()) {
            lastError = "no_eligible_banner_network";
            hideBannerInternal(true);
            return;
        }
        final int attemptId = bannerAttemptId.incrementAndGet();
        tryBannerWaterfall(attemptId, candidates, 0);
    }

    private void tryBannerWaterfall(final int attemptId, @NonNull List<AdConfig.NetworkConfig> candidates, final int index) {
        if (attemptId != bannerAttemptId.get() || !bannerWanted) return;
        if (index >= candidates.size()) {
            activeNetwork = "";
            activeEnv = "";
            activeBannerUnit = "";
            bannerHeightListener.onBannerHeightChanged(0);
            return;
        }

        final AdConfig.NetworkConfig net = candidates.get(index);
        final AdAdapter adapter = adapters.get(net.code);
        if (adapter == null) {
            tryBannerWaterfall(attemptId, candidates, index + 1);
            return;
        }

        final AtomicBoolean movedOn = new AtomicBoolean(false);
        final Runnable timeoutRunnable = () -> {
            if (attemptId != bannerAttemptId.get()) return;
            if (movedOn.compareAndSet(false, true)) {
                lastError = net.code + "_banner_timeout";
                adapter.hideBanner(activity, bannerContainer);
                tryBannerWaterfall(attemptId, candidates, index + 1);
            }
        };
        mainHandler.postDelayed(timeoutRunnable, WATERFALL_TIMEOUT_MS);

        adapter.initialize(activity, net, new AdAdapter.InitCallback() {
            @Override
            public void onInitialized() {
                if (attemptId != bannerAttemptId.get() || movedOn.get() || !bannerWanted) return;
                adapter.showBanner(activity, bannerContainer, net, new AdAdapter.BannerCallback() {
                    @Override
                    public void onBannerLoaded(int heightPx) {
                        mainHandler.removeCallbacks(timeoutRunnable);
                        if (attemptId != bannerAttemptId.get() || !bannerWanted) return;
                        if (movedOn.compareAndSet(false, true)) {
                            activeNetwork = net.code;
                            activeEnv = net.envMode;
                            activeBannerUnit = net.getUnit("banner");
                            lastError = "";
                            bannerHeightListener.onBannerHeightChanged(Math.max(0, heightPx));
                        }
                    }

                    @Override
                    public void onBannerFailed(@NonNull String error) {
                        mainHandler.removeCallbacks(timeoutRunnable);
                        if (attemptId != bannerAttemptId.get()) return;
                        if (movedOn.compareAndSet(false, true)) {
                            lastError = error;
                            tryBannerWaterfall(attemptId, candidates, index + 1);
                        }
                    }
                });
            }

            @Override
            public void onInitFailed(@NonNull String error) {
                mainHandler.removeCallbacks(timeoutRunnable);
                if (attemptId != bannerAttemptId.get()) return;
                if (movedOn.compareAndSet(false, true)) {
                    lastError = error;
                    tryBannerWaterfall(attemptId, candidates, index + 1);
                }
            }
        });
    }

    private void tryInterstitialWaterfall(
            final int attemptId,
            @NonNull List<AdConfig.NetworkConfig> candidates,
            final int index,
            @NonNull Runnable finishOnce
    ) {
        if (attemptId != interstitialAttemptId.get()) {
            finishOnce.run();
            return;
        }
        if (index >= candidates.size()) {
            finishOnce.run();
            return;
        }

        final AdConfig.NetworkConfig net = candidates.get(index);
        final AdAdapter adapter = adapters.get(net.code);
        if (adapter == null) {
            tryInterstitialWaterfall(attemptId, candidates, index + 1, finishOnce);
            return;
        }

        final AtomicBoolean movedOn = new AtomicBoolean(false);
        final Runnable timeoutRunnable = () -> {
            if (attemptId != interstitialAttemptId.get()) return;
            if (movedOn.compareAndSet(false, true)) {
                lastError = net.code + "_interstitial_timeout";
                tryInterstitialWaterfall(attemptId, candidates, index + 1, finishOnce);
            }
        };
        mainHandler.postDelayed(timeoutRunnable, WATERFALL_TIMEOUT_MS);

        adapter.initialize(activity, net, new AdAdapter.InitCallback() {
            @Override
            public void onInitialized() {
                if (attemptId != interstitialAttemptId.get() || movedOn.get()) return;
                adapter.loadInterstitial(activity, net, new AdAdapter.LoadCallback() {
                    @Override
                    public void onLoaded() {
                        mainHandler.removeCallbacks(timeoutRunnable);
                        if (attemptId != interstitialAttemptId.get()) {
                            finishOnce.run();
                            return;
                        }
                        if (movedOn.compareAndSet(false, true)) {
                            activeNetwork = net.code;
                            activeEnv = net.envMode;
                            lastError = "";
                            adapter.showInterstitial(activity, net, (shown, error) -> {
                                if (error != null && !error.isEmpty()) lastError = error;
                                finishOnce.run();
                            });
                        }
                    }

                    @Override
                    public void onFailed(@NonNull String error) {
                        mainHandler.removeCallbacks(timeoutRunnable);
                        if (attemptId != interstitialAttemptId.get()) {
                            finishOnce.run();
                            return;
                        }
                        if (movedOn.compareAndSet(false, true)) {
                            lastError = error;
                            tryInterstitialWaterfall(attemptId, candidates, index + 1, finishOnce);
                        }
                    }
                });
            }

            @Override
            public void onInitFailed(@NonNull String error) {
                mainHandler.removeCallbacks(timeoutRunnable);
                if (attemptId != interstitialAttemptId.get()) {
                    finishOnce.run();
                    return;
                }
                if (movedOn.compareAndSet(false, true)) {
                    lastError = error;
                    tryInterstitialWaterfall(attemptId, candidates, index + 1, finishOnce);
                }
            }
        });
    }

    private void tryRewardedWaterfall(
            final int attemptId,
            @NonNull List<AdConfig.NetworkConfig> candidates,
            final int index,
            @NonNull RewardedResult finishOnce
    ) {
        if (attemptId != rewardedAttemptId.get()) {
            finishOnce.onFinished(false);
            return;
        }
        if (index >= candidates.size()) {
            finishOnce.onFinished(false);
            return;
        }

        final AdConfig.NetworkConfig net = candidates.get(index);
        final AdAdapter adapter = adapters.get(net.code);
        if (adapter == null) {
            tryRewardedWaterfall(attemptId, candidates, index + 1, finishOnce);
            return;
        }

        final AtomicBoolean movedOn = new AtomicBoolean(false);
        final Runnable timeoutRunnable = () -> {
            if (attemptId != rewardedAttemptId.get()) return;
            if (movedOn.compareAndSet(false, true)) {
                lastError = net.code + "_rewarded_timeout";
                tryRewardedWaterfall(attemptId, candidates, index + 1, finishOnce);
            }
        };
        mainHandler.postDelayed(timeoutRunnable, WATERFALL_TIMEOUT_MS);

        adapter.initialize(activity, net, new AdAdapter.InitCallback() {
            @Override
            public void onInitialized() {
                if (attemptId != rewardedAttemptId.get() || movedOn.get()) return;
                adapter.loadRewarded(activity, net, new AdAdapter.LoadCallback() {
                    @Override
                    public void onLoaded() {
                        mainHandler.removeCallbacks(timeoutRunnable);
                        if (attemptId != rewardedAttemptId.get()) {
                            finishOnce.onFinished(false);
                            return;
                        }
                        if (movedOn.compareAndSet(false, true)) {
                            activeNetwork = net.code;
                            activeEnv = net.envMode;
                            lastError = "";
                            adapter.showRewarded(activity, net, (rewarded, error) -> {
                                if (error != null && !error.isEmpty()) lastError = error;
                                finishOnce.onFinished(rewarded);
                            });
                        }
                    }

                    @Override
                    public void onFailed(@NonNull String error) {
                        mainHandler.removeCallbacks(timeoutRunnable);
                        if (attemptId != rewardedAttemptId.get()) {
                            finishOnce.onFinished(false);
                            return;
                        }
                        if (movedOn.compareAndSet(false, true)) {
                            lastError = error;
                            tryRewardedWaterfall(attemptId, candidates, index + 1, finishOnce);
                        }
                    }
                });
            }

            @Override
            public void onInitFailed(@NonNull String error) {
                mainHandler.removeCallbacks(timeoutRunnable);
                if (attemptId != rewardedAttemptId.get()) {
                    finishOnce.onFinished(false);
                    return;
                }
                if (movedOn.compareAndSet(false, true)) {
                    lastError = error;
                    tryRewardedWaterfall(attemptId, candidates, index + 1, finishOnce);
                }
            }
        });
    }

    public void onPause() {
        for (AdAdapter adapter : adapters.values()) {
            adapter.onPause();
        }
    }

    public void onResume() {
        for (AdAdapter adapter : adapters.values()) {
            adapter.onResume();
        }
    }

    public void onDestroy() {
        bannerAttemptId.incrementAndGet();
        interstitialAttemptId.incrementAndGet();
        rewardedAttemptId.incrementAndGet();
        mainHandler.removeCallbacksAndMessages(null);
        for (AdAdapter adapter : adapters.values()) {
            adapter.onDestroy();
        }
    }
}
