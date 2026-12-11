package io.xpatch.hook;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.Signature;
import io.xpatch.core.module.RemoteModule;
import java.util.List;

public class AppEnv {
    public static final String SIG_MODE_OFF = "off";
    public static final String SIG_MODE_JAVA = "java";
    public static final String SIG_MODE_JAVA_FILE = "java_file";
    public static final String SIG_MODE_DEEP = "deep";

    public static volatile ClassLoader appClassLoader = null;
    public static volatile Context appContext = null;
    public static volatile ApplicationInfo baseApp = null;
    public static volatile String buildNonce = null;
    public static volatile int core_ver = 1;
    public static volatile ClassLoader hook_core_cl = null;
    public static volatile boolean nativeLoadedByHookCore = false;
    public static volatile List<RemoteModule> modules = null;
    public static volatile String o_apk_path = null;
    public static volatile String packageName = null;
    public static volatile String processName = null;
    public static volatile long read_version_code = -1;
    public static volatile String selfApk;
    public static volatile String wrapperApk;
    public static volatile int sign_bypass_type;
    public static volatile Signature[] signatures;
    public static volatile String source_apk_path;

    public static volatile String sig_mode = SIG_MODE_JAVA;
    public static volatile boolean sig_mode_explicit = false;
    public static volatile String signing_details = null;

    public static volatile String managerPackage = "io.xpatch";
}
