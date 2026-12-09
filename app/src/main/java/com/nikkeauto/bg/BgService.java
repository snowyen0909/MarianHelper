package com.nikkeauto.bg;

import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.nikkeauto.IBgService;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.concurrent.TimeUnit;

/**
 * 背景模式（實驗）：由 Shizuku 以 shell 身分啟動的服務。
 *
 * 1. 建一塊看不見的虛擬螢幕，畫面送進 ImageReader；
 * 2. 用 am start --display 把遊戲開在那塊螢幕上；
 * 3. 用 InputManager.injectInputEvent 把點擊送到那塊螢幕。
 *
 * 做法參考三月七小助手（March7thAssistant，GPL-3.0）安卓版的 device-service。
 * 這裡的程式碼跑在另一個行程，不能用 App 的類別或設定，所有結果都經過 AIDL 回傳。
 */
// 這段程式跑在 Shizuku 的 shell 行程（app_process），不受一般 App 的隱藏 API 限制
@SuppressLint({"BlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi", "SoonBlockedPrivateApi"})
public class BgService extends IBgService.Stub {
    // DisplayManager 隱藏的旗標
    private static final int FLAG_SUPPORTS_TOUCH = 1 << 6;
    private static final int FLAG_ROTATES_WITH_CONTENT = 1 << 7;
    private static final int FLAG_TRUSTED = 1 << 10;
    private static final int FLAG_OWN_DISPLAY_GROUP = 1 << 11;
    private static final int FLAG_ALWAYS_UNLOCKED = 1 << 12;
    private static final int FLAG_TOUCH_FEEDBACK_DISABLED = 1 << 13;
    private static final int FLAG_OWN_FOCUS = 1 << 14;
    private static final int FLAG_DEVICE_DISPLAY_GROUP = 1 << 15;
    private static final int FLAG_STEAL_TOP_FOCUS_DISABLED = 1 << 16;

    /** injectInputEvent 的「等待結果」模式：回傳時事件已送到視窗。 */
    private static final int MODE_WAIT_FOR_RESULT = 1;
    private static final int MODE_ASYNC = 0;

    private final Object lock = new Object();
    private String lastError = "";
    private String initTrace = "";

    private HandlerThread captureThread;
    private ImageReader reader;
    private VirtualDisplay display;
    private Image latest;
    private long frames;

    private Object inputManager;
    private Method injectMethod;
    private Method setDisplayId;

    /** Shizuku 在有 Looper 的主執行緒上呼叫建構子；Android 14 起建立系統 Context 需要這個 Looper。 */
    public BgService() {
        try {
            ShellContext.get();
        } catch (Throwable t) {
            lastError = "準備 Context 失敗：" + t;
        }
        initTrace = ShellContext.trace.toString();
    }

    @Override
    public void destroy() {
        release();
        System.exit(0);
    }

    @Override
    public String init() {
        StringBuilder sb = new StringBuilder(initTrace);
        sb.append("服務行程 uid=").append(android.os.Process.myUid())
                .append("（2000＝shell，0＝root）\n");
        sb.append("Android ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT)
                .append(" / ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        try {
            prepareInput();
            sb.append("輸入注入：可用（").append(inputManager.getClass().getSimpleName()).append("）\n");
        } catch (Throwable t) {
            sb.append("輸入注入：失敗 ").append(t).append('\n');
        }
        return sb.toString();
    }

    // ---------------- 虛擬螢幕 ----------------

    @Override
    public int createDisplay(int width, int height, int dpi) {
        release();
        String stage = "ShellContext";
        try {
            ShellContext ctx = ShellContext.get();
            stage = "DisplayManager";
            Constructor<DisplayManager> c = DisplayManager.class.getDeclaredConstructor(android.content.Context.class);
            c.setAccessible(true);
            DisplayManager dm = c.newInstance(ctx);

            stage = "ImageReader";
            captureThread = new HandlerThread("bg-capture");
            captureThread.start();
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 4);
            reader.setOnImageAvailableListener(this::onImage, new Handler(captureThread.getLooper()));

            stage = "createVirtualDisplay";
            int flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION
                    | DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                    | FLAG_SUPPORTS_TOUCH | FLAG_ROTATES_WITH_CONTENT;
            // 不加「移除時銷毀內容」：停止測試後遊戲會回到手機螢幕
            if (Build.VERSION.SDK_INT >= 33) {
                flags |= FLAG_TRUSTED | FLAG_OWN_DISPLAY_GROUP | FLAG_ALWAYS_UNLOCKED | FLAG_TOUCH_FEEDBACK_DISABLED;
            }
            if (Build.VERSION.SDK_INT >= 34) {
                flags |= FLAG_OWN_FOCUS | FLAG_DEVICE_DISPLAY_GROUP | FLAG_STEAL_TOP_FOCUS_DISABLED;
            }
            display = dm.createVirtualDisplay("MarianHelper", width, height, dpi, reader.getSurface(), flags);
            if (display == null) throw new IllegalStateException("回傳 null");
            return display.getDisplay().getDisplayId();
        } catch (Throwable t) {
            Throwable cause = t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            lastError = stage + " 失敗：" + cause;
            release();
            return -1;
        }
    }

    private void onImage(ImageReader r) {
        Image img;
        try {
            img = r.acquireLatestImage();
        } catch (Throwable t) {
            return;
        }
        if (img == null) return;
        synchronized (lock) {
            if (latest != null) latest.close();
            latest = img;
            frames++;
        }
    }

    /** 把 Image 轉成 Bitmap（處理每列尾端的補白）。呼叫端要持有 lock。 */
    private Bitmap toBitmap(Image img) {
        Image.Plane p = img.getPlanes()[0];
        ByteBuffer buf = p.getBuffer();
        buf.rewind();
        int w = img.getWidth(), h = img.getHeight();
        int rowPixels = p.getRowStride() / p.getPixelStride();
        Bitmap full = Bitmap.createBitmap(rowPixels, h, Bitmap.Config.ARGB_8888);
        full.copyPixelsFromBuffer(buf);
        if (rowPixels == w) return full;
        Bitmap crop = Bitmap.createBitmap(full, 0, 0, w, h);
        full.recycle();
        return crop;
    }

    @Override
    public byte[] frame(int maxWidth, int quality) {
        Bitmap bmp;
        synchronized (lock) {
            if (latest == null) return new byte[0];
            try {
                bmp = toBitmap(latest);
            } catch (Throwable t) {
                lastError = "取畫面失敗：" + t;
                return new byte[0];
            }
        }
        if (maxWidth > 0 && bmp.getWidth() > maxWidth) {
            int h = Math.round(bmp.getHeight() * (maxWidth / (float) bmp.getWidth()));
            Bitmap s = Bitmap.createScaledBitmap(bmp, maxWidth, h, true);
            bmp.recycle();
            bmp = s;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, out);
        bmp.recycle();
        return out.toByteArray();
    }

    @Override
    public String frameStats() {
        synchronized (lock) {
            if (latest == null) return frames + ",-1";
            try {
                Image.Plane p = latest.getPlanes()[0];
                ByteBuffer buf = p.getBuffer();
                int w = latest.getWidth(), h = latest.getHeight();
                int row = p.getRowStride(), px = p.getPixelStride();
                long sum = 0;
                int n = 0;
                for (int y = h / 20; y < h; y += h / 20) {
                    for (int x = w / 20; x < w; x += w / 20) {
                        int i = y * row + x * px;
                        int r = buf.get(i) & 0xff, g = buf.get(i + 1) & 0xff, b = buf.get(i + 2) & 0xff;
                        sum += (r * 299 + g * 587 + b * 114) / 1000;
                        n++;
                    }
                }
                return frames + "," + (n == 0 ? 0 : sum / n);
            } catch (Throwable t) {
                return frames + ",-1";
            }
        }
    }

    // ---------------- 遊戲 ----------------

    @Override
    public String startGame(String pkg, int displayId, boolean forceStop) {
        StringBuilder sb = new StringBuilder();
        if (forceStop) {
            sb.append("$ am force-stop ").append(pkg).append('\n').append(sh("am force-stop " + pkg));
        }
        String resolved = sh("cmd package resolve-activity --brief -c android.intent.category.LAUNCHER " + pkg);
        String component = null;
        for (String line : resolved.split("\n")) {
            if (line.contains("/")) component = line.trim();
        }
        if (component == null) {
            lastError = "找不到遊戲的啟動畫面：" + resolved;
            return sb.append(lastError).toString();
        }
        String cmd = "am start --display " + displayId + " -n " + component;
        sb.append("$ ").append(cmd).append('\n').append(sh(cmd));
        return sb.toString();
    }

    /** 在服務行程（shell 身分）執行指令，最多等 15 秒。 */
    private static boolean validPkg(String pkg) {
        return pkg != null && pkg.matches("[A-Za-z0-9_.]+");
    }

    @Override
    public String audioMode(String pkg) {
        if (!validPkg(pkg)) return "error";
        String out = sh("appops get " + pkg + " PLAY_AUDIO");
        // 例：「PLAY_AUDIO: ignore; time=...」；沒設定過會是「No operations.」
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("PLAY_AUDIO:\\s*([a-z]+)").matcher(out);
        if (m.find()) return m.group(1);
        return out.contains("No operations") ? "default" : "error";
    }

    @Override
    public String setAudioMode(String pkg, String mode) {
        if (!validPkg(pkg)) return "error";
        if (!"allow".equals(mode) && !"ignore".equals(mode) && !"default".equals(mode)) return "error";
        sh("appops set " + pkg + " PLAY_AUDIO " + mode);
        return audioMode(pkg);
    }

    private static String sh(String cmd) {
        try {
            java.lang.Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            if (!p.waitFor(15, TimeUnit.SECONDS)) {
                p.destroy();
                return "（逾時）\n";
            }
            InputStream in = p.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toString("UTF-8");
        } catch (Throwable t) {
            return "執行失敗：" + t + "\n";
        }
    }

    // ---------------- 輸入 ----------------

    private void prepareInput() throws Exception {
        if (injectMethod != null) return;
        Object im;
        if (Build.VERSION.SDK_INT < 34) {
            Class<?> c = Class.forName("android.hardware.input.InputManager");
            im = c.getMethod("getInstance").invoke(null);
        } else {
            Object fromCtx = null;
            try {
                fromCtx = ShellContext.get().getSystemService("input");
            } catch (Throwable ignored) {
            }
            im = fromCtx != null ? fromCtx
                    : Class.forName("android.hardware.input.InputManagerGlobal").getMethod("getInstance").invoke(null);
        }
        injectMethod = im.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
        setDisplayId = InputEvent.class.getMethod("setDisplayId", int.class);
        inputManager = im;
    }

    private boolean inject(InputEvent e, int displayId, int mode) {
        try {
            prepareInput();
            setDisplayId.invoke(e, displayId);
            return (Boolean) injectMethod.invoke(inputManager, e, mode);
        } catch (java.lang.reflect.InvocationTargetException t) {
            Throwable c = t.getCause();
            lastError = c instanceof SecurityException
                    ? "系統拒絕模擬點擊（小米請在開發者選項開啟「USB 偵錯（安全設定）」）：" + c.getMessage()
                    : "點擊失敗：" + c;
            return false;
        } catch (Throwable t) {
            lastError = "點擊失敗：" + t;
            return false;
        }
    }

    private MotionEvent motion(long down, int action, float x, float y) {
        MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        return e;
    }

    @Override
    public boolean tap(int displayId, float x, float y) {
        long down = SystemClock.uptimeMillis();
        boolean a = inject(motion(down, MotionEvent.ACTION_DOWN, x, y), displayId, MODE_WAIT_FOR_RESULT);
        SystemClock.sleep(60);
        boolean b = inject(motion(down, MotionEvent.ACTION_UP, x, y), displayId, MODE_WAIT_FOR_RESULT);
        return a && b;
    }

    @Override
    public boolean swipe(int displayId, float x1, float y1, float x2, float y2, int durationMs) {
        long down = SystemClock.uptimeMillis();
        boolean ok = inject(motion(down, MotionEvent.ACTION_DOWN, x1, y1), displayId, MODE_WAIT_FOR_RESULT);
        int steps = Math.max(2, durationMs / 10);
        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            inject(motion(down, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * t, y1 + (y2 - y1) * t), displayId, MODE_ASYNC);
            SystemClock.sleep(10);
        }
        return inject(motion(down, MotionEvent.ACTION_UP, x2, y2), displayId, MODE_WAIT_FOR_RESULT) && ok;
    }

    @Override
    public boolean back(int displayId) {
        long now = SystemClock.uptimeMillis();
        KeyEvent d = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
        KeyEvent u = new KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0, 0,
                KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD);
        return inject(d, displayId, MODE_WAIT_FOR_RESULT) & inject(u, displayId, MODE_WAIT_FOR_RESULT);
    }

    // ---------------- 收尾 ----------------

    @Override
    public String release() {
        synchronized (lock) {
            if (latest != null) {
                latest.close();
                latest = null;
            }
            frames = 0;
        }
        try {
            if (display != null) display.release();
        } catch (Throwable ignored) {
        }
        display = null;
        try {
            if (reader != null) reader.close();
        } catch (Throwable ignored) {
        }
        reader = null;
        if (captureThread != null) captureThread.quitSafely();
        captureThread = null;
        return "已釋放虛擬螢幕";
    }

    @Override
    public void stopGame(String pkg) {
        sh("am force-stop " + pkg);
    }

    @Override
    public String lastError() {
        return lastError;
    }
}
