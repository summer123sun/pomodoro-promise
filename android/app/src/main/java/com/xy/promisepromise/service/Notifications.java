package com.xy.promisepromise.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.util.Log;

import com.xy.promisepromise.MainActivity;
import com.xy.promisepromise.R;

/**
 * 通知构建（SPEC §14.12）。
 *
 * 两类通知：
 *   - 常驻通知（前台服务）：显示计时剩余，按秒更新，点通知回到应用；
 *   - 到点通知：高优先级，带默认提示音。
 *
 * 提示音沿用系统默认通知音（RingtoneManager），**不引入任何外部音频文件**。
 */
public final class Notifications {

    public static final String CHANNEL_TIMER = "pp_timer";
    public static final int ID_FOREGROUND = 1001;
    public static final int ID_RING = 1002;
    private static final String TAG = "PP";

    private Notifications() {
    }

    /** 创建通知渠道（Android 8+ 必须） */
    public static void ensureChannels(Context context) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel timer = new NotificationChannel(CHANNEL_TIMER, "番茄钟计时",
                NotificationManager.IMPORTANCE_LOW);
        timer.setDescription("前台常驻通知，显示番茄钟剩余时间");
        timer.setShowBadge(false);
        nm.createNotificationChannel(timer);
        NotificationChannel ring = new NotificationChannel(CHANNEL_TIMER + "_ring", "番茄钟响铃",
                NotificationManager.IMPORTANCE_HIGH);
        ring.setDescription("番茄钟到点提醒");
        nm.createNotificationChannel(ring);
    }

    /** 常驻通知：显示剩余时间 */
    public static Notification buildForeground(Context context, String title, String text) {
        ensureChannels(context);
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(context, CHANNEL_TIMER)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    /** 到点通知 */
    public static Notification buildRing(Context context, String title, String text) {
        ensureChannels(context);
        Intent open = new Intent(context, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(context, 1, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(context, CHANNEL_TIMER + "_ring")
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setPriority(Notification.PRIORITY_HIGH)
                .build();
    }

    public static void notifyRing(Context context, String title, String text) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        nm.notify(ID_RING, buildRing(context, title, text));
    }

    /**
     * 播放系统默认通知音（不引入外部音频文件）。
     * 与 AppController 原有实现一致。
     */
    public static void playBell(Context context, boolean soundEnabled) {
        if (!soundEnabled) return;
        try {
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
            if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (uri == null) return;
            final MediaPlayer mp = MediaPlayer.create(context, uri);
            if (mp == null) return;
            mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener() {
                @Override
                public void onCompletion(MediaPlayer player) {
                    try {
                        player.release();
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
            });
            mp.start();
        } catch (Exception e) {
            Log.w(TAG, "播放提示音失败", e);
        }
    }
}
