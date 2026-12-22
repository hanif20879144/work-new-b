package __PACKAGE_NAME__;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Map;

public class DailyDropMessagingService extends FirebaseMessagingService {
    private static final String TAG = "DailyDropFCM";
    public static final String PREFS_NAME = "gamebridge_prefs";
    public static final String KEY_FCM_TOKEN = "fcm_token";
    public static final String CHANNEL_ID = "default";
    private static final int IMAGE_CONNECT_TIMEOUT_MS = 5000;
    private static final int IMAGE_READ_TIMEOUT_MS = 5000;
    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;
    private static final int TARGET_IMAGE_WIDTH = 1024;

    public static void ensureNotificationChannel(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager =
                    (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) return;
            NotificationChannel existing = manager.getNotificationChannel(CHANNEL_ID);
            if (existing == null) {
                String name = context.getString(R.string.default_notification_channel_name);
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        name,
                        NotificationManager.IMPORTANCE_DEFAULT
                );
                manager.createNotificationChannel(channel);
            }
        }
    }

    public static void saveToken(@NonNull Context context, @NonNull String token) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_FCM_TOKEN, token).apply();
    }

    @Nullable
    public static String getSavedToken(@NonNull Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_FCM_TOKEN, null);
    }

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        saveToken(getApplicationContext(), token);
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "FCM token: " + token);
        }
        try {
            JSONObject detail = new JSONObject();
            detail.put("token", token);
            MainActivity.dispatchOrQueueToken(detail);
        } catch (JSONException e) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Could not serialize token event", e);
            }
        }
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);

        Map<String, String> data = remoteMessage.getData();
        RemoteMessage.Notification notification = remoteMessage.getNotification();

        String title = notification != null ? notification.getTitle() : null;
        String body = notification != null ? notification.getBody() : null;
        String imageUrl = null;

        if (notification != null && notification.getImageUrl() != null) {
            imageUrl = notification.getImageUrl().toString();
        }
        if ((title == null || title.isEmpty()) && data.containsKey("title")) {
            title = data.get("title");
        }
        if ((body == null || body.isEmpty()) && data.containsKey("body")) {
            body = data.get("body");
        }
        if ((imageUrl == null || imageUrl.isEmpty()) && data.containsKey("image")) {
            imageUrl = data.get("image");
        }

        if ((title == null || title.isEmpty()) && (body == null || body.isEmpty())) {
            return;
        }

        if (title == null || title.isEmpty()) {
            title = getApplicationInfo().loadLabel(getPackageManager()).toString();
        }
        if (body == null) {
            body = "";
        }

        String screen = data.get("screen");
        String ref = data.get("ref");
        String link = data.get("link");

        showNotification(title, body, imageUrl, screen, ref, link);
    }

    private void showNotification(
            @NonNull String title,
            @NonNull String body,
            @Nullable String imageUrl,
            @Nullable String screen,
            @Nullable String ref,
            @Nullable String link
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                return;
            }
        }

        ensureNotificationChannel(this);

        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra("from_push", true);
        if (screen != null && !screen.isEmpty()) intent.putExtra("screen", screen);
        if (ref != null && !ref.isEmpty()) intent.putExtra("ref", ref);
        if (link != null && !link.isEmpty()) intent.putExtra("link", link);

        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        int notificationId = (int) (System.currentTimeMillis() & 0x7fffffff);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, notificationId, intent, pendingFlags);

        int accentColor = ContextCompat.getColor(this, R.color.notification_accent);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_notification)
                .setColor(accentColor)
                .setContentTitle(title)
                .setContentText(body)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent);

        Bitmap bitmap = downloadBitmapSafely(imageUrl);
        if (bitmap != null) {
            builder.setLargeIcon(bitmap)
                    .setStyle(new NotificationCompat.BigPictureStyle()
                            .bigPicture(bitmap)
                            .bigLargeIcon((Bitmap) null)
                            .setSummaryText(body));
        } else {
            builder.setStyle(new NotificationCompat.BigTextStyle().bigText(body));
        }

        try {
            NotificationManagerCompat.from(this).notify(notificationId, builder.build());
        } catch (SecurityException e) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Notification permission revoked before notify()", e);
            }
        }
    }

    @Nullable
    private Bitmap downloadBitmapSafely(@Nullable String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) return null;
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            Uri uri = Uri.parse(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http"))) {
                return null;
            }
            if (uri.getHost() == null || uri.getHost().isEmpty()) {
                return null;
            }

            URL url = new URL(uri.toString());
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(IMAGE_CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(IMAGE_READ_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            conn.setDoInput(true);
            conn.connect();

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;

            in = conn.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int read;
            int total = 0;
            while ((read = in.read(buf)) != -1) {
                total += read;
                if (total > MAX_IMAGE_BYTES) return null;
                out.write(buf, 0, read);
            }
            byte[] bytes = out.toByteArray();

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            int sampleSize = 1;
            while (bounds.outWidth / sampleSize > TARGET_IMAGE_WIDTH) {
                sampleSize *= 2;
            }

            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sampleSize;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, decodeOpts);
        } catch (Exception e) {
            if (BuildConfig.DEBUG) {
                Log.w(TAG, "Failed to download notification image", e);
            }
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {}
            if (conn != null) conn.disconnect();
        }
    }
}
