package com.apk.editor.mcp;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import com.apk.editor.utils.tasks.ExploreAPK;
import java.io.File;
import java.lang.ref.WeakReference;

/** In-app controls and live view for the MCP service. */
public class Mcp {
    public static volatile String pendingOpen;
    static AlertDialog live, authDlg;
    static String shownAuth = "";
    static int shown = -1;
    static WeakReference<Activity> top = new WeakReference<Activity>(null);

    public static String status() {
        return McpService.on ? McpService.status : "Stopped";
    }

    static void recreateTop() {
        final Activity a = top.get();
        if (a != null) new Handler(Looper.getMainLooper()).post(new Runnable() {
            public void run() { a.recreate(); }
        });
    }

    public static void dismiss() {
        if (authDlg != null) authDlg.dismiss();
        shownAuth = "";
        if (live != null) live.dismiss();
        live = null;
        shown = -1;
    }

    /** Runs on the UI thread while an activity is in front. */
    public static void tick(final Activity a) {
        top = new WeakReference<Activity>(a);
        if (McpService.authId.length() > 0 && System.currentTimeMillis() - McpService.authWhen > 180000) McpService.authId = "";
        if (McpService.authId.length() == 0) { shownAuth = ""; if (authDlg != null && authDlg.isShowing()) authDlg.dismiss(); }
        else if (!McpService.authId.equals(shownAuth)) {
            shownAuth = McpService.authId;
            final String id = shownAuth;
            authDlg = new AlertDialog.Builder(a).setTitle("Connection code: " + McpService.authCode)
                    .setMessage("Type this code on the page where " + McpService.authClient + " asked to connect, then press Enter.\n\nIf this was not you, tap Deny.")
                    .setPositiveButton("OK", null)
                    .setNegativeButton("Deny", new DialogInterface.OnClickListener() { public void onClick(DialogInterface d, int w) { McpService.answer(id, false); } }).show();
        }
        String p = pendingOpen;
        if (p != null && p.toLowerCase().matches(".*\\.(apk|apks|xapk|zip)")) {
            pendingOpen = null;
            try { new ExploreAPK("", new File(p), null, 0, a).execute(); } catch (Exception e) { toast(a, String.valueOf(e.getMessage())); }
            return;
        }
        boolean fresh = McpService.busy || System.currentTimeMillis() - McpService.when < 30000;
        if (!McpService.on || !fresh || McpService.seq == shown) return;
        shown = McpService.seq;
        String t = (McpService.busy ? "Running: " : "Done: ") + McpService.title, s = McpService.body;
        if (s.length() > 20000) s = s.substring(0, 20000);
        if (live == null || !live.isShowing()) {
            live = new AlertDialog.Builder(a).setTitle(t).setMessage(s).setNegativeButton("Hide", null).show();
        } else {
            live.setTitle(t);
            live.setMessage(s);
        }
    }

    static void toast(Context c, String s) {
        Toast.makeText(c, s, Toast.LENGTH_LONG).show();
    }

    static SharedPreferences prefs(Context c) {
        Ops.ctx = c.getApplicationContext();
        return c.getSharedPreferences("p", 0);
    }

    public static String urlText(Context c) {
        String u = prefs(c).getString("url", "");
        return u.length() == 0 ? "Not set. Tap to paste the URL from deploy.sh" : u.replaceAll("key=.*", "key=****");
    }

    public static String shizukuText(Context c) {
        return Ops.shizuku() ? "On (requires the Shizuku app to be running)" : "Off";
    }

    static void later(final Runnable r) {
        if (r != null) new Handler(Looper.getMainLooper()).postDelayed(r, 800);
    }

    public static void setUrl(final Activity a, final Runnable done) {
        final SharedPreferences p = prefs(a);
        final EditText e = new EditText(a);
        e.setText(p.getString("url", ""));
        e.setHint("https://.../mcp?key=...");
        new AlertDialog.Builder(a).setTitle("MCP URL").setView(e).setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface x, int y) {
                        p.edit().putString("url", e.getText().toString().trim()).apply();
                        later(done);
                    }
                }).show();
    }

    public static void toggle(Activity a, Runnable done) {
        SharedPreferences p = prefs(a);
        try {
            Intent i = new Intent(a, McpService.class);
            if (McpService.on) a.stopService(i);
            else if (!p.getString("url", "").startsWith("https://")) toast(a, "Set the MCP URL first");
            else {
                if (Build.VERSION.SDK_INT >= 33) a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                if (Build.VERSION.SDK_INT >= 26) Context.class.getMethod("startForegroundService", Intent.class).invoke(a, i);
                else a.startService(i);
            }
        } catch (Exception e) { toast(a, String.valueOf(e.getMessage())); }
        later(done);
    }

    public static void shizuku(final Activity a, final Runnable done) {
        final SharedPreferences p = prefs(a);
        final boolean v = !Ops.shizuku();
        p.edit().putBoolean("shizuku", v).apply();
        if (!v) { later(done); return; }
        new Thread() {
            public void run() {
                String m;
                try { m = "Shizuku OK: " + new String(Ops.sh("id", null)); }
                catch (Exception e) { m = "Shizuku failed: " + e.getMessage(); p.edit().putBoolean("shizuku", false).apply(); }
                final String r = m;
                new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() { toast(a, r); if (done != null) done.run(); } });
            }
        }.start();
    }

    public static void files(Activity a) {
        if (Build.VERSION.SDK_INT >= 30) a.startActivity(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", Uri.parse("package:" + a.getPackageName())));
        else if (Build.VERSION.SDK_INT >= 23) a.requestPermissions(new String[]{"android.permission.WRITE_EXTERNAL_STORAGE"}, 2);
    }
}
