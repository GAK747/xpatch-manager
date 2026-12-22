package io.xpatch.hook;

import android.app.Application;
import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public class LogSupport {
    private static final String TAG = "XPatchLog";
    private static final long MAX_LOG_FILE_SIZE = 16777216;
    private static final String SETTINGS_URI = "content://io.xpatch.FrameworkBridge";
    private static final Pattern LEVEL_ERROR = Pattern.compile(
            "\\[(ERROR|E|FATAL|SEVERE)\\]|\\b(ERROR|FATAL|SEVERE)\\b|Exception|Error:|错误|失败");
    private static final Pattern LEVEL_WARN = Pattern.compile(
            "\\[(WARN|WARNING|W)\\]|\\b(WARN|WARNING)\\b|警告");
    private static final Pattern LEVEL_DEBUG = Pattern.compile(
            "\\[(DEBUG|D|TRACE|V|VERBOSE)\\]|\\b(DEBUG|TRACE|VERBOSE)\\b");
    private static final Pattern LEVEL_INFO = Pattern.compile("\\[(INFO|I)\\]|\\bINFO\\b");

    private static final int MAX_ROTATE_INDEX = 512;

    private static final SimpleDateFormat format =
        new SimpleDateFormat("'['yyyy-MM-dd'T'HH:mm:ss.SSS']'");

    private static volatile boolean reportedFailure = false;

    private static final Map<String, File> activeFiles = new HashMap<String, File>();

    private static volatile String cachedProcessName;

    private static long lastLimitCheckAt;

    private static final class LogSettings {
        boolean enabled = true;
        int level = 0;
        long fileSizeLimit = MAX_LOG_FILE_SIZE;
        int limitMode = 0;
        long totalSizeLimit = 256L * 1024L * 1024L;
        int entryLimit = 50000;
        int fileCountLimit = 500;
    }

    private static volatile LogSettings lastSettings = new LogSettings();

    private static long lastSettingsLoadAt;

    private static LogSettings loadSettings() {
        long now = SystemClock.elapsedRealtime();
        if (lastSettingsLoadAt != 0 && now - lastSettingsLoadAt < 1000L) {
            return lastSettings;
        }
        Context ctx = appContext();
        if (ctx == null) {
            return lastSettings;
        }
        try {
            Bundle result = ctx.getContentResolver().call(
                    Uri.parse(SETTINGS_URI), "getLogSettings", null, null);
            if (result == null) {
                return lastSettings;
            }
            LogSettings settings = new LogSettings();
            settings.enabled = result.getBoolean("logEnabled", true);
            settings.level = result.getInt("logLevelFilter", 0);
            settings.fileSizeLimit =
                    Math.max(1, Math.min(1024, result.getInt("logFileSizeLimitMb", 16)))
                            * 1024L * 1024L;
            settings.limitMode = result.getInt("logLimitMode", 0);
            settings.totalSizeLimit =
                    Math.max(16, Math.min(4096, result.getInt("logTotalSizeLimitMb", 256)))
                            * 1024L * 1024L;
            settings.entryLimit = Math.max(1000, result.getInt("logEntryLimit", 50000));
            settings.fileCountLimit = Math.max(10, result.getInt("logFileCountLimit", 500));
            lastSettings = settings;
            lastSettingsLoadAt = now;
            return settings;
        } catch (Throwable ignored) {
            return lastSettings;
        }
    }

    private static int levelOf(String message) {
        if (LEVEL_ERROR.matcher(message).find()) return 4;
        if (LEVEL_WARN.matcher(message).find()) return 3;
        if (LEVEL_DEBUG.matcher(message).find()) return 1;
        if (LEVEL_INFO.matcher(message).find()) return 2;
        return 2;
    }

    public static synchronized void writeLine(String str, String second) {
        if (second == null) {
            return;
        }
        LogSettings settings = loadSettings();
        if (!settings.enabled) {
            return;
        }
        if (settings.level > 0 && levelOf(second) < settings.level) {
            return;
        }
        byte[] bytes;
        try {
            bytes = (format.format(Long.valueOf(System.currentTimeMillis()))
                    + " " + processTag() + " " + second + "\n").getBytes("UTF-8");
        } catch (Throwable th) {
            reportFailure("日志编码失败", th);
            return;
        }
        if (writeToDisk(str, bytes, settings.fileSizeLimit)) {
            if (settings.limitMode != 0) {
                long now = SystemClock.elapsedRealtime();
                if (now - lastLimitCheckAt >= 1000L) {
                    lastLimitCheckAt = now;
                    enforceLimits(settings);
                    requestGlobalLimitCleanup();
                }
            }
            return;
        }
        reportFailure("模块日志无可用目录：" + str, null);
    }

    private static String processTag() {
        String name = AppEnv.processName;
        if (TextUtils.isEmpty(name)) {
            name = cachedProcessName;
        }
        if (TextUtils.isEmpty(name)) {
            try {
                name = Application.getProcessName();
            } catch (Throwable ignored) {
            }
            if (TextUtils.isEmpty(name)) {
                try {
                    java.io.BufferedReader reader =
                            new java.io.BufferedReader(new java.io.FileReader("/proc/self/cmdline"));
                    try {
                        name = reader.readLine().trim();
                    } finally {
                        reader.close();
                    }
                } catch (Throwable ignored) {
                }
            }
            cachedProcessName = name;
        }
        int pid = Process.myPid();
        return TextUtils.isEmpty(name) ? "[" + pid + "]" : "[" + pid + ":" + name + "]";
    }

    private static boolean writeToDisk(String module, byte[] bytes, long maxFileSize) {
        String key = XpHook.normalizeLogModulePackage(module);
        File cached = activeFiles.get(key);
        if (cached != null
                && cached.length() + bytes.length <= maxFileSize
                && append(cached, bytes)) {
            return true;
        }
        if (cached != null) {
            activeFiles.remove(key);
        }
        List<File> candidates = candidateFiles(key, bytes.length, maxFileSize);
        for (int i = 0; i < candidates.size(); i++) {
            File candidate = candidates.get(i);
            if (append(candidate, bytes)) {
                activeFiles.put(key, candidate);
                return true;
            }
        }
        return false;
    }

    private static boolean append(File file, byte[] bytes) {
        try {
            FileOutputStream fileOutputStream = new FileOutputStream(file, true);
            try {
                fileOutputStream.write(bytes);
                fileOutputStream.flush();
            } finally {
                fileOutputStream.close();
            }
            return true;
        } catch (Throwable th) {
            return false;
        }
    }

    private static void reportFailure(String message, Throwable th) {
        if (reportedFailure) return;
        reportedFailure = true;
        Log.e(TAG, "日志无法落盘：" + message, th);
    }

    private static List<File> candidateFiles(String dirName, int size, long maxFileSize) {
        List<File> files = new ArrayList<File>(2);
        String pkg = AppEnv.packageName;
        if (!TextUtils.isEmpty(pkg)) {
            try {
                File external = Environment.getExternalStorageDirectory();
                if (external != null) {
                    File base = new File(external, "Android/data/" + pkg + "/.logs");
                    File file = pickFile(new File(base, dirName), size, maxFileSize);
                    if (file != null) {
                        files.add(file);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        try {
            Context ctx = appContext();
            if (ctx != null) {
                File base = new File(ctx.getFilesDir(), "xpatch-logs");
                File file = pickFile(new File(base, dirName), size, maxFileSize);
                if (file != null) {
                    files.add(file);
                }
            }
        } catch (Throwable ignored) {
        }
        return files;
    }

    private static File pickFile(File dir, int size, long maxFileSize) {
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            if (!dir.isDirectory()) {
                return null;
            }
            for (int i = 0; i < MAX_ROTATE_INDEX; i++) {
                File candidate = new File(dir, i == 0 ? "logs.log" : "logs_" + i + ".log");
                if (!candidate.exists() || candidate.length() + ((long) size) <= maxFileSize) {
                    return candidate;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static void requestGlobalLimitCleanup() {
        Context ctx = appContext();
        if (ctx == null) return;
        try {
            ctx.getContentResolver().call(
                    Uri.parse(SETTINGS_URI), "enforceLogLimits", null, null);
        } catch (Throwable ignored) {
        }
    }

    private static void enforceLimits(LogSettings settings) {
        if (settings.limitMode == 0) {
            return;
        }
        try {
            List<File> files = new ArrayList<File>();
            Context ctx = appContext();
            if (ctx != null) {
                collectLogFiles(files, new File(ctx.getFilesDir(), "xpatch-logs"));
            }
            File external = Environment.getExternalStorageDirectory();
            if (external != null) {
                collectLogFiles(files, new File(external, "Android/data"));
            }
            if (files.isEmpty()) {
                return;
            }
            Collections.sort(files, new Comparator<File>() {
                @Override
                public int compare(File left, File right) {
                    long diff = left.lastModified() - right.lastModified();
                    if (diff < 0) return -1;
                    if (diff > 0) return 1;
                    return left.getAbsolutePath().compareTo(right.getAbsolutePath());
                }
            });
            if (settings.limitMode == 1) {
                long total = 0;
                for (File file : files) total += file.length();
                while (total > settings.totalSizeLimit && !files.isEmpty()) {
                    File oldest = files.remove(0);
                    total -= oldest.length();
                    deleteLogFile(oldest);
                }
            } else if (settings.limitMode == 3) {
                while (files.size() > settings.fileCountLimit) {
                    deleteLogFile(files.remove(0));
                }
            } else if (settings.limitMode == 2) {
                long total = 0;
                List<Long> counts = new ArrayList<Long>(files.size());
                for (File file : files) {
                    long count = countLines(file);
                    counts.add(count);
                    total += count;
                }
                while (total > settings.entryLimit && !files.isEmpty()) {
                    long count = counts.remove(0);
                    total -= count;
                    deleteLogFile(files.remove(0));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void collectLogFiles(List<File> out, File dir) {
        if (dir == null || !dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.isDirectory()) {
                collectLogFiles(out, child);
            } else if (child.getName().endsWith(".log")
                    && (child.getAbsolutePath().contains(File.separator + ".logs" + File.separator)
                            || child.getAbsolutePath().contains(File.separator + "xpatch-logs" + File.separator))) {
                out.add(child);
            }
        }
    }

    private static long countLines(File file) {
        long count = 0;
        try {
            BufferedReader reader = new BufferedReader(new FileReader(file));
            try {
                while (reader.readLine() != null) count++;
            } finally {
                reader.close();
            }
        } catch (Throwable ignored) {
        }
        return count;
    }

    private static void deleteLogFile(File file) {
        try {
            if (file.delete()) {
                activeFiles.values().remove(file);
            }
        } catch (Throwable ignored) {
        }
    }

    private static Context appContext() {
        Context cached = AppEnv.appContext;
        if (cached != null) {
            return cached;
        }
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object thread = at.getMethod("currentActivityThread").invoke(null);
            if (thread == null) return null;
            Class<?> type = thread.getClass();
            while (type != null) {
                try {
                    java.lang.reflect.Field f = type.getDeclaredField("mInitialApplication");
                    f.setAccessible(true);
                    Object app = f.get(thread);
                    if (app instanceof Context) {
                        return new ContextWrapper((Context) app);
                    }
                    break;
                } catch (NoSuchFieldException e) {
                    type = type.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
