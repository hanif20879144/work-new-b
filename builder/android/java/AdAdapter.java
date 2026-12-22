package __PACKAGE_NAME__;

import android.app.Activity;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public interface AdAdapter {
    interface InitCallback {
        void onInitialized();
        void onInitFailed(@NonNull String error);
    }

    interface BannerCallback {
        void onBannerLoaded(int heightPx);
        void onBannerFailed(@NonNull String error);
    }

    interface LoadCallback {
        void onLoaded();
        void onFailed(@NonNull String error);
    }

    interface ShowCallback {
        void onDone(boolean shown, @Nullable String error);
    }

    interface RewardedCallback {
        void onComplete(boolean rewarded, @Nullable String error);
    }

    @NonNull
    String getCode();

    boolean isInitialized();

    void initialize(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull InitCallback callback);

    void showBanner(@NonNull Activity activity, @NonNull ViewGroup container, @NonNull AdConfig.NetworkConfig config, @NonNull BannerCallback callback);

    void hideBanner(@NonNull Activity activity, @NonNull ViewGroup container);

    void loadInterstitial(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull LoadCallback callback);

    void showInterstitial(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull ShowCallback callback);

    void loadRewarded(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull LoadCallback callback);

    void showRewarded(@NonNull Activity activity, @NonNull AdConfig.NetworkConfig config, @NonNull RewardedCallback callback);

    void onPause();

    void onResume();

    void onDestroy();
}
