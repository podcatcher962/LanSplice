package com.lanlan.lansplice;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * 传输期间的前台服务。
 *
 * 为什么需要它：手机一锁屏，CPU 就进低功耗状态，WiFi 也会跟着省电降速，
 * 普通后台线程读网络会被挂住——大文件传到一半停在那里，用户解锁后发现
 * 进度条半天没动。前台服务做三件事：
 *
 *   1. startForeground：进程优先级抬到「用户可见」，不被系统随手回收；
 *   2. PARTIAL_WAKE_LOCK：锁屏后 CPU 不睡，网络读写继续跑；
 *   3. WifiLock（HIGH_PERF）：**只有 32 MB 以上的文件才拿**，禁止系统在传输
 *      途中把无线降到省电档；小文件几秒钟就完事，不值得为它多耗电。
 *
 * 服务只在传输期间存在：不传的时候没有服务、没有通知、没有锁，耗电与待机无异。
 *
 * 通知栏顺带显示进度——这是前台服务必须付出的代价（Android 规定前台服务
 * 一定要有通知），既然躲不掉，就把它做成有用的东西。
 *
 * 什么时候停：传输结束由调用方 end()；万一调用方忘了（WebView 崩了之类），
 * IDLE_MS 内没有任何进度就自己收摊，不留一条永远不动的「正在传输」。
 */
public class KeepAlive extends Service {

    static final String CHANNEL = "lansplice-xfer";
    static final int NID = 0x4C53;                  // 'LS'
    static final String A_START = "com.lanlan.lansplice.KA_START";
    static final String A_STOP = "com.lanlan.lansplice.KA_STOP";
    static final String E_TITLE = "ka_title";
    static final String E_TEXT = "ka_text";

    /** 硬件锁按小时租，每次进度都续租；真卡死时锁会自己过期，不会一直耗电。 */
    static final long WAKE_MS = 60L * 60 * 1000;
    /** 这么久没有任何进度就自己停，免得留一条骗人的通知。 */
    static final long IDLE_MS = 20L * 60 * 1000;
    /**
     * 到这个体积才值得把 WiFi 从省电模式拽起来。
     *
     * 小文件一两秒就传完，全程还不到省电模式的一次休眠周期，锁 WiFi 纯属白费；
     * 几十 MB 以上才会真的遇上「锁屏后无线降速」，那时候不锁就是几分钟变半小时。
     */
    static final long WIFI_MIN = 32L * 1024 * 1024;

    /** 活着的实例。没有它说明服务没起来（通知权限被关 / 后台启动被拒）。 */
    static volatile KeepAlive inst;

    PowerManager.WakeLock cpu;
    WifiManager.WifiLock wifi;
    boolean wifiOn;
    String title = Lang.t("正在传输");
    String text = "";
    int pct = -1;
    long touched;

    final Handler h = new Handler(Looper.getMainLooper());
    final Runnable watch = new Runnable() {
        public void run() {
            if (System.currentTimeMillis() - touched > IDLE_MS) {
                stopSelf();
                return;
            }
            h.postDelayed(this, 60L * 1000);
        }
    };

    // ------------------------------------------------------------ 对外三个方法

    /** 开始保活。t 是标题（正在下载 / 正在发送），x 是第一行说明。 */
    static void begin(Context c, String t, String x) {
        try {
            Intent i = new Intent(c, KeepAlive.class);
            i.setAction(A_START);
            if (t != null) {
                i.putExtra(E_TITLE, t);
            }
            if (x != null) {
                i.putExtra(E_TEXT, x);
            }
            if (Build.VERSION.SDK_INT >= 26) {
                c.startForegroundService(i);
            } else {
                c.startService(i);
            }
        } catch (Throwable ignored) {
            // 后台启动被系统拒绝（Android 12+ 的限制）、或者通知权限被关掉：
            // 传输照旧进行，只是没有保活。这里绝不能抛，否则一次传输就白传了。
        }
    }

    /** 更新进度。pct 传 -1 表示进度未知（不确定长度时）。任意线程可调。 */
    static void update(String x, int pct) {
        KeepAlive k = inst;
        if (k == null) {
            return;
        }
        k.text = x == null ? "" : x;
        k.pct = pct;
        k.touched = System.currentTimeMillis();
        k.refresh();
    }

    /**
     * 告诉服务这次要传多大，由它决定要不要锁 WiFi。
     * bytes 传 -1 表示不知道多大 —— 拿不准就当大的处理，否则大文件反而没保住。
     */
    static void wantWifi(long bytes) {
        KeepAlive k = inst;
        if (k == null) {
            return;
        }
        k.setWifi(bytes < 0 || bytes >= WIFI_MIN);
    }

    /** 传输结束（成功或失败都要调），把通知和锁一起收掉。 */
    static void end(Context c) {
        try {
            c.stopService(new Intent(c, KeepAlive.class));
        } catch (Throwable ignored) {
        }
    }

    static boolean running() {
        return inst != null;
    }

    // ------------------------------------------------------------ 生命周期

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        inst = this;
        Lang.init(this);          // 通知栏里的字也要跟着语言走
        touched = System.currentTimeMillis();
        // 必须在本方法里就报到，不能等到 onStartCommand。
        // startForegroundService() 一返回，系统只给 5 秒；而主线程这时往往正
        // 在建 WebView、加载网页（冷启动分享文件就是这条路），onStartCommand
        // 排不上队，5 秒一到就抛 ForegroundServiceDidNotStartInTimeException
        // 直接把进程杀掉——用户看到的是「闪退」，传输一个字节都没发出去。
        try {
            makeChannel();
            startForeground(NID, build());
        } catch (Throwable ignored) {
        }
        acquire();
        h.postDelayed(watch, 60L * 1000);
    }

    @Override
    public int onStartCommand(Intent it, int flags, int startId) {
        if (it != null && A_STOP.equals(it.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (it != null) {
            String t = it.getStringExtra(E_TITLE);
            if (t != null) {
                title = t;
            }
            String x = it.getStringExtra(E_TEXT);
            if (x != null) {
                text = x;
            }
        }
        // 必须在 5 秒内叫一次，否则系统直接判 ANR 并把服务停掉
        try {
            startForeground(NID, build());
        } catch (Throwable e) {
            // Android 14 起，前台服务类型与权限对不上会在这里抛 SecurityException。
            // 抛出去就是崩溃，用户只会看到「闪退」，所以就地退出服务、让传输裸奔。
            stopSelf();
            return START_NOT_STICKY;
        }
        touched = System.currentTimeMillis();
        acquire();                                  // 每次 startService 都续租
        return START_NOT_STICKY;                    // 被系统杀了不必复活：那时也没有传输了
    }

    @Override
    public void onDestroy() {
        h.removeCallbacks(watch);
        try {
            if (cpu != null && cpu.isHeld()) {
                cpu.release();
            }
        } catch (Throwable ignored) {
        }
        try {
            if (wifi != null && wifi.isHeld()) {
                wifi.release();
            }
        } catch (Throwable ignored) {
        }
        try {
            stopForeground(true);
        } catch (Throwable ignored) {
        }
        if (inst == this) {
            inst = null;
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------ 锁

    /** 只锁 CPU。WiFi 锁要不要拿，由文件大小决定（见 wantWifi）。 */
    private void acquire() {
        try {
            if (cpu == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lansplice:xfer");
                cpu.setReferenceCounted(false);
            }
            cpu.acquire(WAKE_MS);
        } catch (Throwable ignored) {
        }
    }

    /** 按需开关 WiFi 锁。重复调用同一个值不会有副作用。 */
    private void setWifi(boolean on) {
        if (on == wifiOn) {
            return;
        }
        wifiOn = on;
        try {
            if (on) {
                if (wifi == null) {
                    WifiManager wm = (WifiManager) getApplicationContext()
                            .getSystemService(WIFI_SERVICE);
                    wifi = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                            "lansplice:xfer");
                    wifi.setReferenceCounted(false);
                }
                wifi.acquire();
            } else if (wifi != null && wifi.isHeld()) {
                wifi.release();
            }
        } catch (Throwable ignored) {
            // WIFI_MODE_FULL_HIGH_PERF 在 API 29 起标了废弃，但各家 ROM 仍认它；
            // 拿不到就算了：顶多是无线慢一点，不影响能不能传。
        }
    }

    // ------------------------------------------------------------ 通知

    private void makeChannel() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            NotificationChannel c = new NotificationChannel(CHANNEL, Lang.t("文件传输"),
                    NotificationManager.IMPORTANCE_LOW);
            c.setShowBadge(false);
            c.enableLights(false);
            c.enableVibration(false);
            nm.createNotificationChannel(c);
        } catch (Throwable ignored) {
        }
    }

    private PendingIntent openIntent() {
        Intent i = new Intent(this, MainActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        return PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification build() {
        Notification.Builder b = (Build.VERSION.SDK_INT >= 26)
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        // 用系统自带的下载图标：省一个 4 KB 的 PNG，也不至于在新系统上认不出来
        b.setSmallIcon(android.R.drawable.stat_sys_download);
        b.setContentTitle(title);
        if (text.length() > 0) {
            b.setContentText(text);
        }
        b.setOngoing(true);
        b.setOnlyAlertOnce(true);
        b.setShowWhen(false);
        b.setPriority(Notification.PRIORITY_LOW);
        b.setContentIntent(openIntent());
        if (pct >= 0 && pct <= 100) {
            b.setProgress(100, pct, false);
        } else {
            b.setProgress(0, 0, true);
        }
        return b.build();
    }

    void refresh() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NID, build());
            }
        } catch (Throwable ignored) {
        }
    }
}
