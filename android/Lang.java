package com.lanlan.lansplice;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.HashMap;
import java.util.Map;

/**
 * 手机端双语：中文 / English。
 *
 * 电脑端有中英切换，手机端以前只有中文，外面的人装上就是满屏汉字。
 * 做法尽量土但不容易错：界面上仍然写中文原文，外面套一层 Lang.t("中文")，
 * 英文模式下去查表；查不到就把中文原样返回——漏翻一条只会露出中文，不会变成空白。
 *
 * 语言存在 SharedPreferences 的 lang：auto / zh / en（auto 跟系统）。
 */
public final class Lang {

    public static final String[] MODES = {"auto", "zh", "en"};

    private static String mode = "auto";
    private static boolean zh = true;

    private Lang() {
    }

    /** 每次建界面（含换语言后重建）都要先调一次。 */
    public static void init(Context c) {
        SharedPreferences sp = c.getSharedPreferences("lansplice", Context.MODE_PRIVATE);
        mode = sp.getString("lang", "auto");
        if ("zh".equals(mode)) {
            zh = true;
        } else if ("en".equals(mode)) {
            zh = false;
        } else {
            zh = systemIsChinese(c);
        }
    }

    /**
     * 系统语言是不是中文。
     *
     * 用 Configuration 的 LocaleList 而不是 Locale.getDefault()：后者跟着进程走，
     * 用户在系统里改语言后不一定立刻更新，重启前会一直用旧值。
     */
    private static boolean systemIsChinese(Context c) {
        try {
            Configuration cf = c.getResources().getConfiguration();
            if (cf.getLocales() != null && !cf.getLocales().isEmpty()) {
                String l = cf.getLocales().get(0).getLanguage();
                return l != null && l.toLowerCase().startsWith("zh");
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    public static boolean isZh() {
        return zh;
    }

    public static String mode() {
        return mode;
    }

    /** 切换：跟随系统 → 中文 → English → 跟随系统。 */
    public static String nextMode(String cur) {
        if ("auto".equals(cur)) {
            return "zh";
        }
        if ("zh".equals(cur)) {
            return "en";
        }
        return "auto";
    }

    /** 当前语言的名字，给设置项显示。中文界面里写中文，英文界面里写英文。 */
    public static String modeLabel() {
        if ("zh".equals(mode)) {
            return t("中文");
        }
        if ("en".equals(mode)) {
            return "English";
        }
        return t("跟随系统");
    }

    /** 取当前语言下的文本。没配英文就返回中文原文。 */
    public static String t(String s) {
        if (s == null || zh) {
            return s;
        }
        String en = EN.get(s);
        return en == null ? s : en;
    }

    private static final Map<String, String> EN = new HashMap<String, String>(200);

    static {
        // ---- 常规界面
        EN.put("深色", "Dark");
        EN.put("浅色", "Light");
        EN.put("跟随系统", "System default");
        EN.put("语言", "Language");
        EN.put("中文", "Chinese");
        EN.put("手机 ↔ 电脑 · 同一个路由器 · 不经过任何服务器",
                "Phone ↔ PC · same router · no server in between");
        EN.put("打开电脑上的文件（", "Open files from your PC (");
        EN.put("电脑上点了「发到手机」的文件，都在这一页。",
                "Anything you sent with \"Send to phone\" on the PC shows up here.");
        EN.put("配对码", "Pairing code");
        EN.put("在电脑软件主界面点「本机配对码」抄过来，只需一次。",
                "On the PC app, tap \"My pairing code\" and copy it here. Only once.");
        EN.put("搜索局域网电脑", "Search for PCs on this network");
        EN.put("或手动填电脑地址", "Or type the PC address");
        EN.put("连接这台电脑", "Connect to this PC");
        EN.put("先填电脑地址", "Enter the PC address first");
        EN.put("电脑发来的文件存到哪", "Where files from the PC are saved");
        EN.put("深浅色", "Theme");
        EN.put("别让系统杀掉传输", "Keep the system from killing transfers");
        EN.put("检查更新（当前 ", "Check for updates (current ");
        EN.put("通道是加密的：X25519 握手 + AES-256-GCM 分帧，配对码对不上连不上。",
                "The channel is encrypted: X25519 handshake + AES-256-GCM framing. "
                        + "A wrong pairing code cannot connect.");
        EN.put("（手机端）\n", " (phone)\n");
        EN.put("（手机端）\n\n", " (phone)\n\n");
        EN.put("© 2026 永远的兰兰 · MIT 许可", "© 2026 Lanlan Eternal · MIT License");
        EN.put("项目主页（GitHub）　›", "Project page (GitHub)  ›");
        EN.put("关于与免责声明　›", "About & disclaimer  ›");
        EN.put("（点这里切换）", " (tap to switch)");
        EN.put("（点这里改）", " (tap to change)");
        EN.put("）", ")");
        EN.put("）。\n\n", ").\n\n");

        // ---- 连接失败
        EN.put("连不上这台电脑", "Can't reach this PC");
        EN.put("地址 ", "Address ");
        EN.put("\n\n常见的三个原因：\n", "\n\nThree usual causes:\n");
        EN.put("· 手机和电脑不在同一个路由器 / 同网段\n",
                "· Phone and PC are on different routers / subnets\n");
        EN.put("· 电脑上的 LanSplice 已经退出\n", "· LanSplice on the PC has quit\n");
        EN.put("· 路由器开了「AP 隔离」，设备之间互相看不见",
                "· The router has \"AP isolation\" on, so devices can't see each other");
        EN.put("配对码对不上", "Pairing code mismatch");
        EN.put("配对码不对", "Wrong pairing code");
        EN.put("电脑拒绝了这次访问（HTTP ", "The PC refused this request (HTTP ");
        EN.put("电脑上的配对码可能刚被重置过。回到上一页，",
                "The code on the PC may have just been reset. Go back,");
        EN.put("点电脑主界面的「本机配对码」重新抄一次。",
                "tap \"My pairing code\" on the PC and copy it again.");
        EN.put("先在上面填 16 位配对码（电脑主界面上「本机配对码」）",
                "Enter the 16-character code above (\"My pairing code\" on the PC)");

        // ---- 文件与目录
        EN.put("选择文件", "Choose files");
        EN.put("打不开文件选择器：", "Can't open the file picker: ");
        EN.put("重新选一个目录", "Choose another folder");
        EN.put("恢复系统「下载」目录", "Use the system Downloads folder");
        EN.put("以后存到系统「下载」目录", "Saved to system Downloads from now on");
        EN.put("取消", "Cancel");
        EN.put("这台手机没有目录选择器", "This phone has no folder picker");
        EN.put("系统「下载」目录（点这里改）", "System Downloads (tap to change)");
        EN.put("已选目录（点这里改）", "Chosen folder (tap to change)");
        EN.put("这个目录写不进去", "Can't write to this folder");
        EN.put("打不开目标文件", "Can't open the destination file");
        EN.put("读不到这个文件", "Can't read this file");
        EN.put("已存到「", "Saved to \"");
        EN.put("以后电脑发来的文件存到「", "New files from the PC will go to \"");

        // ---- 省电
        EN.put("已解除限制，锁屏也传", "Unrestricted — survives the lock screen");
        EN.put("受系统省电限制", "Limited by battery saver");
        EN.put("已经不受限制了，锁屏传输不会被系统掐断",
                "Already unrestricted; locked-screen transfers won't be cut off");
        EN.put("这台手机没有这个设置页：去「设置 → 电池 → 应用」，把 LanSplice 设为不限制",
                "This phone has no such page: go to Settings → Battery → Apps and set "
                        + "LanSplice to unrestricted");

        // ---- 关于
        EN.put("关于 LanSplice", "About LanSplice");
        EN.put("检查更新", "Check for updates");
        EN.put("MIT 全文", "Full MIT text");
        EN.put("MIT 许可", "MIT License");
        EN.put("关闭", "Close");
        EN.put("同一个路由器下，手机和电脑直接传，不经过任何服务器。\n\n",
                "Phone and PC transfer directly on the same router. "
                        + "Nothing passes through a server.\n\n");
        EN.put("作者　永远的兰兰\n", "Author   Lanlan Eternal\n");
        EN.put("版权　© 2026 永远的兰兰（MIT）\n", "Copyright  © 2026 Lanlan Eternal (MIT)\n");
        EN.put("版本　", "Version  ");
        EN.put("免责声明\n", "Disclaimer\n");
        EN.put("本软件按「现状」提供，不附带任何明示或暗示的担保，包括但不限于对",
                "This software is provided \"as is\", without warranty of any kind, express "
                        + "or implied, including but not limited to");
        EN.put("适销性、特定用途适用性和不侵权的担保。\n",
                "merchantability, fitness for a particular purpose and non-infringement.\n");
        EN.put("请只在你拥有或已获授权的设备与网络上使用。传什么、传给谁由你决定，",
                "Use it only on devices and networks you own or are allowed to use. "
                        + "What you send, and to whom, is your call;");
        EN.put("由此产生的后果由使用者自行承担；作者不承担因使用本软件造成的",
                "you bear the consequences. The author is not liable for any data loss, "
                        + "failed transfer or other damage");
        EN.put("数据丢失、传输失败或其他任何损失。\n", "caused by using this software.\n");
        EN.put("使用时请遵守所在地法律法规，不要传输你无权传输的内容。",
                "Follow the laws where you are, and don't send what you have no right to send.");
        EN.put("Copyright (c) 2026 永远的兰兰 (Lanlan Eternal)\n\n",
                "Copyright (c) 2026 Lanlan Eternal\n\n");

        // ---- 检查更新
        EN.put("正在检查…", "Checking…");
        EN.put("检查超时了。可以点「项目主页」自己看一眼",
                "The check timed out. Tap \"Project page\" to look yourself");
        EN.put("仓库里没找到手机安装包，可以点「项目主页」看看",
                "No APK in the repo. Tap \"Project page\" to have a look");
        EN.put("连不上 GitHub（", "Can't reach GitHub (");
        EN.put("），可以点「项目主页」看看", "). Tap \"Project page\" to have a look");
        EN.put("发现新版本 ", "New version ");
        EN.put("你现在装的是 ", "You have ");
        EN.put("。\n新包 ", ".\nThe new build ");
        EN.put("\n\n点「下载」直接开始，走国内中转，比直连 GitHub 快得多。",
                "\n\nTap Download to start. It goes through a China-friendly mirror, "
                        + "much faster than GitHub directly.");
        EN.put("下完点通知栏安装，配对码和设置都会保留。",
                "Install from the notification when done. Your pairing code and settings "
                        + "are kept.");
        EN.put("下载", "Download");
        EN.put("以后", "Later");
        EN.put("已是最新版本 ", "Up to date — ");
        EN.put("正在下载，完成后点通知安装",
                "Downloading. Tap the notification to install when done");
        EN.put("已开始下载，完成后点通知安装",
                "Download started. Tap the notification to install when done");
        EN.put("交给浏览器下载", "Handing over to the browser");
        EN.put("正在下载：", "Downloading: ");
        EN.put("正在下载", "Downloading");
        EN.put("正在下载 ", "Downloading ");
        EN.put("开始下载：", "Starting download: ");
        EN.put("下载失败：", "Download failed: ");
        EN.put("未知原因", "Unknown reason");
        EN.put("系统下载器不可用", "System downloader unavailable");
        EN.put("来自电脑 · LanSplice", "From your PC · LanSplice");
        EN.put("电脑端返回 ", "The PC returned ");

        // ---- 搜索设备
        EN.put("正在搜索…", "Searching…");
        EN.put("电脑", "PC");
        EN.put("搜索失败：", "Search failed: ");
        EN.put("\n可以直接在下面填电脑地址。", "\nYou can type the PC address below.");
        EN.put("没搜到。检查两点：手机和电脑连的是同一个路由器；",
                "Nothing found. Check two things: phone and PC are on the same router;");
        EN.put("电脑上 LanSplice 是开着的（新版会自动开启手机接入）。",
                "LanSplice is running on the PC (newer builds enable phone access "
                        + "automatically).");
        EN.put("\n如果路由器开了「AP 隔离」，广播收不到，请在下面直接填电脑地址。",
                "\nIf the router has \"AP isolation\" on, broadcasts are dropped — "
                        + "type the PC address below.");
        EN.put("找到 ", "Found ");
        EN.put(" 台，点一下连接：", " device(s). Tap one to connect:");
        EN.put("这台电脑版本较旧，没开手机接入，先在电脑上点「工具 → 手机传文件」",
                "This PC runs an older build without phone access. On the PC, tap "
                        + "Tools → Send to phone");

        // ---- 发送
        EN.put("正在发送到电脑", "Sending to your PC");
        EN.put("正在发送上次选的文件…", "Sending the files you picked last time…");
        EN.put("正在发送 ", "Sending ");
        EN.put("正在发送：", "Sending: ");
        EN.put("准备发送 ", "Preparing ");
        EN.put(" 个文件…", " file(s)…");
        EN.put("收到 ", "Got ");
        EN.put(" 个文件，先连接电脑，接上就自动发送。",
                " file(s). Connect to the PC first — they'll send as soon as it's up.");
        EN.put(" 个文件", " file(s)");
        EN.put("发送完成 ", "Done ");
        EN.put("，有一个失败：", ", one failed: ");
        EN.put("已发送 ", "Sent ");
        EN.put(" 个文件到电脑", " file(s) to your PC");
        EN.put("这个分享只带了文字，请在网页里发送",
                "This share is text only. Send it from the web page instead");

        // ---- 出错
        EN.put("上次启动出错了：\n\n", "Last launch failed:\n\n");
        EN.put("启动失败：\n\n", "Startup failed:\n\n");
        EN.put("这台设备没有可用的浏览器，地址：", "No browser on this device. URL: ");
        EN.put("\n\n—— 点这里返回，重新填地址或配对码",
                "\n\n— tap here to go back and re-enter the address or code");

        // ---- 保活通知
        EN.put("正在传输", "Transferring");
        EN.put("文件传输", "File transfer");
    }
}
