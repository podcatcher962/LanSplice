package com.lanlan.lansplice;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ContentResolver;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;


/**
 * LanSplice 安卓客户端。
 *
 * 只做三件事：
 *   1. 找到局域网里的电脑（UDP 广播，和桌面端同一个 DISCOVERY_PORT）；
 *   2. 用配对码算出网页令牌，把电脑端那个手机页面装进 WebView；
 *   3. 接住系统分享菜单送来的文件，直接 POST 到电脑的 /up 接口。
 *
 * 为什么第 3 条要原生做：安卓分享菜单给出的是 content:// URI，
 * WebView 里的网页拿不到它；而且分享场景下用户不希望再点开网页选一次文件。
 *
 * 为什么要自己算令牌：网页令牌由配对码派生（HMAC-SHA256），
 * 所以只要用户抄一次配对码，之后任何时候都能连，不必再扫码。
 * 令牌不参与 47820 那条加密通道的握手，泄漏也打不开文件传输。
 */
public class MainActivity extends Activity {

    // ---------------------------------------------------------------- 常量

    static final int DISCOVERY_PORT = 47821;
    static final int DEFAULT_WEB_PORT = 47822;   // 与 link2pc_web.WEB_PORT 一致
    static final String PROBE = "L2P-DISCOVER1";
    static final String OFFER = "L2P-OFFER";

    // 颜色不是常量了：跟随浅色/深色两套，在建界面之前由 loadPalette() 定下来
    int C_BG, C_CARD, C_TEXT, C_SUB, C_LINE, C_PURPLE, C_GRAY, C_GREEN, C_RED;
    int C_FIELD, C_DIV;
    // 可点行（按键）用：填色、无边线、带箭头。输入框是白底 + 边线，两者不能再共用底色
    int C_ROW, C_ROW_ON;

    static final String[] THEMES = {"auto", "light", "dark"};

    private boolean isDark() {
        String t = sp.getString("theme", "auto");
        if ("dark".equals(t)) {
            return true;
        }
        if ("light".equals(t)) {
            return false;
        }
        int mode = getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private void loadPalette() {
        if (isDark()) {
            C_BG = 0xFF14191C;
            C_CARD = 0xFF1D2529;
            C_TEXT = 0xFFE6ECEF;
            C_SUB = 0xFF9FB0B8;
            C_LINE = 0xFF33403E;
            C_FIELD = 0xFF243038;
            C_DIV = 0xFF2A343A;
            C_ROW = 0xFF2B353B;
            C_ROW_ON = 0xFF3A474F;
            C_PURPLE = 0xFF8E5CD0;
            C_GRAY = 0xFF4E5F6B;
            C_GREEN = 0xFF4C9E51;
            C_RED = 0xFFB85454;
        } else {
            C_BG = 0xFFECEFF1;
            C_CARD = 0xFFFFFFFF;
            C_TEXT = 0xFF1F2A30;
            C_SUB = 0xFF5F7079;
            C_LINE = 0xFFD5DDE2;
            C_FIELD = 0xFFFFFFFF;
            C_DIV = 0xFFEEF2F4;
            C_ROW = 0xFFE2E8EC;
            C_ROW_ON = 0xFFCFD9DF;
            C_PURPLE = 0xFF6A1B9A;
            C_GRAY = 0xFF607D8B;
            C_GREEN = 0xFF2E7D32;
            C_RED = 0xFFC62828;
        }
    }

    private String themeLabel() {
        String t = sp.getString("theme", "auto");
        if ("dark".equals(t)) {
            return Lang.t("深色");
        }
        if ("light".equals(t)) {
            return Lang.t("浅色");
        }
        return Lang.t("跟随系统");
    }

    // ---------------------------------------------------------------- 状态

    WebView web;
    ScrollView pageSetup;
    FrameLayout pageWeb;
    LinearLayout devList;
    View setupInner;
    EditText edCode;
    EditText edHost;
    TextView tvMsg;
    TextView tvTip;
    TextView tvDir;
    TextView tvTheme;
    TextView tvBatt;
    /** settingRow() 里那行文字本身，调用方拿它改值（行外壳是 LinearLayout）。 */
    TextView rowLabel;
    TextView tvOverlay;
    TextView errView;

    /** 已连上的电脑。token 只在点「连接」时算一次。 */
    volatile String token = "";
    volatile String host = "";
    volatile int webPort = DEFAULT_WEB_PORT;
    volatile String pcName = "";

    /** 分享菜单送进来、还没送出去的文件。 */
    final ArrayList<Uri> pending = new ArrayList<Uri>();

    final Handler ui = new Handler(Looper.getMainLooper());
    SharedPreferences sp;

    /** 上次界面用的是不是深色。系统主题一变就靠它判断要不要重建。 */
    boolean wasDark;

    ValueCallback<Uri[]> filePathCallback;
    static final int REQ_FILE = 0x51;
    static final int REQ_DIR = 0x52;
    static final int REQ_NOTIF = 0x53;

    // ---------------------------------------------------------------- 生命周期

    @Override
    protected void onCreate(Bundle b) {
        // 整个启动都包在 try 里：闪退时用户至少能看到原因，而不是白屏一下没了
        try {
            super.onCreate(b);
            Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
                public void uncaughtException(Thread t, Throwable e) {
                    try {
                        saveCrash(e);
                    } catch (Throwable ignored) {
                    }
                    android.os.Process.killProcess(android.os.Process.myPid());
                }
            });
            sp = getSharedPreferences("lansplice", MODE_PRIVATE);
            Lang.init(this);
            loadPalette();
            wasDark = isDark();
            buildUi();
            askNotif();
            String crash = readLastCrash();
            if (crash != null) {
                showText(Lang.t("上次启动出错了：\n\n") + crash, true);
            }
            // 换配色会重建界面，正在看文件页的人不该被丢回配对页
            if (sp.getBoolean("resume_web", false)) {
                sp.edit().putBoolean("resume_web", false).apply();
                String h = sp.getString("host", "");
                if (h.length() > 0 && edCode.getText().toString().trim().length() >= 16) {
                    connectTo(h, DEFAULT_WEB_PORT, "");
                }
            }
            handleIntent(getIntent());
        } catch (Throwable e) {
            showCrashNow(e);
        }
    }

    @Override
    protected void onNewIntent(Intent it) {
        super.onNewIntent(it);
        setIntent(it);
        handleIntent(it);
    }

    /**
     * 系统主题在 App 运行中被切换。
     *
     * 选了「跟随系统」的人，默认期望 App 跟着变；选了浅色/深色的人不该被搅。
     * 这里只比一次「深色与否」，变了才 recreate —— 否则每次细微的配置变化
     * （比如插拔耳机改的 uiMode 位）都会重建界面，正在传的文件会断。
     */
    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        if (!"auto".equals(sp.getString("theme", "auto"))) {
            return;
        }
        if (isDark() != wasDark) {
            recreateKeepingPage();
        }
    }

    /**
     * 状态栏 / 导航栏配色。
     *
     * 只改窗口背景不够：状态栏默认是系统给的黑底白字，深色主题下会跟
     * 页面之间出现一道明显的分界线。这里底部、顶部一起刷成界面底色，
     * 再按深浅切换图标黑/白（API 23 起才有 LIGHT_STATUS_BAR）。
     */
    private void paintSystemBars() {
        try {
            getWindow().setStatusBarColor(C_BG);
        } catch (Throwable ignored) {
        }
        try {
            getWindow().setNavigationBarColor(C_BG);
        } catch (Throwable ignored) {
        }
        try {
            if (Build.VERSION.SDK_INT >= 23) {
                View v = getWindow().getDecorView();
                int f = v.getSystemUiVisibility();
                if (isDark()) {
                    f = f & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                } else {
                    f = f | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                }
                // API 26 起导航栏也能用深色图标
                if (Build.VERSION.SDK_INT >= 26) {
                    if (isDark()) {
                        f = f & ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    } else {
                        f = f | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                }
                v.setSystemUiVisibility(f);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                web.destroy();
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    /**
     * Android 13 起，通知归用户管。
     *
     * 不给也能照常传，只是锁屏后通知栏没有那条进度 —— 而前台服务又必须挂着一条
     * 通知，用户会以为「它没在动」。所以第一次进来问一次；拒绝了就不再纠缠。
     */
    private void askNotif() {
        try {
            if (Build.VERSION.SDK_INT < 33) {
                return;
            }
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED) {
                return;
            }
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 界面

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);

        // ---- 连接页
        pageSetup = new ScrollView(this);
        pageSetup.setBackgroundColor(C_BG);
        pageSetup.setFillViewport(true);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(28), dp(20), dp(28));
        pageSetup.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setupInner = col;

        TextView h1 = new TextView(this);
        h1.setText("LanSplice");
        h1.setTextColor(C_TEXT);
        h1.setTextSize(28);
        h1.setTypeface(h1.getTypeface(), android.graphics.Typeface.BOLD);
        col.addView(h1);

        TextView sub = new TextView(this);
        sub.setText(Lang.t("手机 ↔ 电脑 · 同一个路由器 · 不经过任何服务器"));
        sub.setTextColor(C_SUB);
        sub.setTextSize(13);
        sub.setPadding(0, dp(4), 0, dp(20));
        col.addView(sub);

        // 已经配过对的人，最常做的是「看电脑发来的文件」。
        // 每次都让他从设备列表里再点一次，纯属浪费；这里给个直达按钮。
        final String lastHost = sp.getString("host", "");
        final String lastCode = sp.getString("code", "");
        if (lastHost.length() > 0 && lastCode.trim().length() >= 16) {
            Button open = bigButton(Lang.t("打开电脑上的文件（") + lastHost + Lang.t("）"), C_GREEN);
            open.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    connectTo(lastHost, DEFAULT_WEB_PORT, "");
                }
            });
            col.addView(open);
            TextView hint = new TextView(this);
            hint.setText(Lang.t("电脑上点了「发到手机」的文件，都在这一页。"));
            hint.setTextColor(C_SUB);
            hint.setTextSize(12);
            hint.setPadding(0, dp(6), 0, dp(4));
            col.addView(hint);
        }

        col.addView(label(Lang.t("配对码")));
        edCode = mkInput("ABCD-EFGH-JKLM-NPQR", sp.getString("code", ""), true);
        col.addView(edCode);

        TextView codeTip = new TextView(this);
        codeTip.setText(Lang.t("在电脑软件主界面点「本机配对码」抄过来，只需一次。"));
        codeTip.setTextColor(C_SUB);
        codeTip.setTextSize(12);
        codeTip.setPadding(0, dp(6), 0, dp(18));
        col.addView(codeTip);

        Button scan = bigButton(Lang.t("搜索局域网电脑"), C_PURPLE);
        scan.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                doDiscover();
            }
        });
        col.addView(scan);

        tvTip = new TextView(this);
        tvTip.setTextColor(C_SUB);
        tvTip.setTextSize(13);
        tvTip.setPadding(0, dp(14), 0, dp(6));
        col.addView(tvTip);

        devList = new LinearLayout(this);
        devList.setOrientation(LinearLayout.VERTICAL);
        col.addView(devList);

        // 手动输入：路由器开了「AP 隔离」时广播收不到，这条是兜底
        col.addView(label(Lang.t("或手动填电脑地址")));
        edHost = mkInput("192.168.0.108", sp.getString("host", ""), false);
        col.addView(edHost);

        Button manual = bigButton(Lang.t("连接这台电脑"), C_GRAY);
        manual.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                String h = edHost.getText().toString().trim();
                if (h.length() == 0) {
                    toast(Lang.t("先填电脑地址"));
                    return;
                }
                connectTo(h, DEFAULT_WEB_PORT, "");
            }
        });
        col.addView(manual);

        tvMsg = new TextView(this);
        tvMsg.setTextColor(C_SUB);
        tvMsg.setTextSize(13);
        tvMsg.setPadding(0, dp(16), 0, 0);
        col.addView(tvMsg);

        // ---- 设置：接收目录 / 深浅色
        col.addView(label(Lang.t("电脑发来的文件存到哪")));
        LinearLayout rowDir = settingRow("");
        tvDir = rowLabel;
        rowDir.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                pickRecvDir();
            }
        });
        col.addView(rowDir);

        col.addView(label(Lang.t("深浅色")));
        LinearLayout rowTheme = settingRow("");
        tvTheme = rowLabel;
        rowTheme.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                cycleTheme();
            }
        });
        col.addView(rowTheme);

        col.addView(label(Lang.t("语言")));
        LinearLayout rowLang = settingRow(Lang.modeLabel() + Lang.t("（点这里切换）"));
        rowLang.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                cycleLang();
            }
        });
        col.addView(rowLang);

        // 国产 ROM 的省电策略会直接掐掉后台线程，前台服务也未必保得住。
        // 系统留了个「不受限制」的开关，只是藏得很深，这里给个直达入口。
        col.addView(label(Lang.t("别让系统杀掉传输")));
        LinearLayout rowBatt = settingRow("");
        tvBatt = rowLabel;
        rowBatt.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                askBattery();
            }
        });
        col.addView(rowBatt);

        // 检查更新放在设置区，跟其它设置项一个样子：用户直接看得见、不用点进「关于」找
        LinearLayout rowUpd = settingRow(Lang.t("检查更新（当前 ") + versionName() + Lang.t("）"));
        rowUpd.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                checkUpdate();
            }
        });
        col.addView(rowUpd);

        TextView sec = new TextView(this);
        sec.setText(Lang.t("通道是加密的：X25519 握手 + AES-256-GCM 分帧，配对码对不上连不上。"));
        sec.setTextColor(C_SUB);
        sec.setTextSize(12);
        sec.setPadding(0, dp(18), 0, 0);
        col.addView(sec);

        // ---- 页脚：版本 / 署名 / 仓库 / 关于
        // 以前这里只有一行版本号，用户找不到作者、许可、仓库入口，也不知道
        // 出了问题该找谁。这四样摆出来，后面「关于」里再放免责声明全文。
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(0, dp(30), 0, dp(12));
        col.addView(footer);

        TextView tvVer = new TextView(this);
        tvVer.setText("LanSplice " + versionName() + Lang.t("（手机端）\n")
                + Lang.t("© 2026 永远的兰兰 · MIT 许可"));
        tvVer.setTextColor(C_SUB);
        tvVer.setTextSize(12);
        tvVer.setLineSpacing(dp(3), 1f);
        footer.addView(tvVer);

        TextView tvWeb = new TextView(this);
        tvWeb.setText(Lang.t("项目主页（GitHub）　›"));
        tvWeb.setTextColor(C_PURPLE);
        tvWeb.setTextSize(12);
        tvWeb.setPadding(0, dp(10), 0, 0);
        tvWeb.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                openUrl(REPO_URL);
            }
        });
        footer.addView(tvWeb);

        TextView tvAbout = new TextView(this);
        tvAbout.setText(Lang.t("关于与免责声明　›"));
        tvAbout.setTextColor(C_PURPLE);
        tvAbout.setTextSize(12);
        tvAbout.setPadding(0, dp(10), 0, 0);
        tvAbout.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                showAbout();
            }
        });
        footer.addView(tvAbout);

        // ---- 网页页
        pageWeb = new FrameLayout(this);
        pageWeb.setBackgroundColor(C_BG);
        web = new WebView(this);
        web.setBackgroundColor(C_BG);
        WebSettings ws = web.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);      // 网页用 sessionStorage 存令牌
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        if (Build.VERSION.SDK_INT >= 21) {
            ws.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        }
        // 网页里的上传是 JS 自己发 XHR 的，Java 这边看不见开始与结束，
        // 所以给页面一个极小的桥：LS.busy() / LS.idle()。
        // 用普通浏览器打开这个页面时 window.LS 不存在，页面那边必须自己判空。
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void busy(String t) {
                busy(t, -1);
            }

            @JavascriptInterface
            public void busy(String t, long bytes) {
                if (KeepAlive.running()) {
                    KeepAlive.update(t == null ? "" : t, -1);
                } else {
                    KeepAlive.begin(MainActivity.this, Lang.t("正在发送到电脑"),
                            t == null ? "" : t);
                }
                // 页面知道文件多大，顺手告诉服务：小文件不锁 WiFi
                KeepAlive.wantWifi(bytes);
            }

            @JavascriptInterface
            public void idle() {
                KeepAlive.end(MainActivity.this);
            }
        }, "LS");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                // 只在自己连的那台电脑里导航，外链交给系统浏览器。
                // 否则页面里点到任何 http 链接都会把这个 WebView 带走，
                // 用户就再也回不到文件页了。
                return !sameHost(url);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                super.onPageFinished(v, url);
                if (pending.size() > 0) {
                    sendPending();
                }
            }

            // 连不上 / 令牌不对时，别把浏览器的「无法访问此网站」直接甩给用户：
            // 那个页面看不出是网段问题还是配对码问题。这里换成自己的说明。
            @Override
            public void onReceivedError(WebView v, WebResourceRequest req,
                                        WebResourceError er) {
                if (req == null || !req.isForMainFrame()) {
                    return;
                }
                String d = (er == null) ? "" : String.valueOf(er.getDescription());
                showWebError(Lang.t("连不上这台电脑"),
                        Lang.t("地址 ") + host + ":" + webPort + "\n" + d
                                + Lang.t("\n\n常见的三个原因：\n")
                                + Lang.t("· 手机和电脑不在同一个路由器 / 同网段\n")
                                + Lang.t("· 电脑上的 LanSplice 已经退出\n")
                                + Lang.t("· 路由器开了「AP 隔离」，设备之间互相看不见"));
            }

            @Override
            public void onReceivedHttpError(WebView v, WebResourceRequest req,
                                            WebResourceResponse res) {
                if (req == null || !req.isForMainFrame() || res == null) {
                    return;
                }
                int sc = res.getStatusCode();
                if (sc == 401 || sc == 403) {
                    showWebError(Lang.t("配对码对不上"),
                            Lang.t("电脑拒绝了这次访问（HTTP ") + sc + Lang.t("）。\n\n")
                                    + Lang.t("电脑上的配对码可能刚被重置过。回到上一页，")
                                    + Lang.t("点电脑主界面的「本机配对码」重新抄一次。"));
                }
            }
        });
        // WebView 自己不处理下载：不接这个回调，页面上的「下载」点了毫无反应。
        web.setDownloadListener(new DownloadListener() {
            public void onDownloadStart(String url, String ua, String cd,
                                        String mime, long len) {
                startDownload(url, mime);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v,
                                             ValueCallback<Uri[]> cb,
                                             FileChooserParams params) {
                // WebView 不会自己弹选择器，必须接住；无论成败都要回调一次，
                // 否则网页里那个 <input type=file> 会永久卡住。
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = cb;
                try {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    i.setType("*/*");
                    if (params != null && params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    }
                    startActivityForResult(Intent.createChooser(i, Lang.t("选择文件")), REQ_FILE);
                } catch (Exception e) {
                    filePathCallback = null;
                    toast(Lang.t("打不开文件选择器：") + e.getMessage());
                    return false;
                }
                return true;
            }
        });
        pageWeb.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 连不上时的说明页，盖在 WebView 上
        errView = new TextView(this);
        errView.setTextColor(C_TEXT);
        errView.setTextSize(15);
        errView.setBackgroundColor(C_BG);
        errView.setPadding(dp(24), dp(44), dp(24), dp(24));
        errView.setLineSpacing(dp(4), 1.0f);
        errView.setVisibility(View.GONE);
        errView.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                backToSetup();
            }
        });
        pageWeb.addView(errView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 发送进度盖在网页上：分享进来的文件是原生上传的，网页自己看不到
        tvOverlay = new TextView(this);
        tvOverlay.setTextColor(Color.WHITE);
        tvOverlay.setTextSize(14);
        tvOverlay.setBackgroundColor(0xDD1F2A30);
        tvOverlay.setPadding(dp(16), dp(10), dp(16), dp(10));
        tvOverlay.setVisibility(View.GONE);
        FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        olp.gravity = Gravity.BOTTOM;
        pageWeb.addView(tvOverlay, olp);

        pageWeb.setVisibility(View.GONE);
        root.addView(pageSetup, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(pageWeb, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        refreshSettings();
        paintSystemBars();
    }

    /**
     * 设置区的一行 = 一个按键，不是输入框。
     *
     * 以前这里直接用 inputBg()（白底 + 1dp 边线 + 圆角），和「配对码」「电脑地址」
     * 两个真输入框长得一模一样，用户分不清哪儿能点、哪儿要打字。现在明确分成两套：
     *   · 输入框：白底 + 边线，表示「这里可以打字」
     *   · 按键行：灰底填色、没有边线、右边一个 ›，按下变深，表示「点一下会做点什么」
     * 返回的是外壳（LinearLayout），文字本身放在 rowLabel 里给调用方改值。
     */
    private LinearLayout settingRow(String text) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(rowBg());
        box.setPadding(dp(14), dp(12), dp(12), dp(12));
        box.setMinimumHeight(dp(48));
        box.setClickable(true);
        box.setFocusable(true);

        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(C_TEXT);
        t.setTextSize(15);
        box.addView(t, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextColor(C_SUB);
        arrow.setTextSize(19);
        arrow.setPadding(dp(10), 0, dp(2), 0);
        box.addView(arrow);

        rowLabel = t;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(6);
        box.setLayoutParams(p);
        return box;
    }

    /** 按键行的底：填色、无边线，按下时换深一档。有按下反馈，别人才知道这是按的。 */
    private StateListDrawable rowBg() {
        GradientDrawable on = new GradientDrawable();
        on.setShape(GradientDrawable.RECTANGLE);
        on.setColor(C_ROW_ON);
        on.setCornerRadius(dp(8));

        GradientDrawable off = new GradientDrawable();
        off.setShape(GradientDrawable.RECTANGLE);
        off.setColor(C_ROW);
        off.setCornerRadius(dp(8));

        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, on);
        s.addState(new int[]{}, off);
        return s;
    }

    private void refreshSettings() {
        if (tvDir != null) {
            tvDir.setText(recvDirLabel());
        }
        if (tvTheme != null) {
            tvTheme.setText(themeLabel() + Lang.t("（点这里切换）"));
        }
        if (tvBatt != null) {
            tvBatt.setText(battLabel() + Lang.t("（点这里改）"));
        }
    }

    /** 现在是不是「不受省电限制」。API 23 起才有这个查询，查不到就当没解除。 */
    private String battLabel() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm.isIgnoringBatteryOptimizations(getPackageName())
                    ? Lang.t("已解除限制，锁屏也传") : Lang.t("受系统省电限制");
        } catch (Throwable e) {
            return Lang.t("受系统省电限制");
        }
    }

    /**
     * 解除省电限制。
     *
     * 分两步：先请求「针对本应用」的豁免（部分 ROM 会直接弹确认框），
     * 弹不出来再退到系统的电池优化列表页，让用户自己找。两处都没有，
     * 就给一句话告诉他去哪——总比点了没反应强。
     */
    private void askBattery() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm.isIgnoringBatteryOptimizations(getPackageName())) {
                toast(Lang.t("已经不受限制了，锁屏传输不会被系统掐断"));
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Intent i = new Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        } catch (Throwable ignored) {
        }
        try {
            startActivity(new Intent(
                    android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
        } catch (Throwable e) {
            toast(Lang.t("这台手机没有这个设置页：去「设置 → 电池 → 应用」，把 LanSplice 设为不限制"));
        }
    }

    /** 选接收目录。用 SAF，这样不需要任何存储权限。 */
    private void pickRecvDir() {
        final String cur = sp.getString("recv_tree", "");
        if (cur.length() == 0) {
            openDirPicker();
            return;
        }
        // 已经选过的人，第二个念头往往是「换回默认」——给个能退回去的路，
        // 否则一旦点了目录选择器就再也没法恢复成系统「下载」目录。
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("电脑发来的文件存到哪"))
                .setItems(new String[]{Lang.t("重新选一个目录"), Lang.t("恢复系统「下载」目录")},
                        new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int i) {
                                if (i == 0) {
                                    openDirPicker();
                                } else {
                                    sp.edit().remove("recv_tree").apply();
                                    refreshSettings();
                                    toast(Lang.t("以后存到系统「下载」目录"));
                                }
                            }
                        })
                .setNegativeButton(Lang.t("取消"), null)
                .show();
    }

    private void openDirPicker() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            // 没这几个 flag 就拿不到持久写权限，App 重启后目录会失效
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, REQ_DIR);
        } catch (Exception e) {
            toast(Lang.t("这台手机没有目录选择器"));
        }
    }

    private String recvDirLabel() {
        String t = sp.getString("recv_tree", "");
        if (t.length() == 0) {
            return Lang.t("系统「下载」目录（点这里改）");
        }
        try {
            Uri u = Uri.parse(t);
            Uri doc = DocumentsContract.buildDocumentUriUsingTree(
                    u, DocumentsContract.getTreeDocumentId(u));
            Cursor c = getContentResolver().query(doc,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (c != null) {
                try {
                    if (c.moveToFirst()) {
                        String n = c.getString(0);
                        if (n != null && n.length() > 0) {
                            return n + Lang.t("（点这里改）");
                        }
                    }
                } finally {
                    c.close();
                }
            }
        } catch (Exception ignored) {
        }
        return Lang.t("已选目录（点这里改）");
    }

    /** 跟随系统 -> 浅色 -> 深色 -> 跟随系统。改完重建界面最省事，配色处处生效。 */
    private void cycleTheme() {
        String t = sp.getString("theme", "auto");
        String next = "auto".equals(t) ? "light" : ("light".equals(t) ? "dark" : "auto");
        sp.edit().putString("theme", next).apply();
        recreateKeepingPage();
    }

    /**
     * 切语言：跟随系统 → 中文 → English。
     *
     * 界面上每一条文案都过 Lang.t()，所以换个语言最省事的做法就是整页重建，
     * 不用挨个控件 setText。
     */
    private void cycleLang() {
        String next = Lang.nextMode(sp.getString("lang", "auto"));
        sp.edit().putString("lang", next).apply();
        Lang.init(this);
        recreateKeepingPage();
    }

    /**
     * 重建界面（换配色用）。
     *
     * 重建后 WebView 连同页面一起没了，所以先记一笔「刚才在看文件页」，
     * onCreate 里再自动接回去 —— 否则用户切一下深色，就得重新走一遍连接，
     * 体验上像是被踢出来了。
     */
    private void recreateKeepingPage() {
        boolean onWeb = pageWeb != null && pageWeb.getVisibility() == View.VISIBLE
                && (errView == null || errView.getVisibility() != View.VISIBLE);
        sp.edit().putBoolean("resume_web", onWeb).apply();
        recreate();
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(C_SUB);
        t.setTextSize(12);
        t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(14), 0, dp(2));
        return t;
    }

    /**
     * 输入框。
     *
     * 之前这里踩过一个坑：调用方写 addView(ed, lp(0, dp(6)))，把「上边距」
     * 当成了第二个参数，实际那是**高度**，于是输入框只剩 6dp —— 屏幕上
     * 就是一条白线，用户根本看不出那是个能点的地方，自然也配不上对。
     * 现在统一由本方法给参数，高度 WRAP_CONTENT + 最小 48dp。
     */
    private EditText mkInput(String hint, String value, boolean codeStyle) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setSingleLine(true);
        e.setTextColor(C_TEXT);
        e.setHintTextColor(C_SUB);
        e.setTextSize(codeStyle ? 18 : 16);
        e.setPadding(dp(14), dp(12), dp(14), dp(12));
        e.setBackground(inputBg());
        e.setMinHeight(dp(50));
        // 高亮底框 + 明显的光标，深浅色背景下都能看出这是输入区
        e.setSelectAllOnFocus(false);

        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(6);
        e.setLayoutParams(p);

        if (codeStyle) {
            // 配对码只有 A-Z 与 2-9：强制大写、关掉输入法联想、过滤杂字符，
            // 否则中文输入法会把「配对码」三个字带进框里，长度永远凑不满 16 位。
            e.setTypeface(android.graphics.Typeface.MONOSPACE);
            e.setLetterSpacing(0.06f);
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setFilters(new InputFilter[]{
                    new InputFilter.AllCaps(),
                    new InputFilter() {
                        public CharSequence filter(CharSequence src, int st, int en,
                                                   android.text.Spanned dst, int ds, int de) {
                            StringBuilder sb = new StringBuilder();
                            for (int i = st; i < en; i++) {
                                char c = src.charAt(i);
                                if (Codec.ALPHABET.indexOf(c) >= 0 || c == '-') {
                                    sb.append(c);
                                }
                            }
                            return sb.length() == en - st ? null : sb;
                        }
                    }});
        } else {
            // 地址栏：用 URI 键盘变体，不要自动纠错和首字母大写
            e.setInputType(InputType.TYPE_CLASS_TEXT
                    | InputType.TYPE_TEXT_VARIATION_URI
                    | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        return e;
    }

    /** 白底 + 1dp 边线 + 圆角：浅灰背景上也能一眼看出边界。 */
    private GradientDrawable inputBg() {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(C_CARD);
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), C_LINE);
        return g;
    }

    private Button bigButton(String text, int color) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(16);
        b.setBackgroundColor(color);
        b.setAllCaps(false);
        // 高度只给下限、不写死：英文文案比中文长，写死 50dp 会把折下来的第二行裁掉
        //（"Open files from your PC (192.168.0.110)" 就是这么把主机名吃掉的）
        b.setMinHeight(dp(50));
        b.setPadding(dp(10), dp(12), dp(10), dp(12));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(6);
        b.setLayoutParams(p);
        return b;
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // ---------------------------------------------------------------- 关于

    /** 只在用户点的时候才联网出去，平时不请求任何东西。 */
    static final String REPO_URL = "https://github.com/podcatcher962/LanSplice";

    private void openUrl(String u) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
        } catch (Exception e) {
            // 老人机、精简 ROM 可能没装浏览器。这里不能崩，告诉他地址让他自己抄。
            toast(Lang.t("这台设备没有可用的浏览器，地址：") + u);
        }
    }

    private void showAbout() {
        String body = Lang.t("同一个路由器下，手机和电脑直接传，不经过任何服务器。\n\n")
                + Lang.t("作者　永远的兰兰\n")
                + Lang.t("版权　© 2026 永远的兰兰（MIT）\n")
                + Lang.t("版本　") + versionName() + Lang.t("（手机端）\n\n")
                + Lang.t("免责声明\n")
                + Lang.t("本软件按「现状」提供，不附带任何明示或暗示的担保，包括但不限于对")
                + Lang.t("适销性、特定用途适用性和不侵权的担保。\n")
                + Lang.t("请只在你拥有或已获授权的设备与网络上使用。传什么、传给谁由你决定，")
                + Lang.t("由此产生的后果由使用者自行承担；作者不承担因使用本软件造成的")
                + Lang.t("数据丢失、传输失败或其他任何损失。\n")
                + Lang.t("使用时请遵守所在地法律法规，不要传输你无权传输的内容。");
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        b.setTitle(Lang.t("关于 LanSplice"));
        b.setMessage(body);
        b.setPositiveButton(Lang.t("检查更新"), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                checkUpdate();
            }
        });
        b.setNeutralButton(Lang.t("MIT 全文"), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int w) {
                showMit();
            }
        });
        b.setNegativeButton(Lang.t("关闭"), null);
        b.show();
    }

    /**
     * 查最新版。只有用户点「检查更新」才联网，平时一个请求都不发。
     *
     * 两种失败都要能看明白：
     *   - 连不上 / 超时：告诉他可以点项目主页自己看，不要只丢一句「失败」；
     *   - 解析不出：当成查不到，不误报「有新版本」。
     * 用 8 秒连接超时 + 12 秒总闸：国内解析 api.github.com 偶尔会卡很久，
     * 卡住比报错更难受，所以到了时间就自己收。
     */
    private void checkUpdate() {
        final String cur = versionName();
        toast(Lang.t("正在检查…"));
        final boolean[] fin = {false};
        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() {
            public void run() {
                if (fin[0]) {
                    return;
                }
                fin[0] = true;
                toast(Lang.t("检查超时了。可以点「项目主页」自己看一眼"));
            }
        }, 12000);
        new Thread(new Runnable() {
            public void run() {
                String apkUrl = null;
                String apkVer = null;
                long apkSize = 0;
                String err = null;
                try {
                    URL u = new URL("https://api.github.com/repos/podcatcher962/LanSplice/releases/latest");
                    HttpURLConnection c = (HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "LanSplice-Android");
                    int code = c.getResponseCode();
                    if (code != 200) {
                        throw new IOException("HTTP " + code);
                    }
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) {
                        sb.append(line);
                    }
                    r.close();
                    c.disconnect();
                    // 手机端和电脑端版本号不同步（一个 Release 里可能装着两个号），
                    // 所以只认 APK 资产名里的那个号，不拿 Release 的 tag 去比。
                    JSONArray as = new JSONObject(sb.toString()).optJSONArray("assets");
                    if (as != null) {
                        for (int i = 0; i < as.length(); i++) {
                            JSONObject a = as.getJSONObject(i);
                            String nm = a.optString("name", "");
                            if (!nm.toLowerCase().endsWith(".apk")) {
                                continue;
                            }
                            apkUrl = a.optString("browser_download_url", "");
                            apkSize = a.optLong("size", 0);
                            apkVer = verInName(nm);
                            break;
                        }
                    }
                } catch (Throwable t) {
                    err = t.getClass().getSimpleName();
                }
                final String fu = apkUrl;
                final String fv = apkVer;
                final long fs = apkSize;
                final String fe = err;
                h.post(new Runnable() {
                    public void run() {
                        if (fin[0]) {
                            return;
                        }
                        fin[0] = true;
                        reportUpdate(cur, fv, fu, fs, fe);
                    }
                });
            }
        }, "check-update").start();
    }

    /** 从资产名里取版本号：LanSplice-1.9.2.apk -> 1.9.2 */
    private static String verInName(String nm) {
        if (nm == null) {
            return null;
        }
        Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)+)").matcher(nm);
        return m.find() ? m.group(1) : null;
    }

    /**
     * 国内直连 release-assets 实测只有几十 KB/s，走中转。
     * 这个是 2026-12-02 实测能直接吐文件（200 + Content-Length）的那个；
     * hk.gh-proxy.com 已跳到新域名，cors.isteed.cc 在限流，都别用。
     */
    static final String MIRROR = "https://ghfast.top/";

    private void reportUpdate(final String cur, final String ver, final String url,
                              final long size, final String err) {
        if (ver == null || url == null || url.length() == 0) {
            toast(err == null
                    ? Lang.t("仓库里没找到手机安装包，可以点「项目主页」看看")
                    : Lang.t("连不上 GitHub（") + err + Lang.t("），可以点「项目主页」看看"));
            return;
        }
        if (cmpVer(ver, cur) > 0) {
            String sz = size > 0 ? "（" + (size / 1024) + " KB）" : "";
            new AlertDialog.Builder(this)
                    .setTitle(Lang.t("发现新版本 ") + ver)
                    .setMessage(Lang.t("你现在装的是 ") + cur + Lang.t("。\n新包 ") + sz
                            + Lang.t("\n\n点「下载」直接开始，走国内中转，比直连 GitHub 快得多。")
                            + Lang.t("下完点通知栏安装，配对码和设置都会保留。"))
                    .setPositiveButton(Lang.t("下载"), new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            downloadApk(url, "LanSplice-" + ver + ".apk");
                        }
                    })
                    .setNegativeButton(Lang.t("以后"), null)
                    .show();
        } else {
            toast(Lang.t("已是最新版本 ") + cur);
        }
    }

    /** 交给系统下载器：进度在通知栏、断了它自己续，不占我们的前台服务。 */
    private void downloadApk(String url, String name) {
        try {
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(MIRROR + url));
            r.setTitle("LanSplice " + name.replace(".apk", ""));
            r.setDescription(Lang.t("正在下载，完成后点通知安装"));
            r.setMimeType("application/vnd.android.package-archive");
            r.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(r);
            toast(Lang.t("已开始下载，完成后点通知安装"));
        } catch (Throwable t) {
            // 个别精简 ROM 没有 DownloadManager，退回浏览器，别把人卡死在这
            toast(Lang.t("交给浏览器下载"));
            openUrl(MIRROR + url);
        }
    }

    /** 按点分段比大小：1.10.1 > 1.9.2，不能直接比字符串。 */
    private static int cmpVer(String a, String b) {
        String[] x = a.split("[^0-9]");
        String[] y = b.split("[^0-9]");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int vx = 0, vy = 0;
            try {
                vx = i < x.length && x[i].length() > 0 ? Integer.parseInt(x[i]) : 0;
            } catch (Exception ignored) {
            }
            try {
                vy = i < y.length && y[i].length() > 0 ? Integer.parseInt(y[i]) : 0;
            } catch (Exception ignored) {
            }
            if (vx != vy) {
                return vx > vy ? 1 : -1;
            }
        }
        return 0;
    }

    /** 与仓库里的 LICENSE 一字不差，改许可时两边一起改。 */
    private void showMit() {
        String t = "MIT License\n\n"
                + Lang.t("Copyright (c) 2026 永远的兰兰 (Lanlan Eternal)\n\n")
                + "Permission is hereby granted, free of charge, to any person obtaining a copy\n"
                + "of this software and associated documentation files (the \"Software\"), to deal\n"
                + "in the Software without restriction, including without limitation the rights\n"
                + "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell\n"
                + "copies of the Software, and to permit persons to whom the Software is\n"
                + "furnished to do so, subject to the following conditions:\n\n"
                + "The above copyright notice and this permission notice shall be included in all\n"
                + "copies or substantial portions of the Software.\n\n"
                + "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR\n"
                + "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,\n"
                + "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE\n"
                + "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER\n"
                + "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,\n"
                + "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE\n"
                + "SOFTWARE.";
        new AlertDialog.Builder(this)
                .setTitle(Lang.t("MIT 许可"))
                .setMessage(t)
                .setPositiveButton(Lang.t("关闭"), null)
                .show();
    }

    // ---------------------------------------------------------------- 发现

    private void doDiscover() {
        devList.removeAllViews();
        tvTip.setText(Lang.t("正在搜索…"));
        new Thread(new Runnable() {
            public void run() {
                final Map<String, String[]> found = new LinkedHashMap<String, String[]>();
                DatagramSocket sk = null;
                try {
                    sk = new DatagramSocket();
                    sk.setBroadcast(true);
                    sk.setSoTimeout(350);
                    byte[] probe = PROBE.getBytes("UTF-8");
                    DatagramPacket out = new DatagramPacket(probe, probe.length,
                            InetAddress.getByName("255.255.255.255"), DISCOVERY_PORT);
                    for (int i = 0; i < 3; i++) {
                        try {
                            sk.send(out);
                        } catch (Exception ignored) {
                        }
                        try {
                            Thread.sleep(60);
                        } catch (InterruptedException ignored) {
                        }
                    }
                    long end = System.currentTimeMillis() + 1600;
                    byte[] buf = new byte[2048];
                    while (System.currentTimeMillis() < end) {
                        DatagramPacket in = new DatagramPacket(buf, buf.length);
                        try {
                            sk.receive(in);
                        } catch (Exception e) {
                            break;              // 超时：这一轮听完了
                        }
                        String txt = new String(in.getData(), 0, in.getLength(), "UTF-8");
                        if (!txt.startsWith(OFFER)) {
                            continue;
                        }
                        try {
                            JSONObject o = new JSONObject(txt.substring(OFFER.length()));
                            String ip = in.getAddress().getHostAddress();
                            String name = o.optString("name", Lang.t("电脑"));
                            int wp = o.optInt("web", 0);
                            found.put(ip, new String[]{name, ip, String.valueOf(wp)});
                        } catch (Exception ignored) {
                        }
                    }
                } catch (Exception e) {
                    final String m = e.getMessage();
                    ui.post(new Runnable() {
                        public void run() {
                            tvTip.setText(Lang.t("搜索失败：") + m + Lang.t("\n可以直接在下面填电脑地址。"));
                        }
                    });
                    return;
                } finally {
                    if (sk != null) {
                        sk.close();
                    }
                }

                ui.post(new Runnable() {
                    public void run() {
                        showDevices(found);
                    }
                });
            }
        }).start();
    }

    private void showDevices(Map<String, String[]> found) {
        devList.removeAllViews();
        if (found.isEmpty()) {
            tvTip.setText(Lang.t("没搜到。检查两点：手机和电脑连的是同一个路由器；")
                    + Lang.t("电脑上 LanSplice 是开着的（新版会自动开启手机接入）。")
                    + Lang.t("\n如果路由器开了「AP 隔离」，广播收不到，请在下面直接填电脑地址。"));
            return;
        }
        tvTip.setText(Lang.t("找到 ") + found.size() + Lang.t(" 台，点一下连接："));
        for (String[] row : found.values()) {
            final String name = row[0];
            final String ip = row[1];
            final int wp = Integer.parseInt(row[2]);
            Button b = bigButton(name + "  ·  " + ip, C_GRAY);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(46));
            p.topMargin = dp(8);
            b.setLayoutParams(p);
            b.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (wp <= 0) {
                        // 广播里没有网页端口 = 对方是 1.9 之前的版本，没有常驻手机接入
                        toast(Lang.t("这台电脑版本较旧，没开手机接入，先在电脑上点「工具 → 手机传文件」"));
                    }
                    connectTo(ip, wp > 0 ? wp : DEFAULT_WEB_PORT, name);
                }
            });
            devList.addView(b);
        }
    }

    // ---------------------------------------------------------------- 连接

    private void connectTo(String ip, int port, String name) {
        String code = edCode.getText().toString();
        String tk;
        try {
            tk = Codec.tokenFor(code);
        } catch (Exception e) {
            // 绝大多数失败是「还没填配对码」。这时候如果只弹一句「配对码要 16 位」，
            // 用户不知道自己刚才哪一步没做——所以直接把光标送回那个框里。
            String m = e.getMessage() == null ? Lang.t("配对码不对") : e.getMessage();
            toast(code.trim().length() == 0
                    ? Lang.t("先在上面填 16 位配对码（电脑主界面上「本机配对码」）")
                    : m);
            try {
                edCode.requestFocus();
                pageSetup.smoothScrollTo(0, 0);
            } catch (Exception ignored) {
            }
            return;
        }
        host = ip;
        webPort = port;
        token = tk;
        pcName = name == null ? "" : name;
        sp.edit().putString("code", code.trim().toUpperCase())
                .putString("host", ip).apply();

        // 把手机当前的深浅色直接告诉网页：WebView 里的 prefers-color-scheme
        // 在部分机型上跟系统对不上，显式带一个参数最稳，也能让「手动选深色」
        // 立刻反映到网页上。
        String url = "http://" + ip + ":" + port + "/?t=" + tk
                + "&dark=" + (isDark() ? "1" : "0");
        if (errView != null) {
            errView.setVisibility(View.GONE);
        }
        pageSetup.setVisibility(View.GONE);
        pageWeb.setVisibility(View.VISIBLE);
        web.loadUrl(url);
        if (pending.size() > 0) {
            // 页面加载完再发，因为要先让电脑端把网页服务认下这个连接
            tvOverlay.setVisibility(View.VISIBLE);
            tvOverlay.setText(Lang.t("正在发送上次选的文件…"));
        }
    }

    /**
     * 下载电脑发来的文件。
     *
     * 两条路：
     *   · 没选过目录 → 交给系统下载管理器，通知栏有进度、下完点一下就能打开；
     *   · 选过目录   → DownloadManager 写不了 SAF 目录（它只认自己认识的那几个
     *     公共目录），所以自己边收边写进用户指定的位置。
     */
    private void startDownload(String url, String mime) {
        String name = "lansplice-file";
        try {
            String q = Uri.parse(url).getQueryParameter("name");
            if (q != null && q.trim().length() > 0) {
                name = q.trim();
            }
        } catch (Exception ignored) {
        }
        String tree = sp.getString("recv_tree", "");
        if (recvTreeUsable(tree)) {
            downloadToTree(url, mime, name, tree);
            return;
        }
        if (tree.length() > 0) {
            // 目录被删了 / 权限被系统收回了：悄悄退回默认，别让下载失败
            sp.edit().remove("recv_tree").apply();
            refreshSettings();
        }
        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (dm == null) {
            toast(Lang.t("系统下载器不可用"));
            return;
        }
        try {
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle(name);
            r.setDescription(Lang.t("来自电脑 · LanSplice"));
            r.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            if (!TextUtils.isEmpty(mime)) {
                r.setMimeType(mime);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            } else {
                // Android 9 及以下写公共「下载」目录要存储权限。为了不因此多要一个
                // 权限，旧系统落到应用自己的目录；下完点通知照样能打开。
                r.setDestinationInExternalFilesDir(MainActivity.this,
                        Environment.DIRECTORY_DOWNLOADS, name);
            }
            dm.enqueue(r);
            toast(Lang.t("开始下载：") + name);
        } catch (Exception e) {
            toast(Lang.t("下载失败：") + (e.getMessage() == null ? Lang.t("未知原因") : e.getMessage()));
        }
    }

    /** 自己收到用户选的目录里。没有进度条通知，就把进度放在底部那条浮层上。 */
    private void downloadToTree(final String url, final String mime,
                                final String name, final String tree) {
        tvOverlay.setVisibility(View.VISIBLE);
        tvOverlay.setText(Lang.t("正在下载：") + name);
        // 这条是纯 Java 线程在读网络，锁屏后没有前台服务会被挂住
        KeepAlive.begin(this, Lang.t("正在下载"), name);
        new Thread(new Runnable() {
            public void run() {
                Uri doc = null;
                String err = "";
                long got = 0;
                InputStream in = null;
                OutputStream out = null;
                HttpURLConnection c = null;
                try {
                    Uri t = Uri.parse(tree);
                    Uri dir = DocumentsContract.buildDocumentUriUsingTree(
                            t, DocumentsContract.getTreeDocumentId(t));
                    String mt = TextUtils.isEmpty(mime) ? "application/octet-stream" : mime;
                    // 同名再下一次时，系统会自动存成「xxx (1).xxx」而不是覆盖
                    doc = DocumentsContract.createDocument(getContentResolver(), dir, mt, name);
                    if (doc == null) {
                        throw new Exception(Lang.t("这个目录写不进去"));
                    }
                    c = (HttpURLConnection) new URL(url).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(300000);
                    if (c.getResponseCode() != 200) {
                        throw new Exception(Lang.t("电脑端返回 ") + c.getResponseCode());
                    }
                    long total = c.getContentLength();
                    KeepAlive.wantWifi(total > 0 ? total : -1);
                    in = c.getInputStream();
                    out = getContentResolver().openOutputStream(doc);
                    if (out == null) {
                        throw new Exception(Lang.t("打不开目标文件"));
                    }
                    byte[] buf = new byte[64 * 1024];
                    long last = 0;
                    while (true) {
                        int n = in.read(buf);
                        if (n <= 0) {
                            break;
                        }
                        out.write(buf, 0, n);
                        got += n;
                        long now = System.currentTimeMillis();
                        if (now - last > 400) {
                            last = now;
                            final String msg = total > 0
                                    ? Lang.t("正在下载 ") + (got * 100 / total) + "%  "
                                    + sizeText(got) + " / " + sizeText(total)
                                    : Lang.t("正在下载 ") + sizeText(got);
                            ui.post(new Runnable() {
                                public void run() {
                                    tvOverlay.setText(msg);
                                }
                            });
                            // 通知栏跟着一起报进度，锁屏也能看到还剩多少
                            KeepAlive.update(msg, total > 0 ? (int) (got * 100 / total) : -1);
                        }
                    }
                    out.flush();
                } catch (Exception e) {
                    err = e.getMessage() == null ? Lang.t("未知原因") : e.getMessage();
                } finally {
                    closeQuietly(in);
                    closeQuietly(out);
                    if (c != null) {
                        c.disconnect();
                    }
                }
                // 半截文件比没有文件更糟：失败就把占位文件删掉
                if (err.length() > 0 && doc != null) {
                    try {
                        DocumentsContract.deleteDocument(getContentResolver(), doc);
                    } catch (Exception ignored) {
                    }
                }
                final String ferr = err;
                final long fgot = got;
                KeepAlive.end(MainActivity.this);
                ui.post(new Runnable() {
                    public void run() {
                        if (ferr.length() > 0) {
                            tvOverlay.setText(Lang.t("下载失败：") + ferr);
                            tvOverlay.postDelayed(new Runnable() {
                                public void run() {
                                    tvOverlay.setVisibility(View.GONE);
                                }
                            }, 6000);
                        } else {
                            tvOverlay.setText(Lang.t("已存到「")
                                    + recvDirLabel().replace(Lang.t("（点这里改）"), "")
                                    + "」：" + name + "  " + sizeText(fgot));
                            tvOverlay.postDelayed(new Runnable() {
                                public void run() {
                                    tvOverlay.setVisibility(View.GONE);
                                }
                            }, 3500);
                        }
                    }
                });
            }
        }).start();
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static String sizeText(long b) {
        if (b < 1024) {
            return b + " B";
        }
        if (b < 1024 * 1024) {
            return String.format("%.0f KB", b / 1024.0);
        }
        if (b < 1024L * 1024 * 1024) {
            return String.format("%.1f MB", b / 1048576.0);
        }
        return String.format("%.2f GB", b / 1073741824.0);
    }

    private boolean sameHost(String url) {
        if (url == null) {
            return true;
        }
        String p = "http://" + host + ":" + webPort;
        return url.startsWith(p) || url.startsWith("about:");
    }

    private void showWebError(String head, String detail) {
        if (errView == null) {
            return;
        }
        errView.setText(head + "\n\n" + detail + Lang.t("\n\n—— 点这里返回，重新填地址或配对码"));
        errView.setVisibility(View.VISIBLE);
        if (tvOverlay != null) {
            tvOverlay.setVisibility(View.GONE);
        }
    }

    private void backToSetup() {
        if (errView != null) {
            errView.setVisibility(View.GONE);
        }
        pageWeb.setVisibility(View.GONE);
        pageSetup.setVisibility(View.VISIBLE);
        try {
            web.stopLoading();
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- 分享进来的文件

    private void handleIntent(Intent it) {
        if (it == null) {
            return;
        }
        String act = it.getAction();
        if (!Intent.ACTION_SEND.equals(act) && !Intent.ACTION_SEND_MULTIPLE.equals(act)) {
            return;
        }
        ArrayList<Uri> list = new ArrayList<Uri>();
        if (Intent.ACTION_SEND.equals(act)) {
            Uri u = (Uri) it.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) {
                list.add(u);
            }
        } else {
            ArrayList<Uri> arr = it.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (arr != null) {
                list.addAll(arr);
            }
        }
        if (list.isEmpty()) {
            // 有些应用只给文字，不给流
            String text = it.getStringExtra(Intent.EXTRA_TEXT);
            if (!TextUtils.isEmpty(text)) {
                toast(Lang.t("这个分享只带了文字，请在网页里发送"));
            }
            return;
        }
        pending.clear();
        pending.addAll(list);

        if (token.length() > 0) {
            // 已经连过：直接进网页页并发出去
            pageSetup.setVisibility(View.GONE);
            pageWeb.setVisibility(View.VISIBLE);
            tvOverlay.setVisibility(View.VISIBLE);
            tvOverlay.setText(Lang.t("准备发送 ") + pending.size() + Lang.t(" 个文件…"));
            if (web.getUrl() == null || !sameHost(web.getUrl())) {
                connectTo(host, webPort, pcName);
            } else {
                sendPending();
            }
        } else {
            // 还没连过：预填上次的配对码，能直接连就直接连，接上后自动发送
            tvTip.setText(Lang.t("收到 ") + pending.size() + Lang.t(" 个文件，先连接电脑，接上就自动发送。"));
            String lastHost = sp.getString("host", "");
            if (lastHost.length() > 0 && edCode.getText().toString().trim().length() >= 16) {
                connectTo(lastHost, DEFAULT_WEB_PORT, "");
            }
        }
    }

    private void sendPending() {
        if (pending.isEmpty() || token.length() == 0 || host.length() == 0) {
            return;
        }
        final ArrayList<Uri> batch = new ArrayList<Uri>(pending);
        pending.clear();
        tvOverlay.setVisibility(View.VISIBLE);
        KeepAlive.begin(this, Lang.t("正在发送到电脑"), batch.size() + Lang.t(" 个文件"));
        new Thread(new Runnable() {
            public void run() {
                int ok = 0;
                String err = "";
                for (int i = 0; i < batch.size(); i++) {
                    final Uri u = batch.get(i);
                    final String nm = displayName(u);
                    final int idx = i;
                    ui.post(new Runnable() {
                        public void run() {
                            tvOverlay.setText(Lang.t("正在发送 ") + (idx + 1) + "/" + batch.size()
                                    + "：" + nm);
                        }
                    });
                    KeepAlive.update(Lang.t("正在发送 ") + (idx + 1) + "/" + batch.size()
                            + "：" + nm, -1);
                    try {
                        upload(u, nm);
                        ok++;
                    } catch (Exception e) {
                        err = nm + "：" + e.getMessage();
                    }
                }
                final int fok = ok;
                final String ferr = err;
                KeepAlive.end(MainActivity.this);
                ui.post(new Runnable() {
                    public void run() {
                        if (ferr.length() > 0) {
                            tvOverlay.setText(Lang.t("发送完成 ") + fok + "/" + batch.size()
                                    + Lang.t("，有一个失败：") + ferr);
                            tvOverlay.postDelayed(new Runnable() {
                                public void run() {
                                    tvOverlay.setVisibility(View.GONE);
                                }
                            }, 6000);
                        } else {
                            tvOverlay.setText(Lang.t("已发送 ") + fok + Lang.t(" 个文件到电脑"));
                            tvOverlay.postDelayed(new Runnable() {
                                public void run() {
                                    tvOverlay.setVisibility(View.GONE);
                                }
                            }, 2500);
                        }
                        try {
                            web.reload();       // 刷新电脑上的文件列表
                        } catch (Exception ignored) {
                        }
                    }
                });
            }
        }).start();
    }

    private void upload(Uri u, String name) throws Exception {
        long size = sizeOf(u);
        File tmp = null;
        InputStream in;
        if (size > 0) {
            in = getContentResolver().openInputStream(u);
        } else {
            // 拿不到长度就没法用固定长度模式，电脑端要求 Content-Length，
            // 所以先落到缓存目录问出大小。只有少数流式 provider 会走到这里。
            tmp = new File(getCacheDir(), "up_" + System.currentTimeMillis());
            FileOutputStream fo = new FileOutputStream(tmp);
            InputStream src = getContentResolver().openInputStream(u);
            copy(src, fo, -1);
            src.close();
            fo.close();
            size = tmp.length();
            in = new FileInputStream(tmp);
        }
        if (in == null) {
            throw new Exception(Lang.t("读不到这个文件"));
        }
        String url = "http://" + host + ":" + webPort + "/up?t=" + token
                + "&name=" + URLEncoder.encode(name, "UTF-8");
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setConnectTimeout(8000);
        c.setReadTimeout(300000);
        c.setFixedLengthStreamingMode(size);
        c.setRequestProperty("Content-Type", "application/octet-stream");
        OutputStream os = progress(c.getOutputStream(), name, size);
        KeepAlive.wantWifi(size);
        copy(in, os, size);
        os.flush();
        os.close();
        in.close();
        if (tmp != null) {
            tmp.delete();
        }
        int code = c.getResponseCode();
        c.disconnect();
        if (code != 200) {
            throw new Exception(Lang.t("电脑端返回 ") + code);
        }
    }

    /**
     * 带进度的输出流。
     *
     * 分享上传是「一个大文件一路 copy 下去」，中间没有任何回调：通知栏会一直停在
     * 「正在发送 1/1」，而保活那边 20 分钟没进度就自己收摊。这里每写一块顺手报
     * 一次，两个问题一起解决。
     */
    private static OutputStream progress(OutputStream os, final String name, final long total) {
        return new java.io.FilterOutputStream(os) {
            long done = 0;
            long last = 0;

            @Override
            public void write(byte[] b, int off, int len) throws java.io.IOException {
                out.write(b, off, len);
                done += len;
                long now = System.currentTimeMillis();
                if (now - last < 800) {
                    return;
                }
                last = now;
                int pc = total > 0 ? (int) (done * 100 / total) : -1;
                KeepAlive.update(Lang.t("正在发送：") + name
                        + (pc >= 0
                        ? "  " + pc + "%  " + sizeText(done) + " / " + sizeText(total)
                        : "  " + sizeText(done)), pc);
            }
        };
    }

    private static void copy(InputStream in, OutputStream out, long limit) throws Exception {
        byte[] buf = new byte[64 * 1024];
        long done = 0;
        while (true) {
            int n = in.read(buf);
            if (n <= 0) {
                break;
            }
            if (limit > 0 && done + n > limit) {
                n = (int) (limit - done);
            }
            out.write(buf, 0, n);
            done += n;
            if (limit > 0 && done >= limit) {
                break;
            }
        }
    }

    private long sizeOf(Uri u) {
        Cursor c = null;
        try {
            c = getContentResolver().query(u, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) {
                    return c.getLong(i);
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        return -1;
    }

    private String displayName(Uri u) {
        Cursor c = null;
        try {
            c = getContentResolver().query(u, null, null, null, null);
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0 && !c.isNull(i)) {
                    String s = c.getString(i);
                    if (!TextUtils.isEmpty(s)) {
                        return s;
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) {
                c.close();
            }
        }
        String p = u.getLastPathSegment();
        return TextUtils.isEmpty(p) ? "file" : p;
    }

    // ---------------------------------------------------------------- 文件选择回传

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DIR) {
            onDirPicked(res, data);
            return;
        }
        if (req != REQ_FILE) {
            return;
        }
        if (filePathCallback == null) {
            return;
        }
        Uri[] out = null;
        if (res == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                out = new Uri[n];
                for (int i = 0; i < n; i++) {
                    out[i] = data.getClipData().getItemAt(i).getUri();
                }
            } else if (data.getData() != null) {
                out = new Uri[]{data.getData()};
            }
        }
        filePathCallback.onReceiveValue(out);
        filePathCallback = null;
    }

    /**
     * 目录选好了。
     *
     * takePersistableUriPermission 是必须的：不加这句，只有本次运行有效，
     * 用户第二天再打开 App，下载就会往一个「无权限」的目录写，报一堆看不懂的错。
     */
    private void onDirPicked(int res, Intent data) {
        if (res != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri u = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(u,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception ignored) {
            // 少数文件管理器不给持久授权，这次仍然能用，只是重启后要重选
        }
        sp.edit().putString("recv_tree", u.toString()).apply();
        refreshSettings();
        String n = recvDirLabel().replace(Lang.t("（点这里改）"), "");
        toast(Lang.t("以后电脑发来的文件存到「") + n + "」");
    }

    /** 选中的目录还在不在、能不能写。不在了就该回退到系统下载目录。 */
    private boolean recvTreeUsable(String tree) {
        if (tree == null || tree.length() == 0) {
            return false;
        }
        try {
            Uri t = Uri.parse(tree);
            Uri dir = DocumentsContract.buildDocumentUriUsingTree(
                    t, DocumentsContract.getTreeDocumentId(t));
            Cursor c = getContentResolver().query(dir,
                    new String[]{DocumentsContract.Document.COLUMN_FLAGS,
                            DocumentsContract.Document.COLUMN_MIME_TYPE},
                    null, null, null);
            if (c == null) {
                return false;
            }
            try {
                if (!c.moveToFirst()) {
                    return false;
                }
                String mt = c.getString(1);
                return DocumentsContract.Document.MIME_TYPE_DIR.equals(mt);
            } finally {
                c.close();
            }
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------------------------------------------------------- 返回键

    @Override
    public void onBackPressed() {
        if (errView != null && errView.getVisibility() == View.VISIBLE) {
            backToSetup();
            return;
        }
        if (pageWeb.getVisibility() == View.VISIBLE) {
            if (web.canGoBack()) {
                web.goBack();
                return;
            }
            pageWeb.setVisibility(View.GONE);
            pageSetup.setVisibility(View.VISIBLE);
            return;
        }
        super.onBackPressed();
    }

    // ---------------------------------------------------------------- 崩溃自留证

    private File crashFile() {
        return new File(getFilesDir(), "last_crash.txt");
    }

    private void saveCrash(Throwable t) {
        try {
            StringWriter sw = new StringWriter();
            t.printStackTrace(new PrintWriter(sw));
            FileOutputStream f = new FileOutputStream(crashFile());
            f.write(sw.toString().getBytes("UTF-8"));
            f.close();
        } catch (Throwable ignored) {
        }
    }

    private String readLastCrash() {
        try {
            File f = crashFile();
            if (!f.isFile()) {
                return null;
            }
            byte[] b = new byte[(int) f.length()];
            FileInputStream in = new FileInputStream(f);
            in.read(b);
            in.close();
            f.delete();
            return new String(b, "UTF-8");
        } catch (Throwable e) {
            return null;
        }
    }

    private void showCrashNow(Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            showText(Lang.t("启动失败：\n\n") + sw.toString(), false);
        } catch (Throwable ignored) {
        }
    }

    private void showText(String msg, final boolean tapToClear) {
        TextView t = new TextView(this);
        t.setText(msg);
        t.setTextColor(C_TEXT);
        t.setTextSize(13);
        t.setBackgroundColor(C_CARD);
        t.setPadding(dp(16), dp(16), dp(16), dp(16));
        if (tapToClear) {
            t.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    if (setupInner != null) {
                        ((LinearLayout) setupInner).removeView(v);
                    }
                }
            });
        }
        if (setupInner instanceof LinearLayout) {
            ((LinearLayout) setupInner).addView(t, 0);
        }
    }
}
