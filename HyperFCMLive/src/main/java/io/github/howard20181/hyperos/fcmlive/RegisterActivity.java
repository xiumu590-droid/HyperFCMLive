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
