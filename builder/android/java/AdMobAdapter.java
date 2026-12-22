package __PACKAGE_NAME__;

import android.app.Activity;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.ads.AdError;
import com.google.android.gms.ads.AdListener;
import com.google.android.gms.ads.AdRequest;
import com.google.android.gms.ads.AdSize;
import com.google.android.gms.ads.AdView;
import com.google.android.gms.ads.FullScreenContentCallback;
import com.google.android.gms.ads.LoadAdError;
import com.google.android.gms.ads.MobileAds;
import com.google.android.gms.ads.interstitial.InterstitialAd;
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback;
import com.google.android.gms.ads.rewarded.RewardedAd;
import com.google.android.gms.ads.rewarded.RewardedAdLoadCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class AdMobAdapter implements AdAdapter {
    private static final String TAG = "AdMobAdapter";
    public static final String CODE = "admob";

    private boolean initialized = false;
    private boolean initializing = false;
    private final List<InitCallback> initWaiters = new ArrayList<>();

    @Nullable private AdView bannerView = null;
    private final AtomicInteger bannerGen = new AtomicInteger(0);

    @Nullable private InterstitialAd interstitialAd = null;
    @Nullable private RewardedAd rewardedAd = null;

    @Override
    @NonNull
    public String getCode() {
        return CODE;
    }

    @Override
    public boolean isInitialized() {
        return initialized;
    }

    @Override
    public void initialize(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull InitCallback callback) {
        activity.runOnUiThread(() -> {
            if (initialized) {
                callback.onInitialized();
                return;
            }
            initWaiters.add(callback);
            if (initializing) return;
            initializing = true;
            try {
                MobileAds.initialize(activity.getApplicationContext(), status -> activity.runOnUiThread(() -> {
                    initialized = true;
                    initializing = false;
                    if (BuildConfig.DEBUG) Log.d(TAG, "AdMob SDK initialized");
                    List<InitCallback> copy = new ArrayList<>(initWaiters);
                    initWaiters.clear();
                    for (InitCallback cb : copy) cb.onInitialized();
                }));
            } catch (Exception e) {
                initializing = false;
                String msg = "admob_init_exception";
                if (BuildConfig.DEBUG) Log.w(TAG, "AdMob init failed", e);
                List<InitCallback> copy = new ArrayList<>(initWaiters);
                initWaiters.clear();
                for (InitCallback cb : copy) cb.onInitFailed(msg);
            }
        });
    }

    @Override
    public void showBanner(@NonNull Activity activity, @NonNull ViewGroup container, @NonNull AdConfig.NetworkConfig config, @NonNull BannerCallback callback) {
        final String unitId = config.getUnit("banner");
        if (unitId.isEmpty()) {
            callback.onBannerFailed("admob_empty_banner_unit");
            return;
        }
        final int gen = bannerGen.incrementAndGet();
        activity.runOnUiThread(() -> {
            if (gen != bannerGen.get()) return;
            destroyBannerInternal(container);
            try {
                AdView adView = new AdView(activity);
                adView.setAdSize(AdSize.BANNER);
                adView.setAdUnitId(unitId);
                adView.setAdListener(new AdListener() {
                    @Override
                    public void onAdLoaded() {
                        if (gen != bannerGen.get()) {
                            adView.destroy();
                            return;
                        }
                        if (adView.getParent() == null) {
                            container.removeAllViews();
                            container.addView(adView);
                        }
                        container.setVisibility(View.VISIBLE);
                        adView.post(() -> {
                            if (gen != bannerGen.get()) return;
                            int h = adView.getHeight();
                            if (h <= 0) {
                                h = dpToPx(activity, AdSize.BANNER.getHeight());
                            }
                            if (BuildConfig.DEBUG) Log.d(TAG, "AdMob banner loaded, heightPx=" + h);
                            callback.onBannerLoaded(h);
                        });
                    }

                    @Override
                    public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
                        if (gen != bannerGen.get()) return;
                        destroyBannerInternal(container);
                        String err = "admob_banner_err_" + loadAdError.getCode();
                        if (BuildConfig.DEBUG) Log.w(TAG, "AdMob banner failed: " + loadAdError.getMessage());
                        callback.onBannerFailed(err);
                    }
                });
                bannerView = adView;
                adView.loadAd(new AdRequest.Builder().build());
            } catch (Exception e) {
                destroyBannerInternal(container);
                if (BuildConfig.DEBUG) Log.w(TAG, "AdMob banner exception", e);
                callback.onBannerFailed("admob_banner_exception");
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
            callback.onFailed("admob_empty_interstitial_unit");
            return;
        }
        activity.runOnUiThread(() -> {
            interstitialAd = null;
            try {
                InterstitialAd.load(activity, unitId, new AdRequest.Builder().build(), new InterstitialAdLoadCallback() {
                    @Override
                    public void onAdLoaded(@NonNull InterstitialAd ad) {
                        interstitialAd = ad;
                        if (BuildConfig.DEBUG) Log.d(TAG, "AdMob interstitial loaded");
                        callback.onLoaded();
                    }

                    @Override
                    public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
                        interstitialAd = null;
                        if (BuildConfig.DEBUG) Log.w(TAG, "AdMob interstitial load failed: " + loadAdError.getMessage());
                        callback.onFailed("admob_interstitial_err_" + loadAdError.getCode());
                    }
                });
            } catch (Exception e) {
                interstitialAd = null;
                callback.onFailed("admob_interstitial_exception");
            }
        });
    }

    @Override
    public void showInterstitial(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull ShowCallback callback) {
        activity.runOnUiThread(() -> {
            InterstitialAd ad = interstitialAd;
            interstitialAd = null;
            if (ad == null) {
                callback.onDone(false, "admob_interstitial_not_loaded");
                return;
            }
            final AtomicBoolean finished = new AtomicBoolean(false);
            ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override
                public void onAdDismissedFullScreenContent() {
                    if (finished.compareAndSet(false, true)) {
                        callback.onDone(true, null);
                    }
                }

                @Override
                public void onAdFailedToShowFullScreenContent(@NonNull AdError adError) {
                    if (finished.compareAndSet(false, true)) {
                        callback.onDone(false, "admob_interstitial_show_err_" + adError.getCode());
                    }
                }
            });
            try {
                ad.show(activity);
            } catch (Exception e) {
                if (finished.compareAndSet(false, true)) {
                    callback.onDone(false, "admob_interstitial_show_exception");
                }
            }
        });
    }

    @Override
    public void loadRewarded(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull LoadCallback callback) {
        final String unitId = config.getUnit("rewarded");
        if (unitId.isEmpty()) {
            callback.onFailed("admob_empty_rewarded_unit");
            return;
        }
        activity.runOnUiThread(() -> {
            rewardedAd = null;
            try {
                RewardedAd.load(activity, unitId, new AdRequest.Builder().build(), new RewardedAdLoadCallback() {
                    @Override
                    public void onAdLoaded(@NonNull RewardedAd ad) {
                        rewardedAd = ad;
                        if (BuildConfig.DEBUG) Log.d(TAG, "AdMob rewarded loaded");
                        callback.onLoaded();
                    }

                    @Override
                    public void onAdFailedToLoad(@NonNull LoadAdError loadAdError) {
                        rewardedAd = null;
                        if (BuildConfig.DEBUG) Log.w(TAG, "AdMob rewarded load failed: " + loadAdError.getMessage());
                        callback.onFailed("admob_rewarded_err_" + loadAdError.getCode());
                    }
                });
            } catch (Exception e) {
                rewardedAd = null;
                callback.onFailed("admob_rewarded_exception");
            }
        });
    }

    @Override
    public void showRewarded(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull RewardedCallback callback) {
        activity.runOnUiThread(() -> {
            RewardedAd ad = rewardedAd;
            rewardedAd = null;
            if (ad == null) {
                callback.onComplete(false, "admob_rewarded_not_loaded");
                return;
            }
            final AtomicBoolean earned = new AtomicBoolean(false);
            final AtomicBoolean finished = new AtomicBoolean(false);
            ad.setFullScreenContentCallback(new FullScreenContentCallback() {
                @Override
                public void onAdDismissedFullScreenContent() {
                    if (finished.compareAndSet(false, true)) {
                        callback.onComplete(earned.get(), null);
                    }
                }

                @Override
                public void onAdFailedToShowFullScreenContent(@NonNull AdError adError) {
                    if (finished.compareAndSet(false, true)) {
                        callback.onComplete(false, "admob_rewarded_show_err_" + adError.getCode());
                    }
                }
            });
            try {
                ad.show(activity, rewardItem -> {
                    earned.set(true);
                    if (BuildConfig.DEBUG) Log.d(TAG, "AdMob reward earned");
                });
            } catch (Exception e) {
                if (finished.compareAndSet(false, true)) {
                    callback.onComplete(false, "admob_rewarded_show_exception");
                }
            }
        });
    }

    @Override
    public void onPause() {
        if (bannerView != null) {
            try { bannerView.pause(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onResume() {
        if (bannerView != null) {
            try { bannerView.resume(); } catch (Exception ignored) {}
        }
    }

    @Override
    public void onDestroy() {
        bannerGen.incrementAndGet();
        if (bannerView != null) {
            try { bannerView.destroy(); } catch (Exception ignored) {}
            bannerView = null;
        }
        interstitialAd = null;
        rewardedAd = null;
    }

    private int dpToPx(@NonNull Activity activity, int dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, activity.getResources().getDisplayMetrics()));
    }
}
