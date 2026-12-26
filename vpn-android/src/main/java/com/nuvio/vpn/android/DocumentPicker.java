package com.nuvio.vpn.android;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Parcelable;
import android.provider.OpenableColumns;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Picking a VPN profile file, and taking one handed over by a file manager ("Open with").
 *
 * Android's own file picker is missing on some TVs. Worse, Android TV / Google TV ship a
 * placeholder app that answers the request and only says "You don't have an app that can do this",
 * so the request never fails and no file manager gets a chance. This asks for the system picker
 * first, then falls back to any file manager that can hand back a file, always skipping the
 * placeholder.
 */
public final class DocumentPicker {
    private DocumentPicker() {}

    /**
     * The intent to start for a picked file, or null when nothing on this device can pick one.
     * The result's data is the file's content address.
     */
    public static Intent intent(Context context) {
        Intent open = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Intent picked = usable(context, open);
        if (picked != null) return picked;
        // File managers answer this older request; many leave out the "openable" category, so don't ask for it.
        Intent get = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return usable(context, get);
    }

    /** [intent] as it can be started without the placeholder, or null if only the placeholder (or nothing) answers. */
    private static Intent usable(Context context, Intent intent) {
        List<ResolveInfo> all;
        try {
            all = context.getPackageManager().queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY);
        } catch (RuntimeException e) {
            return null;
        }
        List<ResolveInfo> real = new ArrayList<>();
        ArrayList<ComponentName> stubs = new ArrayList<>();
        for (ResolveInfo info : all) {
            if (info.activityInfo == null) continue;
            ComponentName name = new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
            if (isPlaceholder(info.activityInfo.packageName)) stubs.add(name);
            else real.add(info);
        }
        if (real.isEmpty()) return null;
        if (stubs.isEmpty()) return intent;
        if (real.size() == 1) {
            return new Intent(intent).setClassName(real.get(0).activityInfo.packageName, real.get(0).activityInfo.name);
        }
        Intent chooser = Intent.createChooser(intent, null);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, stubs.toArray(new Parcelable[0]));
        return chooser;
    }

    /**
     * Stand-in apps that answer the request but can't hand back a file: Android TV's, which only
     * show "You don't have an app that can do this", and Fire TV's "dummy" ones.
     */
    static boolean isPlaceholder(String packageName) {
        if (packageName == null) return false;
        String name = packageName.toLowerCase(Locale.ROOT);
        return name.contains("packagestubs") || name.startsWith("com.amazon.dummy.");
    }

    /**
     * For a file opened with this app from a file manager: true for an OpenVPN file (.ovpn or a ZIP
     * bundle), false for a WireGuard file (.conf), null when it isn't a VPN profile file.
     */
    public static Boolean openedFileIsOpenVpn(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return null;
        Uri uri = intent.getData();
        if (uri == null || !"content".equalsIgnoreCase(uri.getScheme())) return null;
        String type = intent.getType() != null ? intent.getType().toLowerCase(Locale.ROOT) : "";
        if (type.contains("openvpn") || type.contains("ovpn")) return Boolean.TRUE;
        if (type.contains("wireguard")) return Boolean.FALSE;
        String name = displayName(context, uri);
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) return null;
        name = name.toLowerCase(Locale.ROOT);
        if (name.endsWith(".ovpn") || name.endsWith(".zip")) return Boolean.TRUE;
        if (name.endsWith(".conf")) return Boolean.FALSE;
        return null;
    }

    private static String displayName(Context context, Uri uri) {
        try (Cursor cursor = context.getContentResolver().query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) return cursor.getString(0);
        } catch (Exception ignored) { /* The name is optional; the address is checked next. */ }
        return null;
    }
}
