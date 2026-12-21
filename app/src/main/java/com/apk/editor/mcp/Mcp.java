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
    static AlertDialog live;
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
        if (live != null) live.dismiss();
        live = null;
        shown = -1;
    }

    /** Runs on the UI thread while an activity is in front. */
    public static void tick(final Activity a) {
        top = new WeakReference<Activity>(a);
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

    public static void menu(final Activity a) {
        final SharedPreferences p = a.getSharedPreferences("p", 0);
        final String[] n = {"MCP URL", McpService.on ? "Stop MCP" : "Start MCP", "Shizuku: " + (Ops.shizuku() ? "ON" : "OFF"), "Allow all files access"};
        Ops.ctx = a.getApplicationContext();
        new AlertDialog.Builder(a).setTitle("MCP: " + status()).setItems(n, new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                try {
                    if (w == 0) {
                        final EditText e = new EditText(a);
                        e.setText(p.getString("url", ""));
                        new AlertDialog.Builder(a).setTitle("MCP URL").setView(e).setNegativeButton("Cancel", null)
                                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                                    public void onClick(DialogInterface x, int y) { p.edit().putString("url", e.getText().toString().trim()).apply(); }
                                }).show();
                    } else if (w == 1) {
                        Intent i = new Intent(a, McpService.class);
                        if (McpService.on) a.stopService(i);
                        else if (!p.getString("url", "").startsWith("https://")) toast(a, "Set the MCP URL first");
                        else {
                            if (Build.VERSION.SDK_INT >= 33) a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
                            if (Build.VERSION.SDK_INT >= 26) Context.class.getMethod("startForegroundService", Intent.class).invoke(a, i);
                            else a.startService(i);
                        }
                    } else if (w == 2) {
                        final boolean v = !Ops.shizuku();
                        p.edit().putBoolean("shizuku", v).apply();
                        if (v) new Thread() {
                            public void run() {
                                String m;
                                try { m = new String(Ops.sh("id", null)); }
                                catch (Exception e) { m = String.valueOf(e.getMessage()); p.edit().putBoolean("shizuku", false).apply(); }
                                final String r = m;
                                new Handler(Looper.getMainLooper()).post(new Runnable() { public void run() { toast(a, r); } });
                            }
                        }.start();
                    } else if (Build.VERSION.SDK_INT >= 30) {
                        a.startActivity(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", Uri.parse("package:" + a.getPackageName())));
                    }
                } catch (Exception e) { toast(a, String.valueOf(e.getMessage())); }
            }
        }).show();
    }
}
