package com.apk.editor.mcp;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.*;
import java.util.regex.*;
import java.util.zip.*;
import org.json.JSONObject;

/** Readable APK and library scanners. A source is a local path, an https URL (read with HTTP ranges, nothing is saved) or app:package. */
public class Scan {
    static boolean allowHttp = false;
    static String[] repos = {"https://dl.google.com/android/maven2/", "https://repo1.maven.org/maven2/", "https://jitpack.io/"};

    interface Rd { long size(); byte[] read(long off, int len) throws IOException; }

    static class FileRd implements Rd {
        final RandomAccessFile f;
        FileRd(File x) throws IOException { f = new RandomAccessFile(x, "r"); }
        public long size() { try { return f.length(); } catch (IOException e) { return 0; } }
        public byte[] read(long off, int len) throws IOException { byte[] b = new byte[len]; f.seek(off); f.readFully(b); return b; }
    }

    static HttpURLConnection conn(String u, String range) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(20000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "apk-explorer-404");
        if (range != null) c.setRequestProperty("Range", range);
        return c;
    }

    static class HttpRd implements Rd {
        final String url; long size, tailOff; byte[] tail;
        HttpRd(String u) throws IOException {
            url = u;
            HttpURLConnection c = conn(u, "bytes=-65557");
            int code = c.getResponseCode();
            if (code == 206) {
                String cr = c.getHeaderField("Content-Range");
                size = Long.parseLong(cr.substring(cr.indexOf('/') + 1));
                tail = Ops.bytes(c.getInputStream());
                tailOff = size - tail.length;
            } else if (code == 200) {
                if (c.getContentLength() > 60000000) throw new IOException("Server ignores Range and the file is too large");
                tail = Ops.bytes(c.getInputStream());
                size = tail.length;
            } else throw new IOException("HTTP " + code);
        }
        public long size() { return size; }
        public byte[] read(long off, int len) throws IOException {
            if (off >= tailOff) return Arrays.copyOfRange(tail, (int) (off - tailOff), (int) (off - tailOff) + len);
            HttpURLConnection c = conn(url, "bytes=" + off + "-" + (off + len - 1));
            if (c.getResponseCode() != 206) throw new IOException("HTTP " + c.getResponseCode());
            return Ops.bytes(c.getInputStream());
        }
    }

    static int u16(byte[] b, int p) { return (b[p] & 255) | (b[p + 1] & 255) << 8; }
    static long u32(byte[] b, int p) { return (u16(b, p) | (long) u16(b, p + 2) << 16) & 0xffffffffL; }

    static class Zip {
        final Rd rd; final LinkedHashMap<String, long[]> e = new LinkedHashMap<String, long[]>();
        Zip(Rd rd) throws IOException {
            this.rd = rd;
            int n = (int) Math.min(rd.size(), 65557);
            byte[] t = rd.read(rd.size() - n, n);
            int p = n - 22;
            while (p >= 0 && u32(t, p) != 0x06054b50L) p--;
            if (p < 0) throw new IOException("Not a ZIP/APK file");
            long cdOff = u32(t, p + 16);
            if (cdOff == 0xffffffffL) throw new IOException("ZIP64 is not supported");
            byte[] cd = rd.read(cdOff, (int) u32(t, p + 12));
            for (int q = 0; q + 46 <= cd.length && u32(cd, q) == 0x02014b50L; ) {
                int nl = u16(cd, q + 28), xl = u16(cd, q + 30), cl = u16(cd, q + 32);
                e.put(new String(cd, q + 46, nl, "UTF-8"), new long[]{u16(cd, q + 10), u32(cd, q + 20), u32(cd, q + 24), u32(cd, q + 42)});
                q += 46 + nl + xl + cl;
            }
        }
        byte[] get(String name) throws IOException {
            long[] m = e.get(name);
            if (m == null) throw new IOException("Entry not found: " + name);
            if (m[2] > 60000000L) throw new IOException("Entry too large");
            byte[] h = rd.read(m[3], 30);
            byte[] raw = rd.read(m[3] + 30 + u16(h, 26) + u16(h, 28), (int) m[1]);
            if (m[0] != 8) return raw;
            Inflater i = new Inflater(true);
            i.setInput(raw);
            byte[] out = new byte[(int) m[2]];
            int n = 0;
            try {
                while (n < out.length && !i.finished()) {
                    int r = i.inflate(out, n, out.length - n);
                    if (r == 0 && (i.needsInput() || i.needsDictionary())) break;
                    n += r;
                }
            } catch (DataFormatException x) { throw new IOException(x.getMessage()); } finally { i.end(); }
            return out;
        }
    }

    static Zip open(String src) throws Exception {
        if (src.startsWith("https://") || (allowHttp && src.startsWith("http://"))) return new Zip(new HttpRd(src));
        if (src.startsWith("app:")) return new Zip(new FileRd(new File(Ops.ctx.getPackageManager().getApplicationInfo(src.substring(4), 0).sourceDir)));
        return new Zip(new FileRd(Ops.local(src)));
    }

    /* ---------- DEX ---------- */
    static class Dex {
        final byte[] b; final int sO, tO, pO, fO, mO, cO, cN, mN;
        Dex(byte[] b) throws IOException {
            if (b.length < 112 || b[0] != 'd' || b[1] != 'e' || b[2] != 'x') throw new IOException("Not a DEX file");
            this.b = b; sO = i(60); tO = i(68); pO = i(76); fO = i(84); mN = i(88); mO = i(92); cN = i(96); cO = i(100);
        }
        int i(int p) { return (b[p] & 255) | (b[p + 1] & 255) << 8 | (b[p + 2] & 255) << 16 | (b[p + 3] & 255) << 24; }
        int s(int p) { return (b[p] & 255) | (b[p + 1] & 255) << 8; }
        int uleb(int[] p) { int r = 0, sh = 0, x; do { x = b[p[0]++] & 255; r |= (x & 127) << sh; sh += 7; } while ((x & 128) != 0); return r; }
        int strCount() { return i(56); }
        String str(int idx) {
            int p = i(sO + idx * 4);
            while ((b[p] & 128) != 0) p++;
            p++;
            int e = p;
            while (b[e] != 0) e++;
            try { return new String(b, p, e - p, "UTF-8"); } catch (UnsupportedEncodingException x) { return ""; }
        }
        String type(int idx) { return str(i(tO + idx * 4)); }
        static String jn(String d) {
            int dim = 0;
            while (d.startsWith("[")) { dim++; d = d.substring(1); }
            String r;
            switch (d.charAt(0)) {
                case 'V': r = "void"; break; case 'Z': r = "boolean"; break; case 'B': r = "byte"; break; case 'S': r = "short"; break;
                case 'C': r = "char"; break; case 'I': r = "int"; break; case 'J': r = "long"; break; case 'F': r = "float"; break;
                case 'D': r = "double"; break; default: r = d.substring(1, d.length() - 1).replace('/', '.');
            }
            for (; dim > 0; dim--) r += "[]";
            return r;
        }
        String cls(int idx) { return jn(type(idx)); }
        String params(int pr) {
            int po = i(pO + pr * 12 + 8);
            if (po == 0) return "";
            StringBuilder o = new StringBuilder();
            for (int k = 0, n = i(po); k < n; k++) o.append(k > 0 ? ", " : "").append(cls(s(po + 4 + k * 2)));
            return o.toString();
        }
        static String flags(int a) {
            return ((a & 1) != 0 ? "public " : "") + ((a & 2) != 0 ? "private " : "") + ((a & 4) != 0 ? "protected " : "") + ((a & 8) != 0 ? "static " : "")
                    + ((a & 0x10) != 0 ? "final " : "") + ((a & 0x400) != 0 ? "abstract " : "") + ((a & 0x100) != 0 ? "native " : "");
        }
        String outline(int k, boolean synth) {
            int d = cO + k * 32, acc = i(d + 4), sup = i(d + 8), io = i(d + 12), cd = i(d + 24);
            String name = cls(i(d)), simple = name.substring(Math.max(name.lastIndexOf('.'), name.lastIndexOf('$')) + 1);
            StringBuilder o = new StringBuilder(flags((acc & 0x200) != 0 ? acc & ~0x400 : acc));
            o.append((acc & 0x2000) != 0 ? "@interface " : (acc & 0x200) != 0 ? "interface " : (acc & 0x4000) != 0 ? "enum " : "class ").append(name);
            if (sup != -1 && (acc & 0x200) == 0 && !cls(sup).equals("java.lang.Object")) o.append(" extends ").append(cls(sup));
            if (io != 0) {
                StringBuilder x = new StringBuilder();
                for (int j = 0, n = i(io); j < n; j++) x.append(j > 0 ? ", " : "").append(cls(s(io + 4 + j * 2)));
                o.append((acc & 0x200) != 0 ? " extends " : " implements ").append(x);
            }
            o.append(" {\n");
            if (cd != 0) {
                int[] p = {cd};
                int[] cnt = {uleb(p), uleb(p), uleb(p), uleb(p)};
                for (int pass = 0; pass < 2; pass++) {
                    for (int j = 0, idx = 0; j < cnt[pass]; j++) {
                        idx += uleb(p);
                        int fa = uleb(p), f = fO + idx * 8;
                        if (!synth && (fa & 0x1000) != 0) continue;
                        o.append("    ").append(flags(fa)).append(cls(s(f + 2))).append(' ').append(str(i(f + 4))).append(";\n");
                    }
                }
                for (int pass = 2; pass < 4; pass++) {
                    for (int j = 0, idx = 0; j < cnt[pass]; j++) {
                        idx += uleb(p);
                        int ma = uleb(p), m = mO + idx * 8;
                        uleb(p);
                        String mn = str(i(m + 4));
                        if (mn.equals("<clinit>") || (!synth && (ma & 0x1000) != 0)) continue;
                        int pr = s(m + 2);
                        o.append("    ").append(flags(ma)).append(mn.equals("<init>") ? simple : cls(i(pO + pr * 12 + 4)) + " " + mn).append('(').append(params(pr)).append(");\n");
                    }
                }
            }
            return o.append("}\n").toString();
        }
    }

    /* ---------- manifest ---------- */
    static final Pattern TAG = Pattern.compile("<(/?)([\\w.:-]+)((?:\\s+[\\w:.-]+=\"[^\"]*\")*)\\s*(/?)>");
    static final Set<String> KIND = new HashSet<String>(Arrays.asList("activity", "activity-alias", "service", "receiver", "provider"));
    static final Set<String> DANGER = new HashSet<String>(Arrays.asList("CAMERA", "RECORD_AUDIO", "READ_CONTACTS", "WRITE_CONTACTS", "READ_SMS", "SEND_SMS", "RECEIVE_SMS",
            "READ_CALL_LOG", "CALL_PHONE", "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE",
            "MANAGE_EXTERNAL_STORAGE", "READ_PHONE_STATE", "READ_PHONE_NUMBERS", "SYSTEM_ALERT_WINDOW", "REQUEST_INSTALL_PACKAGES", "BIND_ACCESSIBILITY_SERVICE",
            "BIND_DEVICE_ADMIN", "GET_ACCOUNTS", "BODY_SENSORS", "QUERY_ALL_PACKAGES", "READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO"));

    static class Comp { String kind, name, attrs; boolean filter; List<String> acts = new ArrayList<String>(); }
    static class Mf { String pkg = "?", vn = "?", vc = "?", min = "?", tgt = "?", app = ""; List<String> perms = new ArrayList<String>(); List<Comp> comps = new ArrayList<Comp>(); }

    static String at(String a, String n) {
        Matcher m = Pattern.compile(Pattern.quote(n) + "=\"([^\"]*)\"").matcher(a);
        return m.find() ? m.group(1) : null;
    }

    static Mf parse(Zip z) throws Exception {
        byte[] raw = z.get("AndroidManifest.xml");
        String x = raw.length > 8 && raw[0] == 3 && raw[1] == 0 ? Axml.decode(raw) : new String(raw, "UTF-8");
        Mf m = new Mf();
        Comp cur = null;
        Matcher t = TAG.matcher(x);
        while (t.find()) {
            String tag = t.group(2), a = t.group(3);
            boolean close = t.group(1).length() > 0, self = t.group(4).length() > 0;
            if (!close) {
                if (tag.equals("manifest")) { m.pkg = String.valueOf(at(a, "package")); m.vn = String.valueOf(at(a, "android:versionName")); m.vc = String.valueOf(at(a, "android:versionCode")); }
                else if (tag.equals("uses-sdk")) { m.min = String.valueOf(at(a, "android:minSdkVersion")); m.tgt = String.valueOf(at(a, "android:targetSdkVersion")); }
                else if (tag.equals("application")) m.app = a;
                else if (tag.startsWith("uses-permission")) m.perms.add(String.valueOf(at(a, "android:name")));
                else if (KIND.contains(tag)) { cur = new Comp(); cur.kind = tag; cur.attrs = a; String n = String.valueOf(at(a, "android:name")); cur.name = n.startsWith(".") ? m.pkg + n : n.contains(".") ? n : m.pkg + "." + n; m.comps.add(cur); }
                else if (tag.equals("intent-filter") && cur != null) cur.filter = true;
                else if (tag.equals("action") && cur != null) cur.acts.add(String.valueOf(at(a, "android:name")));
            }
            if ((close || self) && KIND.contains(tag)) cur = null;
        }
        return m;
    }

    static boolean exported(Comp c) { String e = at(c.attrs, "android:exported"); return "true".equals(e) || (e == null && c.filter); }

    static String nz(String v) { return v == null ? "default" : v; }

    static String render(Mf m) {
        StringBuilder o = new StringBuilder("Package: " + m.pkg + "\nVersion: " + m.vn + " (code " + m.vc + ")\nminSdk " + m.min + ", targetSdk " + m.tgt + "\n");
        o.append("Application flags: debuggable=").append(nz(at(m.app, "android:debuggable"))).append(" allowBackup=").append(nz(at(m.app, "android:allowBackup"))).append(" cleartext=").append(nz(at(m.app, "android:usesCleartextTraffic"))).append('\n');
        List<String> d = new ArrayList<String>(), r = new ArrayList<String>();
        for (String p : m.perms) (DANGER.contains(p.substring(p.lastIndexOf('.') + 1)) ? d : r).add(p.replace("android.permission.", ""));
        Collections.sort(d); Collections.sort(r);
        o.append("\nDangerous permissions (").append(d.size()).append("): ").append(d).append("\nOther permissions (").append(r.size()).append("): ").append(r).append('\n');
        for (String k : new String[]{"activity", "activity-alias", "service", "receiver", "provider"}) {
            int n = 0;
            StringBuilder s = new StringBuilder();
            for (Comp c : m.comps) if (c.kind.equals(k)) {
                if (++n > 60) continue;
                String perm = at(c.attrs, "android:permission");
                s.append("  ").append(c.name).append(exported(c) ? (at(c.attrs, "android:exported") == null ? " [exported, implicit]" : " [exported]") : "").append(c.acts.contains("android.intent.action.MAIN") ? " [MAIN]" : "").append(perm != null ? " perm=" + perm : "").append('\n');
            }
            if (n > 0) o.append('\n').append(k).append(" (").append(n).append("):\n").append(s);
        }
        return o.toString();
    }

    static String risks(Mf m) {
        StringBuilder o = new StringBuilder();
        if ("true".equals(at(m.app, "android:debuggable"))) o.append("[HIGH] App is debuggable\n");
        if ("true".equals(at(m.app, "android:usesCleartextTraffic"))) o.append("[MEDIUM] Cleartext HTTP traffic allowed\n");
        if (!"false".equals(at(m.app, "android:allowBackup"))) o.append("[LOW] allowBackup is enabled\n");
        try { if (Integer.parseInt(m.tgt) < 30) o.append("[MEDIUM] targetSdk ").append(m.tgt).append(" is outdated\n"); } catch (Exception e) { }
        int ex = 0;
        StringBuilder names = new StringBuilder();
        for (Comp c : m.comps) if (exported(c) && at(c.attrs, "android:permission") == null && !c.acts.contains("android.intent.action.MAIN")) { if (ex++ < 8) names.append("\n    ").append(c.kind).append(' ').append(c.name); }
        if (ex > 0) o.append("[MEDIUM] ").append(ex).append(" exported components without a permission:").append(names).append('\n');
        int dg = 0;
        for (String p : m.perms) if (DANGER.contains(p.substring(p.lastIndexOf('.') + 1))) dg++;
        if (dg > 0) o.append("[INFO] ").append(dg).append(" dangerous permissions requested\n");
        return o.length() == 0 ? "No obvious manifest risks\n" : o.toString();
    }

    /* ---------- libraries ---------- */
    static final String[][] SDK = {{"com.google.firebase", "Firebase"}, {"com.google.android.gms", "Google Play Services"}, {"com.facebook.react", "React Native"}, {"com.facebook", "Facebook SDK"},
            {"okhttp3", "OkHttp"}, {"retrofit2", "Retrofit"}, {"com.squareup.picasso", "Picasso"}, {"com.bumptech.glide", "Glide"}, {"io.reactivex", "RxJava"}, {"kotlinx.coroutines", "Kotlin coroutines"},
            {"com.google.gson", "Gson"}, {"com.fasterxml.jackson", "Jackson"}, {"org.greenrobot.eventbus", "EventBus"}, {"dagger", "Dagger"}, {"com.unity3d", "Unity"}, {"com.applovin", "AppLovin"},
            {"com.google.android.exoplayer2", "ExoPlayer"}, {"androidx.compose", "Jetpack Compose"}, {"com.crashlytics", "Crashlytics"}, {"com.adjust.sdk", "Adjust"}, {"com.appsflyer", "AppsFlyer"},
            {"io.flutter", "Flutter"}, {"org.apache.cordova", "Cordova"}, {"com.tencent", "Tencent SDK"}, {"com.ironsource", "ironSource"}, {"com.vungle", "Vungle"}, {"com.mixpanel", "Mixpanel"},
            {"io.sentry", "Sentry"}, {"com.airbnb.lottie", "Lottie"}, {"org.jsoup", "jsoup"}, {"net.sqlcipher", "SQLCipher"}, {"io.realm", "Realm"}, {"com.stripe", "Stripe"},
            {"com.google.android.material", "Material Components"}, {"androidx.room", "Room"}, {"androidx.work", "WorkManager"}, {"kotlin", "Kotlin stdlib"}, {"org.koin", "Koin"}, {"com.google.mlkit", "ML Kit"}};

    static class DexInfo { int files, classes, methods, shortN; Map<String, Integer> pk = new HashMap<String, Integer>(); }

    static DexInfo dexPass(Zip z) throws Exception {
        DexInfo r = new DexInfo();
        for (String n : z.e.keySet()) {
            if (!n.matches("classes\\d*\\.dex")) continue;
            Dex d = new Dex(z.get(n));
            r.files++; r.classes += d.cN; r.methods += d.mN;
            for (int k = 0; k < d.cN; k++) {
                String c = d.cls(d.i(d.cO + k * 32));
                int dot = c.lastIndexOf('.');
                if (c.length() - dot - 1 <= 2) r.shortN++;
                String[] s = (dot < 0 ? "(default)" : c.substring(0, dot)).split("\\.");
                StringBuilder key = new StringBuilder();
                for (int j = 0; j < Math.min(4, s.length); j++) key.append(j > 0 ? "." : "").append(s[j]);
                Integer v = r.pk.get(key.toString());
                r.pk.put(key.toString(), v == null ? 1 : v + 1);
            }
        }
        return r;
    }

    static String libs(Zip z, DexInfo di) throws Exception {
        StringBuilder o = new StringBuilder("Libraries with version files:\n");
        int n = 0;
        for (String name : z.e.keySet()) {
            if (name.startsWith("META-INF/") && name.endsWith(".version") && z.e.get(name)[2] < 200 && n < 60) {
                String ga = name.substring(9, name.length() - 8), v = new String(z.get(name), "UTF-8").trim();
                int u = ga.indexOf('_');
                o.append("  ").append(u > 0 ? ga.substring(0, u) + ":" + ga.substring(u + 1) : ga).append(' ').append(v).append('\n');
                n++;
            }
        }
        if (n == 0) o.append("  none\n");
        o.append("\nDetected SDKs and frameworks (from class packages):\n");
        int found = 0;
        for (String[] s : SDK) {
            int c = 0;
            for (Map.Entry<String, Integer> e : di.pk.entrySet()) if (e.getKey().equals(s[0]) || e.getKey().startsWith(s[0] + ".")) c += e.getValue();
            if (c > 0) { o.append("  ").append(s[1]).append(" (").append(c).append(" classes)\n"); found++; }
        }
        if (found == 0) o.append("  none recognised\n");
        TreeMap<String, List<String>> abi = new TreeMap<String, List<String>>();
        for (String name : z.e.keySet()) {
            String[] p = name.split("/");
            if (p.length == 3 && p[0].equals("lib") && p[2].endsWith(".so")) { if (!abi.containsKey(p[1])) abi.put(p[1], new ArrayList<String>()); abi.get(p[1]).add(p[2]); }
        }
        o.append("\nNative libraries:\n");
        for (Map.Entry<String, List<String>> e : abi.entrySet()) o.append("  ").append(e.getKey()).append(" (").append(e.getValue().size()).append("): ").append(e.getValue().subList(0, Math.min(25, e.getValue().size()))).append('\n');
        if (abi.isEmpty()) o.append("  none\n");
        if (z.e.containsKey("assets/index.android.bundle")) o.append("\nFramework: React Native (JS bundle in assets/index.android.bundle)\n");
        if (z.e.keySet().toString().contains("libflutter.so")) o.append("\nFramework: Flutter (Dart AOT in libapp.so)\n");
        if (z.e.keySet().toString().contains("libil2cpp.so")) o.append("\nFramework: Unity IL2CPP\n");
        return o.toString();
    }

    static String packages(DexInfo di, int top) {
        List<Map.Entry<String, Integer>> l = new ArrayList<Map.Entry<String, Integer>>(di.pk.entrySet());
        Collections.sort(l, new Comparator<Map.Entry<String, Integer>>() { public int compare(Map.Entry<String, Integer> a, Map.Entry<String, Integer> b) { return b.getValue() - a.getValue(); } });
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < Math.min(top, l.size()); i++) o.append("  ").append(l.get(i).getKey()).append("  ").append(l.get(i).getValue()).append('\n');
        return o.toString();
    }

    /* ---------- secrets ---------- */
    static final Pattern URLP = Pattern.compile("https?://[\\w.-]+(?::\\d+)?[^\\s\"'<>\\\\]*");
    static final Pattern NOISE = Pattern.compile("schemas\\.android\\.com|www\\.w3\\.org|xmlpull\\.org|ns\\.adobe\\.com|java\\.sun\\.com|apache\\.org/licenses|developer\\.android\\.com|example\\.com|schemas\\.microsoft");
    static final Pattern KEY = Pattern.compile("AIza[\\w-]{35}|AKIA[0-9A-Z]{16}|-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----|eyJ[\\w-]{8,}\\.[\\w-]{8,}\\.[\\w-]{8,}|xox[baprs]-[\\w-]{10,}|ghp_\\w{36}|sk_live_\\w{24,}|[a-z0-9-]+\\.firebaseio\\.com");
    static final Pattern IP = Pattern.compile("^(?:\\d{1,3}\\.){3}\\d{1,3}(?::\\d+)?$");

    static void add(Map<String, TreeSet<String>> m, String k, String v) { if (!m.containsKey(k)) m.put(k, new TreeSet<String>()); m.get(k).add(v); }

    static void sec(String s, Map<String, TreeSet<String>> out) {
        if (s.length() < 8 || s.length() > 400) return;
        if (s.contains("://")) { Matcher m = URLP.matcher(s); while (m.find()) if (!NOISE.matcher(m.group()).find()) add(out, m.group().startsWith("http://") ? "Cleartext http URLs" : "https URLs", m.group()); }
        Matcher k = KEY.matcher(s);
        while (k.find()) { String g = k.group(); add(out, g.startsWith("AIza") ? "Google API keys" : g.startsWith("AKIA") ? "AWS access key ids" : g.startsWith("-----") ? "Private keys" : g.startsWith("eyJ") ? "JWT tokens" : g.endsWith("firebaseio.com") ? "Firebase databases" : "Other tokens", g); }
        if (IP.matcher(s).matches() && !s.startsWith("0.") && !s.startsWith("255.")) { boolean ok = true; for (String o : s.split(":")[0].split("\\.")) if (Integer.parseInt(o) > 255) ok = false; if (ok) add(out, "IP addresses", s); }
    }

    static String secrets(Zip z, int limit) throws Exception {
        Map<String, TreeSet<String>> out = new TreeMap<String, TreeSet<String>>();
        for (String n : z.e.keySet()) {
            if (n.matches("classes\\d*\\.dex")) { Dex d = new Dex(z.get(n)); for (int i = 0, c = d.strCount(); i < c; i++) sec(d.str(i), out); }
            else if (n.equals("resources.arsc") || (n.startsWith("assets/") && z.e.get(n)[2] < 300000 && n.matches("(?i).*\\.(json|xml|properties|txt|js|html|cfg|conf|env)"))) {
                String s = new String(z.get(n), "ISO-8859-1");
                Matcher k = KEY.matcher(s);
                while (k.find()) add(out, "Keys in " + n, k.group());
                if (!n.equals("resources.arsc")) for (String line : s.split("\\n")) sec(line.trim(), out);
            }
        }
        StringBuilder o = new StringBuilder();
        for (Map.Entry<String, TreeSet<String>> e : out.entrySet()) {
            o.append('\n').append(e.getKey()).append(" (").append(e.getValue().size()).append("):\n");
            int i = 0;
            for (String v : e.getValue()) { if (i++ >= limit) { o.append("  ...\n"); break; } o.append("  ").append(v).append('\n'); }
        }
        return o.length() == 0 ? "Nothing found" : o.toString().trim();
    }

    /* ---------- Maven libraries ---------- */
    static String text(String u) throws IOException {
        HttpURLConnection c = conn(u, null);
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode() + " for " + u);
        return new String(Ops.bytes(c.getInputStream()), "UTF-8");
    }

    static boolean exists(String u) {
        try { HttpURLConnection c = conn(u, null); c.setRequestMethod("HEAD"); int r = c.getResponseCode(); c.disconnect(); return r == 200; } catch (Exception e) { return false; }
    }

    static String[] coord(String c) throws IOException {
        String[] p = c.trim().split(":");
        if (p.length < 2) throw new IOException("Use group:artifact or group:artifact:version");
        if (p.length >= 3) return new String[]{p[0], p[1], p[2]};
        for (String r : repos) {
            try {
                String x = text(r + p[0].replace('.', '/') + "/" + p[1] + "/maven-metadata.xml");
                Matcher m = Pattern.compile("<release>([^<]+)</release>").matcher(x);
                if (!m.find()) { m = Pattern.compile("<version>([^<]+)</version>").matcher(x); String last = null; while (m.find()) last = m.group(1); if (last != null) return new String[]{p[0], p[1], last}; }
                else return new String[]{p[0], p[1], m.group(1)};
            } catch (Exception e) { }
        }
        throw new IOException("Could not find the latest version of " + c);
    }

    static String find(String[] c, String suffix) {
        for (String r : repos) { String u = r + c[0].replace('.', '/') + "/" + c[1] + "/" + c[2] + "/" + c[1] + "-" + c[2] + suffix; if (exists(u)) return u; }
        return null;
    }

    static String tag(String s, String t) { Matcher m = Pattern.compile("(?s)<" + t + ">\\s*(.*?)\\s*</" + t + ">").matcher(s); return m.find() ? m.group(1) : ""; }

    static String libInfo(String cs) throws Exception {
        String[] c = coord(cs);
        String pom = find(c, ".pom");
        if (pom == null) throw new IOException("Not found in Google Maven, Maven Central or JitPack: " + cs);
        String x = text(pom), head = x.replaceAll("(?s)<(licenses|developers|contributors|dependencies|scm|organization|parent|build)>.*?</\\1>", "");
        StringBuilder o = new StringBuilder(c[0] + ":" + c[1] + ":" + c[2] + "\nName: " + tag(head, "name") + "\nDescription: " + tag(head, "description").replaceAll("\\s+", " ") + "\nURL: " + tag(head, "url") + "\n");
        Matcher l = Pattern.compile("(?s)<license>.*?<name>(.*?)</name>").matcher(x);
        o.append("License: ");
        while (l.find()) o.append(l.group(1).trim()).append("; ");
        o.append("\nPackaging: ").append(find(c, ".aar") != null ? "aar (Android library)" : find(c, ".jar") != null ? "jar" : "pom only").append("\nSources jar: ").append(find(c, "-sources.jar") != null ? "yes (use lib_source to read code)" : "no").append("\nFound at: ").append(pom).append("\n\nDependencies:\n");
        String deps = tag(x.replaceAll("(?s)<dependencyManagement>.*?</dependencyManagement>", ""), "dependencies");
        Matcher d = Pattern.compile("(?s)<dependency>(.*?)</dependency>").matcher(deps);
        int n = 0;
        while (d.find()) { String b = d.group(1), v = tag(b, "version"), sc = tag(b, "scope"); o.append("  ").append(tag(b, "groupId")).append(':').append(tag(b, "artifactId")).append(':').append(v.length() > 0 ? v : "(managed by parent/BOM)").append(sc.length() > 0 ? "  [" + sc + "]" : "").append('\n'); n++; }
        if (n == 0) o.append("  none declared\n");
        return o.toString();
    }

    static String bodyOf(byte[] d, String name) throws Exception {
        if (d.length > 8 && d[0] == 3 && d[1] == 0) return Axml.decode(d);
        for (int i = 0; i < d.length && i < 4000; i++) if (d[i] == 0) return "Binary file, " + d.length + " bytes: " + name;
        String s = new String(d, "UTF-8");
        return s.length() > 60000 ? s.substring(0, 60000) + "\n... truncated" : s;
    }

    static String libSource(String cs, String path, String filter) throws Exception {
        String[] c = coord(cs);
        String url = find(c, "-sources.jar"), kind = "sources";
        if (url == null) { kind = "binary only (no sources jar published)"; url = find(c, ".aar"); if (url == null) url = find(c, ".jar"); }
        if (url == null) throw new IOException("Library not found: " + cs);
        Zip z = new Zip(new HttpRd(url));
        List<String> hit = new ArrayList<String>();
        for (String n : z.e.keySet()) if (path.length() > 0 ? (n.equals(path) || n.endsWith("/" + path)) : n.toLowerCase().contains(filter) && !n.endsWith("/")) hit.add(n);
        if (path.length() > 0 && hit.size() == 1) return "// " + c[0] + ":" + c[1] + ":" + c[2] + " " + hit.get(0) + "\n" + bodyOf(z.get(hit.get(0)), hit.get(0));
        if (path.length() > 0 && hit.isEmpty()) throw new IOException("No file matches " + path);
        StringBuilder o = new StringBuilder(c[0] + ":" + c[1] + ":" + c[2] + " [" + kind + "] " + hit.size() + " files" + (path.length() > 0 ? " match, pass a longer path" : "") + ":\n");
        for (int i = 0; i < Math.min(300, hit.size()); i++) o.append(hit.get(i)).append('\t').append(z.e.get(hit.get(i))[2]).append('\n');
        return o.toString();
    }

    static String libSearch(String q, int n) throws Exception {
        String j = text("https://search.maven.org/solrsearch/select?q=" + URLEncoder.encode(q, "UTF-8") + "&rows=" + n + "&wt=json");
        Matcher m = Pattern.compile("\"id\":\"([^\"]+)\".*?\"latestVersion\":\"([^\"]+)\"").matcher(j);
        StringBuilder o = new StringBuilder();
        while (m.find()) o.append(m.group(1)).append(':').append(m.group(2)).append('\n');
        return o.length() == 0 ? "No results (Google Maven libraries such as androidx are not searchable; use lib_info with group:artifact)" : o.toString();
    }

    /* ---------- entry point ---------- */
    public static String run(String op, JSONObject a) throws Exception {
        if (op.equals("lib_search")) return libSearch(a.getString("query"), Math.min(25, a.optInt("limit", 10)));
        if (op.equals("lib_info")) return libInfo(a.getString("coord"));
        if (op.equals("lib_source")) return libSource(a.getString("coord"), a.optString("path"), a.optString("filter").toLowerCase());
        Zip z = open(a.getString("src"));
        int limit = a.optInt("limit", 0);
        if (op.equals("scan_manifest")) { Mf m = parse(z); return render(m) + "\nRisks:\n" + risks(m); }
        if (op.equals("scan_secrets")) return secrets(z, limit > 0 ? limit : 30);
        if (op.equals("scan_libs")) return libs(z, dexPass(z));
        if (op.equals("scan_apk")) {
            DexInfo di = dexPass(z);
            Mf m = parse(z);
            return "APK size " + z.rd.size() + " bytes, " + z.e.size() + " files, " + di.files + " dex, " + di.classes + " classes, " + di.methods + " methods"
                    + (di.classes > 0 ? ", " + (100 * di.shortN / di.classes) + "% of classes have names of 1-2 letters" + (100 * di.shortN / di.classes > 40 ? " (looks obfuscated)" : "") : "")
                    + "\n\n" + render(m) + "\nRisks:\n" + risks(m) + "\n" + libs(z, di) + "\nLargest packages:\n" + packages(di, 15);
        }
        if (op.equals("scan_dex")) {
            String f = a.optString("filter").toLowerCase(), only = a.optString("dex");
            int max = Math.min(300, limit > 0 ? limit : 30), shown = 0, matched = 0;
            StringBuilder o = new StringBuilder();
            for (String n : z.e.keySet()) {
                if (!n.matches("classes\\d*\\.dex") || (only.length() > 0 && !n.equals(only))) continue;
                Dex d = new Dex(z.get(n));
                if (f.length() == 0) { DexInfo di = new DexInfo(); o.append(n).append(": ").append(d.cN).append(" classes, ").append(d.mN).append(" methods\n"); continue; }
                for (int k = 0; k < d.cN; k++) if (d.cls(d.i(d.cO + k * 32)).toLowerCase().contains(f)) { matched++; if (shown < max) { o.append("// ").append(n).append('\n').append(d.outline(k, false)).append('\n'); shown++; } }
            }
            if (f.length() == 0) return o + "\nLargest packages:\n" + packages(dexPass(z), 25) + "\nPass filter (a package or class name) to get code outlines.";
            return matched == 0 ? "No class matches " + f : o + (matched > shown ? "// " + (matched - shown) + " more classes match, raise limit\n" : "");
        }
        throw new IOException("Unknown scan " + op);
    }
}
