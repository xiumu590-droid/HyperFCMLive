package io.github.howard20181.hyperos.fcmlive;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 手动触发微信 FCM 注册（MIUIX 风格界面）：
 * 删 token 文件 -> 强停微信 -> 冷启动 -> 轮询 appid.xml 是否出现 |T| 条目。
 * 需要 su（KernelSU / Magisk）。
 */
public class RegisterActivity extends Activity {
    private static final String WX_PKG = "com.tencent.mm";
    private static final String APPID_PATH =
            "/data/data/" + WX_PKG + "/shared_prefs/com.google.android.gms.appid.xml";
    private static final String APPID_PATH_DE =
            "/data/user_de/0/" + WX_PKG + "/shared_prefs/com.google.android.gms.appid.xml";
    private static final String REPO_API =
            "https://api.github.com/repos/xiumu590-droid/HyperFCMLive/releases/latest";
    private static final String REPO_PAGE =
            "https://github.com/xiumu590-droid/HyperFCMLive/releases";
    private static final String GH_PROXY = "https://gh-proxy.com/";

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private TextView status;
    private View statusDot;
    private Switch sw;
    private volatile boolean busy = false;
    private volatile String lastErr = "";

    // MIUIX 主题色板
    private boolean isDark;
    private int bgColor;
    private int cardColor;
    private int textPrimary;
    private int textSecondary;
    private int accentColor;
    private int secondaryBtnBg;
    private int dividerColor;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initThemeColors();
        setupSystemBars();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bgColor);
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));

        // 避开顶部状态栏与底部导航栏
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            v.setPadding(dp(20), dp(24) + top, dp(20), dp(24) + bottom);
            return insets;
        });

        // 1. 顶部 MIUIX 风格大标题区
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setPadding(dp(8), 0, dp(8), dp(20));

        TextView title = new TextView(this);
        title.setText("HyperFCM Live");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 28);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextColor(textPrimary);
        header.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("澎湃系统微信 FCM 推送助手 · v" + getVersionName());
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        subtitle.setTextColor(textSecondary);
        subtitle.setPadding(0, dp(4), 0, 0);
        header.addView(subtitle);

        root.addView(header);

        // 2. 状态卡片
        LinearLayout statusCard = createCard();
        LinearLayout statusHeader = new LinearLayout(this);
        statusHeader.setOrientation(LinearLayout.HORIZONTAL);
        statusHeader.setGravity(Gravity.CENTER_VERTICAL);

        statusDot = new View(this);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dotLp.rightMargin = dp(8);
        statusDot.setLayoutParams(dotLp);
        setDotColor(0xFF8E8E93);
        statusHeader.addView(statusDot);

        TextView statusLabel = new TextView(this);
        statusLabel.setText("当前状态");
        statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusLabel.setTypeface(Typeface.DEFAULT_BOLD);
        statusLabel.setTextColor(textSecondary);
        statusHeader.addView(statusLabel);

        statusCard.addView(statusHeader);

        status = new TextView(this);
        status.setText("就绪，打开下方开关即可开始注册微信 FCM。");
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        status.setTextColor(textPrimary);
        status.setLineSpacing(dp(3), 1.0f);
        status.setPadding(0, dp(10), 0, 0);
        statusCard.addView(status);

        root.addView(statusCard, cardMarginParams(dp(14)));

        // 3. 核心功能卡片（开关）
        LinearLayout actionCard = createCard();

        LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout switchTextCol = new LinearLayout(this);
        switchTextCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textColLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        textColLp.rightMargin = dp(12);
        switchTextCol.setLayoutParams(textColLp);

        TextView swTitle = new TextView(this);
        swTitle.setText("一键注册微信 FCM");
        swTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        swTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        swTitle.setTextColor(textPrimary);
        switchTextCol.addView(swTitle);

        TextView swDesc = new TextView(this);
        swDesc.setText("自动清理旧 token 并重启微信以触发注册");
        swDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        swDesc.setTextColor(textSecondary);
        swDesc.setPadding(0, dp(3), 0, 0);
        switchTextCol.addView(swDesc);

        switchRow.addView(switchTextCol);

        sw = new Switch(this);
        styleSwitch(sw);
        sw.setOnCheckedChangeListener((btn, checked) -> {
            if (checked && !busy) {
                showConfirmDialog();
            }
        });
        switchRow.addView(sw);

        actionCard.addView(switchRow);
        root.addView(actionCard, cardMarginParams(dp(14)));

        // 4. 胶囊操作按钮区
        Button retry = createPillButton("重新检查注册状态", accentColor, Color.WHITE);
        retry.setOnClickListener(v -> exec.execute(this::checkStatus));
        root.addView(retry, cardMarginParams(dp(12)));

        Button checkUpdateBtn = createPillButton("检查更新", secondaryBtnBg, textPrimary);
        checkUpdateBtn.setOnClickListener(v -> checkUpdate());
        root.addView(checkUpdateBtn, cardMarginParams(0));

        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.MATCH_PARENT));
        setContentView(scroll);
    }

    private void initThemeColors() {
        int nightFlags = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        isDark = (nightFlags == Configuration.UI_MODE_NIGHT_YES);
        if (isDark) {
            bgColor = 0xFF000000;
            cardColor = 0xFF1C1C1E;
            textPrimary = 0xFFFFFFFF;
            textSecondary = 0xFF8E8E93;
            accentColor = 0xFF0A84FF;
            secondaryBtnBg = 0xFF2C2C2E;
            dividerColor = 0xFF2C2C2E;
        } else {
            bgColor = 0xFFF7F7F7;
            cardColor = 0xFFFFFFFF;
            textPrimary = 0xFF1A1A1A;
            textSecondary = 0xFF808080;
            accentColor = 0xFF0D84FF;
            secondaryBtnBg = 0xFFEAECEF;
            dividerColor = 0xFFEAEAEA;
        }
    }

    private void setupSystemBars() {
        Window w = getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN;
        if (!isDark) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        }
        w.getDecorView().setSystemUiVisibility(flags);
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor);
        bg.setCornerRadius(dp(20));
        card.setBackground(bg);
        return card;
    }

    private LinearLayout.LayoutParams cardMarginParams(int bottomMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = bottomMargin;
        return lp;
    }

    private Button createPillButton(String text, int bgColor, int fgColor) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setTextColor(fgColor);
        btn.setAllCaps(false);
        btn.setStateListAnimator(null);
        btn.setPadding(dp(20), dp(14), dp(20), dp(14));

        GradientDrawable shape = new GradientDrawable();
        shape.setColor(bgColor);
        shape.setCornerRadius(dp(24));
        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(isDark ? 0x33FFFFFF : 0x22000000), shape, null);
        btn.setBackground(ripple);
        return btn;
    }

    private void styleSwitch(Switch s) {
        ColorStateList trackColors = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{accentColor, isDark ? 0xFF39393D : 0xFFDCDCDC});
        ColorStateList thumbColors = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{Color.WHITE, Color.WHITE});
        s.setTrackTintList(trackColors);
        s.setThumbTintList(thumbColors);
    }

    private void setDotColor(int color) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        statusDot.setBackground(dot);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void showConfirmDialog() {
        new AlertDialog.Builder(this)
                .setTitle("提示")
                .setMessage("此软件在成功注册微信之后，可以不需要开启系统给的自启动功能，"
                        + "只需要把应用信息中的省电策略改成「智能限制后台运行」即可正常收到 FCM 推送。\n\n"
                        + "确认开始注册？（将强停并重启微信，请确保已登录）")
                .setPositiveButton("开始注册", (d, w) -> exec.execute(this::runRegister))
                .setNegativeButton("取消", (d, w) -> sw.setChecked(false))
                .setCancelable(false)
                .show();
    }

    private void runRegister() {
        busy = true;
        runOnUi("步骤 1/4：清理旧 token 文件…", 0xFFFF9F0A);
        String clean = runSuNs("rm -f "
                + APPID_PATH + " "
                + APPID_PATH_DE + " "
                + "/data/data/" + WX_PKG + "/shared_prefs/com.google.firebase.messaging.xml "
                + "/data/data/" + WX_PKG + "/no_backup/com.google.InstanceId.properties "
                + "/data/data/" + WX_PKG + "/no_backup/com.google.android.gms.appid-no-backup "
                + "/data/user_de/0/" + WX_PKG + "/no_backup/com.google.InstanceId.properties "
                + "2>/dev/null; echo CLEANED")[0];
        if (clean == null || !clean.contains("CLEANED")) {
            fail("需要 su 权限（KernelSU/Magisk）。请确认 root 已授予。");
            return;
        }

        runOnUi("步骤 2/4：强停微信…", 0xFFFF9F0A);
        runSuEx("am force-stop " + WX_PKG);
        sleep(1500);

        runOnUi("步骤 3/4：启动微信，请保持登录…", 0xFFFF9F0A);
        runSuEx("am start -n " + WX_PKG + "/.ui.LauncherUI");

        runOnUi("步骤 4/4：等待 FCM 注册（最长 60 秒）…", 0xFFFF9F0A);
        for (int i = 0; i < 60; i++) {
            sleep(1000);
            String token = findToken();
            if (token != null) {
                done("注册成功！\n\n" + token.substring(0, Math.min(64, token.length())) + "…\n\n"
                        + "省电策略改为「智能限制后台运行」即可，无需自启动。");
                return;
            }
            if (i % 5 == 4) runOnUi("步骤 4/4：等待中…" + (i + 1) + "s", 0xFFFF9F0A);
        }
        fail("60 秒内未见 token。请确认：微信已登录、网络可连 Google（mtalk.google.com 直连即可，无需代理）、GMS 正常运行。");
    }

    private String findToken() {
        String[] paths = {APPID_PATH, APPID_PATH_DE,
                "/data/user/0/" + WX_PKG + "/shared_prefs/com.google.android.gms.appid.xml"};
        String out = null;
        String stderr = null;
        for (String p : paths) {
            String[] r = runSuNs("cat '" + p + "'");
            if (r[0] != null && r[0].contains("|T|")) {
                out = r[0];
                break;
            }
            if (stderr == null) stderr = r[1];
        }
        if (out == null) {
            lastErr = (stderr == null ? "读取失败" : stderr.trim());
            return null;
        }
        int i = out.indexOf("|T|");
        int j = out.indexOf("token", i);
        if (j < 0) return "已注册（|T| 条目存在）";
        int s = out.indexOf(":", j) + 1;
        int e = out.indexOf(",", s);
        if (e < 0 || s <= 0) return "已注册（|T| 条目存在）";
        return out.substring(s, e).replace("&quot;", "").replace("\"", "").trim();
    }

    private void checkStatus() {
        runOnUi("检查中…", 0xFFFF9F0A);
        String t = findToken();
        if (t == null) {
            runOnUi("未检测到 token。诊断：" + lastErr, 0xFFFF3B30);
        } else {
            runOnUi("当前已注册：" + t.substring(0, Math.min(64, t.length())) + "…", 0xFF34C759);
        }
    }

    private String getVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private static boolean isNewer(String remote, String local) {
        String[] r = remote.replaceAll("[^0-9.]", "").split("\\.");
        String[] l = local.replaceAll("[^0-9.]", "").split("\\.");
        int n = Math.max(r.length, l.length);
        for (int i = 0; i < n; i++) {
            int rv = i < r.length && !r[i].isEmpty() ? Integer.parseInt(r[i]) : 0;
            int lv = i < l.length && !l[i].isEmpty() ? Integer.parseInt(l[i]) : 0;
            if (rv != lv) return rv > lv;
        }
        return false;
    }

    private void checkUpdate() {
        runOnUi("检查更新中…", 0xFFFF9F0A);
        exec.execute(() -> {
            String[] urls = {
                    REPO_API,
                    GH_PROXY + REPO_API,
                    GH_PROXY + "api.github.com/repos/xiumu590-droid/HyperFCMLive/releases/latest"
            };
            String bodyText = null;
            String errStr = null;
            for (String u : urls) {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "HyperFCMLive");
                    int code = c.getResponseCode();
                    if (code != 200) {
                        errStr = "HTTP " + code;
                        continue;
                    }
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    bodyText = sb.toString();
                    break;
                } catch (Exception e) {
                    errStr = e.getClass().getSimpleName();
                }
            }
            if (bodyText == null) {
                runOnUi("检查更新失败：网络不可用（" + errStr + "）", 0xFFFF3B30);
                return;
            }
            try {
                org.json.JSONObject json = new org.json.JSONObject(bodyText);
                String tag = json.optString("tag_name", "");
                String name = json.optString("name", tag);
                String body = json.optString("body", "");
                String htmlUrl = json.optString("html_url", REPO_PAGE);
                String local = getVersionName();
                String downloadUrl = GH_PROXY + htmlUrl;
                if (isNewer(tag, local)) {
                    runOnUi("发现新版本 " + tag, accentColor);
                    main.post(() -> new AlertDialog.Builder(this)
                            .setTitle("发现新版本：" + tag)
                            .setMessage((name.isEmpty() ? "" : name + "\n\n")
                                    + (body.length() > 600 ? body.substring(0, 600) + "…" : body)
                                    + "\n\n当前版本：v" + local)
                            .setPositiveButton("前往下载", (d, w) -> {
                                try {
                                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)));
                                } catch (Exception ignored) { }
                            })
                            .setNegativeButton("稍后", null)
                            .show());
                } else {
                    runOnUi("已是最新版本（v" + local + "）", 0xFF34C759);
                    main.post(() -> new AlertDialog.Builder(this)
                            .setTitle("检查更新")
                            .setMessage("当前 v" + local + " 已是最新版本。")
                            .setPositiveButton("好", null).show());
                }
            } catch (Exception e) {
                runOnUi("检查更新失败：数据解析错误（" + e.getClass().getSimpleName() + "）", 0xFFFF3B30);
            }
        });
    }

    private String[] runSuNs(String cmd) {
        String q = cmd.replace("'", "'\\''");
        return runSuEx("nsenter -t 1 -m -- sh -c '" + q + "'");
    }

    private String[] runSuEx(String cmd) {
        String[] ret = new String[]{"", "", "?"};
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            BufferedReader re = new BufferedReader(new InputStreamReader(p.getErrorStream()));
            StringBuilder se = new StringBuilder();
            while ((line = re.readLine()) != null) se.append(line).append('\n');
            p.waitFor();
            ret[0] = sb.toString();
            ret[1] = se.toString();
            ret[2] = String.valueOf(p.exitValue());
        } catch (Exception e) {
            ret[1] = e.toString();
        }
        return ret;
    }

    private void runOnUi(String msg, int dotColor) {
        main.post(() -> {
            status.setText(msg);
            setDotColor(dotColor);
        });
    }

    private void done(String msg) {
        busy = false;
        main.post(() -> {
            status.setText(msg);
            setDotColor(0xFF34C759);
            sw.setChecked(false);
            new AlertDialog.Builder(this).setTitle("注册结果").setMessage(msg)
                    .setPositiveButton("好", null).show();
        });
    }

    private void fail(String msg) {
        busy = false;
        main.post(() -> {
            status.setText("失败：" + msg);
            setDotColor(0xFFFF3B30);
            sw.setChecked(false);
            new AlertDialog.Builder(this).setTitle("注册失败").setMessage(msg)
                    .setPositiveButton("好", null).show();
        });
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy && status.getText().toString().isEmpty()) {
            status.setText("就绪，打开下方开关即可开始注册微信 FCM。");
        }
    }
}
