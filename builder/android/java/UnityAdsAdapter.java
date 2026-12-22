package __PACKAGE_NAME__;

import android.app.Activity;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.unity3d.ads.IUnityAdsInitializationListener;
import com.unity3d.ads.IUnityAdsLoadListener;
import com.unity3d.ads.IUnityAdsShowListener;
import com.unity3d.ads.UnityAds;
import com.unity3d.ads.UnityAdsShowOptions;
import com.unity3d.services.banners.BannerErrorInfo;
import com.unity3d.services.banners.BannerView;
import com.unity3d.services.banners.UnityBannerSize;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class UnityAdsAdapter implements AdAdapter {
    private static final String TAG = "UnityAdsAdapter";
    public static final String CODE = "unity";

    private boolean initialized = false;
    private boolean initializing = false;
    @Nullable private String initializedKey = null;
    private final List<InitCallback> initWaiters = new ArrayList<>();

    @Nullable private BannerView bannerView = null;
    private final AtomicInteger bannerGen = new AtomicInteger(0);

    @Nullable private String loadedInterstitialUnit = null;
    @Nullable private String loadedRewardedUnit = null;

    @Override
    @NonNull
    public String getCode() {
        return CODE;
    }

    @Override
    public boolean isInitialized() {
        return initialized && UnityAds.isInitialized();
    }

    @Override
    public void initialize(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull InitCallback callback) {
        if (config.appId.isEmpty()) {
            callback.onInitFailed("unity_empty_game_id");
            return;
        }
        final boolean testMode = config.isTestMode();
        final String key = config.appId + "|" + testMode;

        activity.runOnUiThread(() -> {
            if (initialized && UnityAds.isInitialized()) {
                if (BuildConfig.DEBUG && initializedKey != null && !initializedKey.equals(key)) {
                    Log.w(TAG, "Unity Ads already initialized in this process with a different gameId/envMode; restart app to apply.");
                }
                callback.onInitialized();
                return;
            }
            initWaiters.add(callback);
            if (initializing) return;
            initializing = true;
            initializedKey = key;

            try {
                UnityAds.initialize(activity.getApplicationContext(), config.appId, testMode, new IUnityAdsInitializationListener() {
                    @Override
                    public void onInitializationComplete() {
                        activity.runOnUiThread(() -> {
                            initialized = true;
                            initializing = false;
                            if (BuildConfig.DEBUG) Log.d(TAG, "Unity Ads initialized (testMode=" + testMode + ")");
                            List<InitCallback> copy = new ArrayList<>(initWaiters);
                            initWaiters.clear();
                            for (InitCallback cb : copy) cb.onInitialized();
                        });
                    }

                    @Override
                    public void onInitializationFailed(UnityAds.UnityAdsInitializationError error, String message) {
                        activity.runOnUiThread(() -> {
                            initialized = false;
                            initializing = false;
                            initializedKey = null;
                            String err = "unity_init_" + (error != null ? error.name() : "error");
                            if (BuildConfig.DEBUG) Log.w(TAG, "Unity Ads init failed: " + err + " " + message);
                            List<InitCallback> copy = new ArrayList<>(initWaiters);
                            initWaiters.clear();
                            for (InitCallback cb : copy) cb.onInitFailed(err);
                        });
                    }
                });
            } catch (Exception e) {
                initializing = false;
                initializedKey = null;
                if (BuildConfig.DEBUG) Log.w(TAG, "Unity Ads init exception", e);
                List<InitCallback> copy = new ArrayList<>(initWaiters);
                initWaiters.clear();
                for (InitCallback cb : copy) cb.onInitFailed("unity_init_exception");
            }
        });
    }

    @Override
    public void showBanner(@NonNull Activity activity, @NonNull ViewGroup container, @NonNull AdConfig.NetworkConfig config, @NonNull BannerCallback callback) {
        final String unitId = config.getUnit("banner");
        if (unitId.isEmpty()) {
            callback.onBannerFailed("unity_empty_banner_unit");
            return;
        }
        final int gen = bannerGen.incrementAndGet();
        activity.runOnUiThread(() -> {
            if (gen != bannerGen.get()) return;
            destroyBannerInternal(container);
            try {
                final BannerView view = new BannerView(activity, unitId, new UnityBannerSize(320, 50));
                view.setListener(new BannerView.IListener() {
                    @Override
                    public void onBannerLoaded(BannerView bannerAdView) {
                        activity.runOnUiThread(() -> {
                            if (gen != bannerGen.get()) {
                                bannerAdView.destroy();
                                return;
                            }
                            if (bannerAdView.getParent() instanceof ViewGroup) {
                                ((ViewGroup) bannerAdView.getParent()).removeView(bannerAdView);
                            }
                            container.removeAllViews();
                            container.addView(bannerAdView);
                            container.setVisibility(View.VISIBLE);
                            bannerAdView.post(() -> {
                                if (gen != bannerGen.get()) return;
                                int h = bannerAdView.getHeight();
                                if (h <= 0) {
                                    h = dpToPx(activity, 50);
                                }
                                if (BuildConfig.DEBUG) Log.d(TAG, "Unity banner loaded, heightPx=" + h);
                                callback.onBannerLoaded(h);
                            });
                        });
                    }

                    @Override
                    public void onBannerShown(BannerView bannerAdView) {
                        // Height already reported on load
                    }

                    @Override
                    public void onBannerClick(BannerView bannerAdView) {
                        // No-op
                    }

                    @Override
                    public void onBannerFailedToLoad(BannerView bannerAdView, BannerErrorInfo errorInfo) {
                        activity.runOnUiThread(() -> {
                            if (gen != bannerGen.get()) return;
                            destroyBannerInternal(container);
                            String err = "unity_banner_" + (errorInfo != null && errorInfo.errorCode != null ? errorInfo.errorCode.name() : "error");
                            if (BuildConfig.DEBUG) Log.w(TAG, "Unity banner failed: " + (errorInfo != null ? errorInfo.errorMessage : err));
                            callback.onBannerFailed(err);
                        });
                    }

                    @Override
                    public void onBannerLeftApplication(BannerView bannerAdView) {
                        // No-op
                    }
                });
                bannerView = view;
                view.load();
            } catch (Exception e) {
                destroyBannerInternal(container);
                if (BuildConfig.DEBUG) Log.w(TAG, "Unity banner exception", e);
                callback.onBannerFailed("unity_banner_exception");
            }
        });
    }

    @Override
    public void hideBanner(@NonNull Activity activity, @NonNull ViewGroup container) {
        bannerGen.incrementAndGet();
        activity.runOnUiThread(() -> destroyBannerInternal(container));
    }

    private void destroyBannerInternal(@NonNull ViewGroup container) {
        if (bannerView != null) {
            try {
                if (bannerView.getParent() instanceof ViewGroup) {
                    ((ViewGroup) bannerView.getParent()).removeView(bannerView);
                }
                bannerView.destroy();
            } catch (Exception ignored) {}
            bannerView = null;
        }
        container.removeAllViews();
        container.setVisibility(View.GONE);
    }

    @Override
    public void loadInterstitial(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull LoadCallback callback) {
        final String unitId = config.getUnit("interstitial");
        if (unitId.isEmpty()) {
            callback.onFailed("unity_empty_interstitial_unit");
            return;
        }
        loadedInterstitialUnit = null;
        try {
            UnityAds.load(unitId, new IUnityAdsLoadListener() {
                @Override
                public void onUnityAdsAdLoaded(String placementId) {
                    activity.runOnUiThread(() -> {
                        loadedInterstitialUnit = unitId;
                        if (BuildConfig.DEBUG) Log.d(TAG, "Unity interstitial loaded");
                        callback.onLoaded();
                    });
                }

                @Override
                public void onUnityAdsFailedToLoad(String placementId, UnityAds.UnityAdsLoadError error, String message) {
                    activity.runOnUiThread(() -> {
                        loadedInterstitialUnit = null;
                        String err = "unity_interstitial_" + (error != null ? error.name() : "error");
                        if (BuildConfig.DEBUG) Log.w(TAG, "Unity interstitial load failed: " + err + " " + message);
                        callback.onFailed(err);
                    });
                }
            });
        } catch (Exception e) {
            loadedInterstitialUnit = null;
            callback.onFailed("unity_interstitial_load_exception");
        }
    }

    @Override
    public void showInterstitial(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull ShowCallback callback) {
        final String unitId = loadedInterstitialUnit;
        loadedInterstitialUnit = null;
        if (unitId == null || unitId.isEmpty()) {
            callback.onDone(false, "unity_interstitial_not_loaded");
            return;
        }
        final AtomicBoolean finished = new AtomicBoolean(false);
        activity.runOnUiThread(() -> {
            try {
                UnityAds.show(activity, unitId, new UnityAdsShowOptions(), new IUnityAdsShowListener() {
                    @Override
                    public void onUnityAdsShowFailure(String placementId, UnityAds.UnityAdsShowError error, String message) {
                        if (finished.compareAndSet(false, true)) {
                            String err = "unity_interstitial_show_" + (error != null ? error.name() : "error");
                            callback.onDone(false, err);
                        }
                    }

                    @Override
                    public void onUnityAdsShowStart(String placementId) {
                        // No-op
                    }

                    @Override
                    public void onUnityAdsShowClick(String placementId) {
                        // No-op
                    }

                    @Override
                    public void onUnityAdsShowComplete(String placementId, UnityAds.UnityAdsShowCompletionState state) {
                        if (finished.compareAndSet(false, true)) {
                            callback.onDone(true, null);
                        }
                    }
                });
            } catch (Exception e) {
                if (finished.compareAndSet(false, true)) {
                    callback.onDone(false, "unity_interstitial_show_exception");
                }
            }
        });
    }

    @Override
    public void loadRewarded(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull LoadCallback callback) {
        final String unitId = config.getUnit("rewarded");
        if (unitId.isEmpty()) {
            callback.onFailed("unity_empty_rewarded_unit");
            return;
        }
        loadedRewardedUnit = null;
        try {
            UnityAds.load(unitId, new IUnityAdsLoadListener() {
                @Override
                public void onUnityAdsAdLoaded(String placementId) {
                    activity.runOnUiThread(() -> {
                        loadedRewardedUnit = unitId;
                        if (BuildConfig.DEBUG) Log.d(TAG, "Unity rewarded loaded");
                        callback.onLoaded();
                    });
                }

                @Override
                public void onUnityAdsFailedToLoad(String placementId, UnityAds.UnityAdsLoadError error, String message) {
                    activity.runOnUiThread(() -> {
                        loadedRewardedUnit = null;
                        String err = "unity_rewarded_" + (error != null ? error.name() : "error");
                        if (BuildConfig.DEBUG) Log.w(TAG, "Unity rewarded load failed: " + err + " " + message);
                        callback.onFailed(err);
                    });
                }
            });
        } catch (Exception e) {
            loadedRewardedUnit = null;
            callback.onFailed("unity_rewarded_load_exception");
        }
    }

    @Override
    public void showRewarded(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull RewardedCallback callback) {
        final String unitId = loadedRewardedUnit;
        loadedRewardedUnit = null;
        if (unitId == null || unitId.isEmpty()) {
            callback.onComplete(false, "unity_rewarded_not_loaded");
            return;
        }
        final AtomicBoolean finished = new AtomicBoolean(false);
        activity.runOnUiThread(() -> {
            try {
                UnityAds.show(activity, unitId, new UnityAdsShowOptions(), new IUnityAdsShowListener() {
                    @Override
                    public void onUnityAdsShowFailure(String placementId, UnityAds.UnityAdsShowError error, String message) {
                        if (finished.compareAndSet(false, true)) {
                            String err = "unity_rewarded_show_" + (error != null ? error.name() : "error");
                            callback.onComplete(false, err);
                        }
                    }

                    @Override
                    public void onUnityAdsShowStart(String placementId) {
                        // No-op
                    }

                    @Override
                    public void onUnityAdsShowClick(String placementId) {
                        // No-op
                    }

                    @Override
                    public void onUnityAdsShowComplete(String placementId, UnityAds.UnityAdsShowCompletionState state) {
                        if (finished.compareAndSet(false, true)) {
                            boolean completed = state == UnityAds.UnityAdsShowCompletionState.COMPLETED;
                            if (BuildConfig.DEBUG) Log.d(TAG, "Unity rewarded complete, completed=" + completed);
                            callback.onComplete(completed, null);
                        }
                    }
                });
            } catch (Exception e) {
                if (finished.compareAndSet(false, true)) {
                    callback.onComplete(false, "unity_rewarded_show_exception");
                }
            }
        });
    }

    @Override
    public void onPause() {
        // Unity Ads manages its own activity lifecycle
    }

    @Override
    public void onResume() {
        // Unity Ads manages its own activity lifecycle
    }

    @Override
    public void onDestroy() {
        bannerGen.incrementAndGet();
        if (bannerView != null) {
            try { bannerView.destroy(); } catch (Exception ignored) {}
            bannerView = null;
        }
        loadedInterstitialUnit = null;
        loadedRewardedUnit = null;
    }

    private int dpToPx(@NonNull Activity activity, int dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, activity.getResources().getDisplayMetrics()));
    }
}
