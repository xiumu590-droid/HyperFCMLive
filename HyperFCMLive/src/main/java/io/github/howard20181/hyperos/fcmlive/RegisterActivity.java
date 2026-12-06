package io.github.howard20181.hyperos.fcmlive;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 手动触发微信 FCM 注册：
 * 删 token 文件 -> 强停微信 -> 冷启动 -> 轮询 appid.xml 是否出现 |T| 条目。
 * 需要 su（KernelSU / Magisk）。
 */
public class RegisterActivity extends Activity {
    private static final String WX_PKG = "com.tencent.mm";
    private static final String APPID_PATH =
            "/data/data/" + WX_PKG + "/shared_prefs/com.google.android.gms.appid.xml";
    private static final String APPID_PATH_DE =
            "/data/user_de/0/" + WX_PKG + "/shared_prefs/com.google.android.gms.appid.xml";

    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView status;
    private Switch sw;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 内容整体居中，避开顶部状态栏黑边
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(48, 48, 48, 48);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        root.addView(card, cardLp);

        TextView title = new TextView(this);
        title.setText("微信 FCM 手动注册");
        title.setTextSize(22);
        title.setGravity(Gravity.CENTER);
        card.addView(title);

        status = new TextView(this);
        status.setText("就绪。打开开关开始注册。");
        status.setTextSize(15);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, 32, 0, 32);
        card.addView(status);

        sw = new Switch(this);
        sw.setText("一键注册微信 FCM");
        sw.setTextSize(17);
        sw.setGravity(Gravity.CENTER);
        sw.setOnCheckedChangeListener((btn, checked) -> {
            if (checked && !busy) {
                showConfirmDialog();
            }
        });
        card.addView(sw);

        Button retry = new Button(this);
        retry.setText("重新检查注册状态");
        retry.setOnClickListener(v -> exec.execute(this::checkStatus));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = 32;
        retry.setLayoutParams(lp);
        card.addView(retry);

        Button checkUpdate = new Button(this);
        checkUpdate.setText("检查更新（当前 v" + getVersionName() + "）");
        checkUpdate.setOnClickListener(v -> checkUpdate());
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp2.topMargin = 16;
        checkUpdate.setLayoutParams(lp2);
        card.addView(checkUpdate);

        // 让布局延伸到状态栏后面，并按 insets 内缩，避免被顶部黑边挡住
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            int bottom = insets.getSystemWindowInsetBottom();
            v.setPadding(48, 48 + top, 48, 48 + bottom);
            return insets;
        });

        FrameLayout frame = new FrameLayout(this);
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(frame);
    }

    private void showConfirmDialog() {
        new AlertDialog.Builder(this)
                .setTitle("提示")
                .setMessage("此软件在成功注册微信之后，可以不需要开启系统给的自启动功能，"
                        + "只需要把应用信息中的省电策略改成「智能限制后台运行」即可正常收到 FCM 推送。\n\n"
                        + "确认开始注册？（将退出状态并重启微信，请确保已登录）")
                .setPositiveButton("开始注册", (d, w) -> exec.execute(this::runRegister))
                .setNegativeButton("取消", (d, w) -> sw.setChecked(false))
                .setCancelable(false)
                .show();
    }

    private void runRegister() {
        busy = true;
        runOnUi("步骤 1/4：清理旧 token 文件…");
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

        runOnUi("步骤 2/4：强停微信…");
        runSuEx("am force-stop " + WX_PKG);
        sleep(1500);

        runOnUi("步骤 3/4：启动微信，请保持登录…");
        runSuEx("am start -n " + WX_PKG + "/.ui.LauncherUI");

        runOnUi("步骤 4/4：等待 FCM 注册（最长 60 秒）…");
        for (int i = 0; i < 60; i++) {
            sleep(1000);
            String token = findToken();
            if (token != null) {
                done("注册成功！\n\n" + token.substring(0, Math.min(64, token.length())) + "…\n\n"
                        + "省电策略改为「智能限制后台运行」即可，无需自启动。");
                return;
            }
            if (i % 5 == 4) runOnUi("步骤 4/4：等待中…" + (i + 1) + "s");
        }
        fail("60 秒内未见 token。请确认：微信已登录、网络可连 Google（mtalk.google.com 直连即可，无需代理）、GMS 正常运行。");
    }

    /** 查 appid.xml 是否含 |T| 条目，返回 token 前缀。 */
    private String findToken() {
        String[] paths = {APPID_PATH, APPID_PATH_DE,
                "/data/user/0/" + WX_PKG + "/shared_prefs/com.google.android.gms.appid.xml"};
        String out = null;
        String stderr = null;
        for (String p : paths) {
            String[] r = runSuNs("cat '" + p + "'");
            if (r[0] != null && r[0].contains("|T|")) { out = r[0]; break; }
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

    /** 在 init 挂载命名空间执行（App 自身 namespace 看不到其他应用数据）。 */
    private String[] runSuNs(String cmd) {
        String q = cmd.replace("'", "'\\''");
        return runSuEx("nsenter -t 1 -m -- sh -c '" + q + "'");
    }

    private void checkStatus() {
        runOnUi("检查中…");
        String t = findToken();
        runOnUi(t == null ? "未检测到 token。诊断：" + lastErr
                : "当前已注册：" + t.substring(0, Math.min(64, t.length())) + "…");
    }

    private static final String REPO_API =
            "https://api.github.com/repos/xiumu590-droid/HyperFCMLive/releases/latest";
    private static final String REPO_PAGE = "https://github.com/xiumu590-droid/HyperFCMLive/releases";
    private static final String GH_PROXY = "https://gh-proxy.com/";

    private String getVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    /** 比较版本号：远端 > 本地返回 true。 */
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
        runOnUi("检查更新中…");
        exec.execute(() -> {
            // 依次尝试：直连 GitHub API -> gh-proxy 镜像（两种写法）
            String[] urls = {
                    REPO_API,
                    GH_PROXY + REPO_API,
                    GH_PROXY + "api.github.com/repos/xiumu590-droid/HyperFCMLive/releases/latest"
            };
            String bodyText = null;
            String lastErr = null;
            for (String u : urls) {
                try {
                    java.net.HttpURLConnection c =
                            (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "HyperFCMLive");
                    int code = c.getResponseCode();
                    if (code != 200) { lastErr = "HTTP " + code; continue; }
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(
                            new InputStreamReader(c.getInputStream(), "UTF-8"))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                    bodyText = sb.toString();
                    break;
                } catch (Exception e) {
                    lastErr = e.getClass().getSimpleName();
                }
            }
            if (bodyText == null) {
                runOnUi("检查更新失败：网络不可用（" + lastErr + "）");
                return;
            }
            try {
                org.json.JSONObject json = new org.json.JSONObject(bodyText);
                String tag = json.optString("tag_name", "");
                String name = json.optString("name", tag);
                String body = json.optString("body", "");
                String htmlUrl = json.optString("html_url", REPO_PAGE);
                String local = getVersionName();
                // 下载页也走镜像，避免直连打不开
                String downloadUrl = GH_PROXY + htmlUrl;
                if (isNewer(tag, local)) {
                    runOnUi("发现新版本 " + tag);
                    main.post(() -> new AlertDialog.Builder(this)
                            .setTitle("发现新版本：" + tag)
                            .setMessage((name.isEmpty() ? "" : name + "\n\n")
                                    + (body.length() > 600 ? body.substring(0, 600) + "…" : body)
                                    + "\n\n当前版本：v" + local)
                            .setPositiveButton("前往下载", (d, w) -> {
                                try {
                                    startActivity(new android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(downloadUrl)));
                                } catch (Exception ignored) { }
                            })
                            .setNegativeButton("稍后", null)
                            .show());
                } else {
                    runOnUi("已是最新版本（v" + local + "）");
                    main.post(() -> new AlertDialog.Builder(this)
                            .setTitle("检查更新")
                            .setMessage("当前 v" + local + " 已是最新版本。")
                            .setPositiveButton("好", null).show());
                }
            } catch (Exception e) {
                runOnUi("检查更新失败：数据解析错误（" + e.getClass().getSimpleName() + "）");
            }
        });
    }

    private String runSu(String cmd) {
        return runSuEx(cmd)[0];
    }

    /** 返回 [stdout, stderr, exitCode] */
    private String[] runSuEx(String cmd) {        String[] ret = new String[]{"", "", "?"};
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

    private volatile String lastErr = "";

    private void runOnUi(String msg) {
        main.post(() -> status.setText(msg));
    }

    private void done(String msg) {
        busy = false;
        main.post(() -> {
            status.setText(msg);
            sw.setChecked(false);
            new AlertDialog.Builder(this).setTitle("注册结果").setMessage(msg)
                    .setPositiveButton("好", null).show();
        });
    }

    private void fail(String msg) {
        busy = false;
        main.post(() -> {
            status.setText("失败：" + msg);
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
        status.setText(busy ? status.getText() : "就绪。打开开关开始注册。");
    }
}
