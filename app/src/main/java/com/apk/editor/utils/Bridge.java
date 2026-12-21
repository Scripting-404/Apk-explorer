package com.apk.editor.utils;

import android.content.Context;
import android.os.Build;
import java.io.File;

/** Public entry points used by the MCP service. */
public class Bridge {
    public static void dexToSmali(File in, File out, String dexName) {
        new DexToSmali(false, in, out, Build.VERSION.SDK_INT, dexName).execute();
    }

    public static void smaliToDex(File smaliDir, File dex, Context context) {
        new SmaliToDex(smaliDir, dex, 0, context).execute();
    }
}
