package com.xy.promisepromise.local;

import android.content.Context;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;

import com.xy.promisepromise.account.ProfileStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * 自定义铃声（设备级偏好）：到点响铃用哪段声音。
 *
 * 存本机扩展元数据（按档案分区），不进引擎状态、不进对等同步账本：
 * 铃声文件是设备上的资源，跨设备同步没有意义，引擎状态形状也不该因此变化。
 *
 * 系统铃声选择器返回的是媒体库 content:// Uri，本 App 没有读媒体库的权限，
 * 授权过期或进程重启后就读不出声音；所以选中即把音频复制进本机私有目录，
 * 只存 file:// Uri 与原铃声名，播放与显示都不再依赖外部授权。
 */
public final class RingtoneStore {

    /** 本机扩展元数据键：铃声 Uri。 */
    public static final String META_KEY = "ringtone_uri";

    /** 本机扩展元数据键：铃声显示名。 */
    public static final String META_KEY_TITLE = "ringtone_title";

    /** 复制到本机私有目录的铃声文件名。 */
    private static final String LOCAL_FILE = "ringtone";

    private final LocalStore store;

    public RingtoneStore(LocalStore store) {
        this.store = store;
    }

    /** 当前档案的自定义铃声 URI 字符串；空串或 null 表示用系统默认。 */
    public String load() {
        if (store == null) return "";
        String value = store.loadMeta(META_KEY);
        return (value == null) ? "" : value.trim();
    }

    /** 当前档案的自定义铃声显示名；没有设置时返回空串。 */
    public String loadTitle() {
        if (store == null) return "";
        String value = store.loadMeta(META_KEY_TITLE);
        return (value == null) ? "" : value.trim();
    }

    public void save(String uri) {
        if (store == null) return;
        store.saveMeta(META_KEY, (uri == null) ? "" : uri.trim());
    }

    public void saveTitle(String title) {
        if (store == null) return;
        store.saveMeta(META_KEY_TITLE, (title == null) ? "" : title.trim());
    }

    /** 清空自定义铃声，回到系统默认。 */
    public void clear() {
        save("");
        saveTitle("");
    }

    /** 当前档案已保存的自定义铃声 Uri；没有设置时返回 null。 */
    public static Uri customUri(Context context) {
        if (context == null) return null;
        String saved = "";
        try {
            ProfileStore profiles = new ProfileStore(context.getApplicationContext());
            LocalStore store = new LocalStore(context.getApplicationContext());
            store.setScope(profiles.currentProfileId());
            saved = new RingtoneStore(store).load();
        } catch (Exception ignored) {
            // 读不到就用系统默认
        }
        if (saved == null || saved.isEmpty()) return null;
        try {
            return Uri.parse(saved);
        } catch (Exception ignored) {
            return null;
        }
    }
    /**
     * 到点响铃实际使用的 Uri：优先自定义铃声，没有就用系统默认通知音（再退到系统闹钟音）。
     */
    public static Uri resolve(Context context) {
        Uri custom = customUri(context);
        if (custom != null) return custom;
        Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        return uri;
    }

    /**
     * 取铃声显示名：优先用选中时记下的名字，取不到再问一次媒体库。
     */
    public static String displayTitle(Context context, String uriString, String savedTitle) {
        if (savedTitle != null && !savedTitle.trim().isEmpty()) return savedTitle.trim();
        if (context == null || uriString == null || uriString.trim().isEmpty()) return "";
        try {
            Ringtone ringtone = RingtoneManager.getRingtone(context, Uri.parse(uriString.trim()));
            if (ringtone != null) {
                String title = ringtone.getTitle(context);
                if (title != null && !title.trim().isEmpty()) return title.trim();
            }
        } catch (Exception ignored) {
            // 取不到名字就退回空串，由调用方显示 Uri
        }
        return "";
    }

    /**
     * 把系统铃声选择器给出的 Uri 复制进本机私有目录，返回本地 file:// Uri 字符串。
     * 复制失败返回 null，调用方退回使用原 Uri。
     */
    public static String importToLocal(Context context, Uri source) {
        if (context == null || source == null) return null;
        InputStream in = null;
        OutputStream out = null;
        try {
            File dir = new File(context.getFilesDir(), "ringtone");
            if (!dir.exists() && !dir.mkdirs()) return null;
            File target = new File(dir, LOCAL_FILE + guessExtension(context, source));
            in = context.getContentResolver().openInputStream(source);
            if (in == null) return null;
            out = new FileOutputStream(target);
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            out.flush();
            return Uri.fromFile(target).toString();
        } catch (Exception ignored) {
            return null;
        } finally {
            closeQuietly(in);
            closeQuietly(out);
        }
    }

    /** 按音频头部猜扩展名：只影响文件名，不影响媒体框架的内容嗅探。 */
    private static String guessExtension(Context context, Uri source) {
        try {
            InputStream in = context.getContentResolver().openInputStream(source);
            if (in == null) return ".media";
            byte[] head = new byte[4];
            int n = in.read(head);
            closeQuietly(in);
            if (n >= 4 && head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S') return ".ogg";
            if (n >= 4 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F') return ".wav";
            if (n >= 2 && head[0] == (byte) 0xFF && (head[1] & 0xE0) == 0xE0) return ".mp3";
            return ".media";
        } catch (Exception ignored) {
            return ".media";
        }
    }

    private static void closeQuietly(java.io.Closeable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Exception ignored) {
            // ignore
        }
    }
}
