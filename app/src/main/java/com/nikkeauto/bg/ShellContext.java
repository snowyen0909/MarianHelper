package com.nikkeauto.bg;

import android.annotation.SuppressLint;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Build;
import android.os.Process;

import androidx.annotation.RequiresApi;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 以 com.android.shell 的身分向系統服務報到的 Context。
 *
 * 背景服務由 Shizuku 用 app_process 啟動，沒有 Application，也沒有現成的 Context；
 * 而 DisplayManager 等介面要靠 Context 裡的套件名稱做權限檢查。
 * 做法改寫自三月七小助手（March7thAssistant，GPL-3.0）的 ShellContext／SystemContext，
 * 它又參考 scrcpy（Apache-2.0）的 FakeContext。
 *
 * Android 10～13 用空底座就夠了；Android 14 起輸入服務與新版 DisplayManager 會查系統服務，
 * 才借一個系統 Context 當底座（必須在有 Looper 的執行緒上第一次建立）。
 */
// 這段程式跑在 Shizuku 的 shell 行程（app_process），不受一般 App 的隱藏 API 限制
@SuppressLint({"BlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi", "SoonBlockedPrivateApi"})
final class ShellContext extends ContextWrapper {
    static final String PACKAGE = "com.android.shell";

    private static ShellContext instance;
    private static Exception initFailure;
    static final StringBuilder trace = new StringBuilder();

    private ShellContext(Context base) {
        super(base);
    }

    static synchronized ShellContext get() throws Exception {
        if (initFailure != null) throw initFailure;
        if (instance == null) {
            trace.append("sdk=").append(Build.VERSION.SDK_INT).append(" uid=").append(Process.myUid()).append('\n');
            try {
                Context base = Build.VERSION.SDK_INT >= 34 ? systemContext() : null;
                instance = new ShellContext(base);
                trace.append("base=").append(base == null ? "null（舊版不需要）" : base.getClass().getName()).append('\n');
            } catch (Exception e) {
                initFailure = e;
                trace.append("建立 Context 失敗：").append(e).append('\n');
                throw e;
            }
        }
        return instance;
    }

    /** 只要 ActivityThread 的系統 Context，不做系統行程專用的完整 attach。 */
    private static Context systemContext() throws Exception {
        Class<?> at = Class.forName("android.app.ActivityThread");
        Field current = at.getDeclaredField("sCurrentActivityThread");
        current.setAccessible(true);
        Object thread = current.get(null);
        if (thread == null) {
            Constructor<?> c = at.getDeclaredConstructor();
            c.setAccessible(true);
            thread = c.newInstance();
            Field system = at.getDeclaredField("mSystemThread");
            system.setAccessible(true);
            system.setBoolean(thread, true);
            current.set(null, thread);
            trace.append("ActivityThread 已建立\n");
            // 部分 ROM 在 getSystemContext 讀顯示資訊時會用到設定控制器
            try {
                Field config = at.getDeclaredField("mConfigurationController");
                config.setAccessible(true);
                if (config.get(thread) == null) {
                    Constructor<?> init = config.getType().getDeclaredConstructor(
                            Class.forName("android.app.ActivityThreadInternal"));
                    init.setAccessible(true);
                    config.set(thread, init.newInstance(thread));
                }
            } catch (Throwable t) {
                trace.append("mConfigurationController 無法設定：").append(t).append('\n');
            }
        }
        Method get = at.getDeclaredMethod("getSystemContext");
        get.setAccessible(true);
        Object base = get.invoke(thread);
        if (base == null) throw new IllegalStateException("getSystemContext 回傳 null");
        return (Context) base;
    }

    @Override
    public String getPackageName() {
        return PACKAGE;
    }

    @Override
    public String getOpPackageName() {
        return PACKAGE;
    }

    @RequiresApi(31)
    @Override
    public AttributionSource getAttributionSource() {
        return new AttributionSource.Builder(Process.SHELL_UID).setPackageName(PACKAGE).build();
    }

    @Override
    public String getAttributionTag() {
        return null;
    }

    /** Android 14 起建立虛擬螢幕時會讀裝置 ID，0 代表預設裝置。 */
    @RequiresApi(34)
    @Override
    public int getDeviceId() {
        return 0;
    }

    @Override
    public Context getApplicationContext() {
        return this;
    }

    /** 覆寫隱藏的 Context.getUserId()。 */
    public int getUserId() {
        return 0;
    }
}
