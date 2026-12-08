package com.example.onenetmonitor;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {

    /* 设备级 token: 由 token.py 生成, 换设备/过期时改这一行即可 */
    private static final String TOKEN =
            "version=2022-05-01&res=products%2FSTjNz5W51T%2Fdevices%2Fmyt&et=2111998391&method=sha1&sign=0DEbXjvq6ndaIF3ZTPlS6D0ynKU%3D";

    private static final String PRODUCT_ID = "STjNz5W51T";
    private static final String DEVICE_NAME = "myt";

    private static final String API =
            "https://iot-api.heclouds.com/thingmodel/query-device-property?product_id="
                    + PRODUCT_ID + "&device_name=" + DEVICE_NAME;

    private static final String API_SET =
            "https://iot-api.heclouds.com/thingmodel/set-device-property";

    private static final long PERIOD_MS = 5000L;

    /* 空气质量四级: 洁净 / 轻微 / 中等 / 较高 (主色 + 浅底) */
    private static final int C_INK = 0xFF1D2939;
    private static final int C_SUB = 0xFF7A8699;
    private static final int C_CLEAN = 0xFF16A34A, S_CLEAN = 0xFFDCFCE7;
    private static final int C_LOW = 0xFFCA8A04, S_LOW = 0xFFFEF9C3;
    private static final int C_MID = 0xFFEA580C, S_MID = 0xFFFFEDD5;
    private static final int C_HIGH = 0xFFDC2626, S_HIGH = 0xFFFEE2E2;
    private static final int C_BAR_OFF = 0xFFE7ECF3;

    private static final String[] AQ_NAMES = {"洁净", "轻微", "中等", "较高"};
    private static final int[] AQ_MAIN = {C_CLEAN, C_LOW, C_MID, C_HIGH};
    private static final int[] AQ_SOFT = {S_CLEAN, S_LOW, S_MID, S_HIGH};

    private static final String[] SCENE_NAMES = {"回家模式", "睡眠模式", "离家模式"};
    private static final String[] SCENE_DESCS = {"80% / 50%", "关 / 15%", "全屋关灯"};
    private static final int[] SCENE_BRI1 = {80, 0, 0};
    private static final int[] SCENE_BRI2 = {50, 15, 0};
    private static final int[] SCENE_COLS = {0xFFF2764B, 0xFF6366F1, 0xFF475569};

    private TextView tvTemp, tvHumi, tvLed, tvTime, tvStatus, tvAq, tvAqLevel;
    private TextView tvDoorBadge, tvLightStatus, tvBri1, tvBri2;
    private Button btnDoorToggle;
    private boolean doorUnlocked = false;
    private LinearLayout[] sceneBtns = new LinearLayout[3];
    private TextView[] sceneTitles = new TextView[3];
    private TextView[] sceneSubs = new TextView[3];
    private Switch swLed1, swLed2;
    private SeekBar sbLed1, sbLed2;
    private boolean syncingUi = false;
    private boolean dragging1 = false, dragging2 = false;
    private long lastSetMs = 0L;
    private View[] bars = new View[0];
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private volatile boolean running = true;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            fetch();
            handler.postDelayed(this, PERIOD_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvTemp = findViewById(R.id.tvTemp);
        tvHumi = findViewById(R.id.tvHumi);
        tvLed = findViewById(R.id.tvLed);
        tvTime = findViewById(R.id.tvTime);
        tvStatus = findViewById(R.id.tvStatus);
        Button btnRefresh = findViewById(R.id.btnRefresh);

        buildAqCard(btnRefresh);
        buildDoorCard(btnRefresh);
        buildSceneCard(btnRefresh);
        buildLightCard(btnRefresh);

        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fetch();
            }
        });

        handler.post(poll);   /* 立即拉一次, 之后每 5 秒 */
    }

    @Override
    protected void onDestroy() {
        running = false;
        handler.removeCallbacks(poll);
        super.onDestroy();
    }

    /* ---------- 在详情卡片与按钮之间插入空气质量卡片 (纯代码构建) ---------- */
    private void buildAqCard(Button btnRefresh) {
        LinearLayout parent = (LinearLayout) btnRefresh.getParent();
        if (parent == null) return;

        /* 标题与副标题随内容更新 */
        if (parent.getChildCount() > 1
                && parent.getChildAt(0) instanceof TextView
                && parent.getChildAt(1) instanceof TextView) {
            ((TextView) parent.getChildAt(0)).setText("智能家居中控");
            ((TextView) parent.getChildAt(1))
                    .setText("STjNz5W51T / myt · 环境监测 + 双路调光 · 每 5 秒刷新");
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.card_bg);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(14);

        /* 第一行: 标题 + 等级徽标 */
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(this);
        label.setText("空气质量");
        label.setTextColor(C_INK);
        label.setTextSize(14);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        head.addView(label, labelLp);

        tvAqLevel = new TextView(this);
        tvAqLevel.setText("--");
        tvAqLevel.setTextSize(12);
        tvAqLevel.setTextColor(C_SUB);
        tvAqLevel.setTypeface(Typeface.DEFAULT_BOLD);
        tvAqLevel.setPadding(dp(10), dp(4), dp(10), dp(4));
        head.addView(tvAqLevel);

        card.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        /* 第二行: 大数字 + 单位 */
        LinearLayout numRow = new LinearLayout(this);
        numRow.setOrientation(LinearLayout.HORIZONTAL);
        numRow.setGravity(Gravity.BOTTOM);

        tvAq = new TextView(this);
        tvAq.setText("--");
        tvAq.setTextSize(34);
        tvAq.setTextColor(C_INK);
        tvAq.setTypeface(Typeface.DEFAULT_BOLD);
        numRow.addView(tvAq);

        TextView unit = new TextView(this);
        unit.setText("ppm");
        unit.setTextSize(13);
        unit.setTextColor(C_SUB);
        LinearLayout.LayoutParams unitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        unitLp.leftMargin = dp(6);
        unitLp.bottomMargin = dp(6);
        numRow.addView(unit, unitLp);

        LinearLayout.LayoutParams numLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        numLp.topMargin = dp(8);
        card.addView(numRow, numLp);

        /* 第三行: 四段等级刻度 */
        LinearLayout barRow = new LinearLayout(this);
        barRow.setOrientation(LinearLayout.HORIZONTAL);
        bars = new View[4];
        for (int i = 0; i < 4; i++) {
            View seg = new View(this);
            seg.setBackgroundColor(C_BAR_OFF);
            LinearLayout.LayoutParams segLp = new LinearLayout.LayoutParams(0, dp(6), 1f);
            if (i > 0) segLp.leftMargin = dp(5);
            barRow.addView(seg, segLp);
            bars[i] = seg;
        }
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.topMargin = dp(10);
        card.addView(barRow, barLp);

        int idx = parent.indexOfChild(btnRefresh);
        parent.addView(card, idx < 0 ? parent.getChildCount() : idx, cardLp);
    }

    /* ---------- 智能门锁状态卡片 (联动 PC 端 YOLO11 人脸识别) ---------- */
    private void buildDoorCard(Button btnRefresh) {
        LinearLayout parent = (LinearLayout) btnRefresh.getParent();
        if (parent == null) return;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundResource(R.drawable.card_bg);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(14);

        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(this);
        title.setText("智能门锁 (AI 人脸)");
        title.setTextColor(C_INK);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        left.addView(title);

        tvDoorBadge = new TextView(this);
        tvDoorBadge.setText("已上锁");
        tvDoorBadge.setTextSize(12);
        tvDoorBadge.setTypeface(Typeface.DEFAULT_BOLD);
        tvDoorBadge.setPadding(dp(10), dp(4), dp(10), dp(4));
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(8);
        left.addView(tvDoorBadge, bLp);

        card.addView(left, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnDoorToggle = new Button(this);
        btnDoorToggle.setText("远程开锁");
        btnDoorToggle.setTextSize(13);
        btnDoorToggle.setTextColor(Color.WHITE);
        btnDoorToggle.setAllCaps(false);
        btnDoorToggle.setPadding(dp(14), dp(6), dp(14), dp(6));
        btnDoorToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleDoorLock(!doorUnlocked);
            }
        });
        card.addView(btnDoorToggle, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        renderDoorState();

        int idx = parent.indexOfChild(btnRefresh);
        parent.addView(card, idx < 0 ? parent.getChildCount() : idx, cardLp);
    }

    private void renderDoorState() {
        if (tvDoorBadge == null || btnDoorToggle == null) return;
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setCornerRadius(dp(9));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setCornerRadius(dp(10));

        if (doorUnlocked) {
            tvDoorBadge.setText("已开锁 · 欢迎回家");
            tvDoorBadge.setTextColor(C_CLEAN);
            badgeBg.setColor(S_CLEAN);
            btnDoorToggle.setText("一键上锁");
            btnBg.setColor(0xFF475569);
        } else {
            tvDoorBadge.setText("已上锁 · 安防中");
            tvDoorBadge.setTextColor(C_SUB);
            badgeBg.setColor(0xFFEEF2F7);
            btnDoorToggle.setText("远程开锁");
            btnBg.setColor(C_CLEAN);
        }
        tvDoorBadge.setBackground(badgeBg);
        btnDoorToggle.setBackground(btnBg);
    }

    private void toggleDoorLock(final boolean open) {
        doorUnlocked = open;
        renderDoorState();
        lastSetMs = System.currentTimeMillis();
        if (tvLightStatus != null) {
            tvLightStatus.setText(open ? "远程开锁中..." : "远程上锁中...");
            tvLightStatus.setTextColor(C_SUB);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String res = httpPostDoor(open);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tvLightStatus == null) return;
                        try {
                            JSONObject j = new JSONObject(res);
                            if (j.optInt("code", -1) == 0) {
                                tvLightStatus.setText((open ? "门锁已开 " : "门锁已锁 ") + fmt.format(new Date()));
                                tvLightStatus.setTextColor(C_CLEAN);
                            } else {
                                tvLightStatus.setText("门锁下发失败: " + j.optString("msg", ""));
                                tvLightStatus.setTextColor(C_HIGH);
                            }
                        } catch (Exception e) {
                            tvLightStatus.setText("门锁下发异常");
                            tvLightStatus.setTextColor(C_HIGH);
                        }
                    }
                });
            }
        }, "onenet-door").start();
    }

    private String httpPostDoor(boolean open) {
        HttpURLConnection conn = null;
        try {
            JSONObject params = new JSONObject();
            params.put("door_lock", open);
            JSONObject body = new JSONObject();
            body.put("product_id", PRODUCT_ID);
            body.put("device_name", DEVICE_NAME);
            body.put("params", params);

            URL url = new URL(API_SET);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", TOKEN);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            byte[] out = body.toString().getBytes("UTF-8");
            OutputStream os = conn.getOutputStream();
            os.write(out);
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            java.io.InputStream is = (code == 200) ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) return "{\"code\":-1,\"msg\":\"HTTP " + code + "\"}";

            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "{\"code\":-1,\"msg\":\"" + safe(e.getMessage()) + "\"}";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /* ---------- 一键场景模式卡片 (回家 / 睡眠 / 离家) ---------- */
    private void buildSceneCard(Button btnRefresh) {
        LinearLayout parent = (LinearLayout) btnRefresh.getParent();
        if (parent == null) return;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.card_bg);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(14);

        TextView title = new TextView(this);
        title.setText("一键场景模式");
        title.setTextColor(C_INK);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(12);

        for (int i = 0; i < 3; i++) {
            final int sc = i;
            LinearLayout btn = new LinearLayout(this);
            btn.setOrientation(LinearLayout.VERTICAL);
            btn.setGravity(Gravity.CENTER);
            btn.setPadding(dp(6), dp(12), dp(6), dp(12));

            TextView tvT = new TextView(this);
            tvT.setText(SCENE_NAMES[i]);
            tvT.setTextSize(13);
            tvT.setTypeface(Typeface.DEFAULT_BOLD);
            tvT.setGravity(Gravity.CENTER);
            btn.addView(tvT);

            TextView tvS = new TextView(this);
            tvS.setText(SCENE_DESCS[i]);
            tvS.setTextSize(11);
            tvS.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sLp.topMargin = dp(3);
            btn.addView(tvS, sLp);

            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    applyScene(sc);
                }
            });

            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) bLp.leftMargin = dp(8);
            row.addView(btn, bLp);

            sceneBtns[i] = btn;
            sceneTitles[i] = tvT;
            sceneSubs[i] = tvS;
        }

        card.addView(row, rowLp);
        refreshSceneHighlight();

        int idx = parent.indexOfChild(btnRefresh);
        parent.addView(card, idx < 0 ? parent.getChildCount() : idx, cardLp);
    }

    private void applyScene(final int sc) {
        final int b1 = SCENE_BRI1[sc];
        final int b2 = SCENE_BRI2[sc];

        syncingUi = true;
        if (swLed1 != null) swLed1.setChecked(b1 > 0);
        if (sbLed1 != null) sbLed1.setProgress(b1);
        if (tvBri1 != null) tvBri1.setText(b1 + "%");
        if (swLed2 != null) swLed2.setChecked(b2 > 0);
        if (sbLed2 != null) sbLed2.setProgress(b2);
        if (tvBri2 != null) tvBri2.setText(b2 + "%");
        syncingUi = false;
        refreshSceneHighlight();

        lastSetMs = System.currentTimeMillis();
        if (tvLightStatus != null) {
            tvLightStatus.setText("切换" + SCENE_NAMES[sc] + "...");
            tvLightStatus.setTextColor(C_SUB);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String res = httpPostSetScene(b1, b2);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tvLightStatus == null) return;
                        try {
                            JSONObject j = new JSONObject(res);
                            if (j.optInt("code", -1) == 0) {
                                tvLightStatus.setText(SCENE_NAMES[sc] + " " + fmt.format(new Date()));
                                tvLightStatus.setTextColor(C_CLEAN);
                            } else {
                                tvLightStatus.setText("下发失败: " + j.optString("msg", ""));
                                tvLightStatus.setTextColor(C_HIGH);
                            }
                        } catch (Exception e) {
                            tvLightStatus.setText("下发异常");
                            tvLightStatus.setTextColor(C_HIGH);
                        }
                    }
                });
            }
        }, "onenet-scene").start();
    }

    private String httpPostSetScene(int b1, int b2) {
        HttpURLConnection conn = null;
        try {
            JSONObject params = new JSONObject();
            params.put("led", b1 > 0);
            params.put("led_bri", b1);
            params.put("led2", b2 > 0);
            params.put("led2_bri", b2);

            JSONObject body = new JSONObject();
            body.put("product_id", PRODUCT_ID);
            body.put("device_name", DEVICE_NAME);
            body.put("params", params);

            URL url = new URL(API_SET);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", TOKEN);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            byte[] out = body.toString().getBytes("UTF-8");
            OutputStream os = conn.getOutputStream();
            os.write(out);
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            java.io.InputStream is = (code == 200) ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) return "{\"code\":-1,\"msg\":\"HTTP " + code + "\"}";

            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "{\"code\":-1,\"msg\":\"" + safe(e.getMessage()) + "\"}";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void refreshSceneHighlight() {
        int b1 = (swLed1 != null && swLed1.isChecked() && sbLed1 != null) ? sbLed1.getProgress() : 0;
        int b2 = (swLed2 != null && swLed2.isChecked() && sbLed2 != null) ? sbLed2.getProgress() : 0;

        for (int i = 0; i < 3; i++) {
            if (sceneBtns[i] == null) continue;
            boolean active = (b1 == SCENE_BRI1[i] && b2 == SCENE_BRI2[i]);
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(10));
            if (active) {
                bg.setColor(SCENE_COLS[i]);
                sceneTitles[i].setTextColor(Color.WHITE);
                sceneSubs[i].setTextColor(0xE6FFFFFF);
            } else {
                bg.setColor(0xFFF4F7FB);
                bg.setStroke(dp(1), 0xFFE2E8F0);
                sceneTitles[i].setTextColor(C_INK);
                sceneSubs[i].setTextColor(C_SUB);
            }
            sceneBtns[i].setBackground(bg);
        }
    }

    /* ---------- 双路智能照明控制卡片 (客厅 PA8 + 卧室 PD2 开关与无级调光) ---------- */
    private void buildLightCard(Button btnRefresh) {
        LinearLayout parent = (LinearLayout) btnRefresh.getParent();
        if (parent == null) return;

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.card_bg);
        int pad = dp(16);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(14);

        /* 卡片头: 标题 + 下发状态 */
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("智能照明控制");
        title.setTextColor(C_INK);
        title.setTextSize(14);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        tvLightStatus = new TextView(this);
        tvLightStatus.setText("双向同步");
        tvLightStatus.setTextSize(12);
        tvLightStatus.setTextColor(C_SUB);
        head.addView(tvLightStatus);

        card.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        /* 第一路: 客厅灯 (PA8 -> led / led_bri) */
        addLightRow(card, true, "客厅灯 (PA8)", 0xFFF2764B);

        /* 分割线 */
        View div = new View(this);
        div.setBackgroundColor(0xFFE7ECF3);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.topMargin = dp(12);
        divLp.bottomMargin = dp(12);
        card.addView(div, divLp);

        /* 第二路: 卧室灯 (PD2 -> led2 / led2_bri) */
        addLightRow(card, false, "卧室灯 (PD2)", 0xFF10B981);

        int idx = parent.indexOfChild(btnRefresh);
        parent.addView(card, idx < 0 ? parent.getChildCount() : idx, cardLp);
    }

    private void addLightRow(LinearLayout card, final boolean isLiving, String name, int accentColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(12);

        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(accentColor);
        dot.setBackground(dotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(10), dp(10));
        dotLp.rightMargin = dp(8);
        row.addView(dot, dotLp);

        TextView tvName = new TextView(this);
        tvName.setText(name);
        tvName.setTextColor(C_INK);
        tvName.setTextSize(14);
        row.addView(tvName, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView tvPct = new TextView(this);
        tvPct.setText("0%");
        tvPct.setTextColor(accentColor);
        tvPct.setTextSize(14);
        tvPct.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams pctLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pctLp.rightMargin = dp(10);
        row.addView(tvPct, pctLp);

        final Switch sw = new Switch(this);
        row.addView(sw);
        card.addView(row, rowLp);

        final SeekBar sb = new SeekBar(this);
        sb.setMax(100);
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(6);
        card.addView(sb, sbLp);

        if (isLiving) {
            tvBri1 = tvPct;
            swLed1 = sw;
            sbLed1 = sb;
        } else {
            tvBri2 = tvPct;
            swLed2 = sw;
            sbLed2 = sb;
        }

        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                if (syncingUi) return;
                int bri = sb.getProgress();
                if (isChecked && bri == 0) {
                    bri = 50;
                    syncingUi = true;
                    sb.setProgress(bri);
                    syncingUi = false;
                }
                tvPct.setText((isChecked ? bri : 0) + "%");
                refreshSceneHighlight();
                sendLightCmd(isLiving, isChecked, isChecked ? bri : 0);
            }
        });

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!fromUser) return;
                tvPct.setText(progress + "%");
                syncingUi = true;
                sw.setChecked(progress > 0);
                syncingUi = false;
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
                if (isLiving) dragging1 = true; else dragging2 = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                if (isLiving) dragging1 = false; else dragging2 = false;
                int p = seekBar.getProgress();
                refreshSceneHighlight();
                sendLightCmd(isLiving, p > 0, p);
            }
        });
    }

    private void sendLightCmd(final boolean isLiving, final boolean on, final int bri) {
        lastSetMs = System.currentTimeMillis();
        if (tvLightStatus != null) {
            tvLightStatus.setText("下发中...");
            tvLightStatus.setTextColor(C_SUB);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String res = httpPostSet(isLiving, on, bri);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (tvLightStatus == null) return;
                        try {
                            JSONObject j = new JSONObject(res);
                            if (j.optInt("code", -1) == 0) {
                                tvLightStatus.setText("已下发 " + fmt.format(new Date()));
                                tvLightStatus.setTextColor(C_CLEAN);
                            } else {
                                tvLightStatus.setText("下发失败: " + j.optString("msg", ""));
                                tvLightStatus.setTextColor(C_HIGH);
                            }
                        } catch (Exception e) {
                            tvLightStatus.setText("下发异常");
                            tvLightStatus.setTextColor(C_HIGH);
                        }
                    }
                });
            }
        }, "onenet-set").start();
    }

    private String httpPostSet(boolean isLiving, boolean on, int bri) {
        HttpURLConnection conn = null;
        try {
            JSONObject params = new JSONObject();
            if (isLiving) {
                params.put("led", on);
                params.put("led_bri", bri);
            } else {
                params.put("led2", on);
                params.put("led2_bri", bri);
            }
            JSONObject body = new JSONObject();
            body.put("product_id", PRODUCT_ID);
            body.put("device_name", DEVICE_NAME);
            body.put("params", params);

            URL url = new URL(API_SET);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Authorization", TOKEN);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            byte[] out = body.toString().getBytes("UTF-8");
            OutputStream os = conn.getOutputStream();
            os.write(out);
            os.flush();
            os.close();

            int code = conn.getResponseCode();
            java.io.InputStream is = (code == 200) ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) return "{\"code\":-1,\"msg\":\"HTTP " + code + "\"}";

            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "{\"code\":-1,\"msg\":\"" + safe(e.getMessage()) + "\"}";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /* ---------- 网络: 子线程请求, 主线程更新 UI ---------- */
    private void fetch() {
        setStatus("刷新中...", C_SUB);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String result = httpGet();
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        apply(result);
                    }
                });
            }
        }, "onenet-fetch").start();
    }

    private String httpGet() {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(API);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Authorization", TOKEN);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);

            int code = conn.getResponseCode();
            java.io.InputStream is = (code == 200) ? conn.getInputStream() : conn.getErrorStream();
            if (is == null) return "{\"code\":-1,\"msg\":\"HTTP " + code + "\"}";

            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            return sb.toString();
        } catch (Exception e) {
            return "{\"code\":-1,\"msg\":\"" + safe(e.getMessage()) + "\"}";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void apply(String text) {
        try {
            JSONObject j = new JSONObject(text);
            int code = j.optInt("code", -1);
            String msg = j.optString("msg", "");
            if (code != 0) {
                setStatus("读取失败: " + msg, Color.parseColor("#DC2626"));
                return;
            }
            JSONArray arr = j.getJSONArray("data");
            String temp = null, humi = null, led = null, aq = null, aqLevel = null;
            String ledBri = null, led2 = null, led2Bri = null, doorLock = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.getJSONObject(i);
                String id = it.optString("identifier");
                String val = it.optString("value");
                if ("temp".equals(id)) temp = val;
                else if ("humi".equals(id)) humi = val;
                else if ("led".equals(id)) led = val;
                else if ("led_bri".equals(id)) ledBri = val;
                else if ("led2".equals(id)) led2 = val;
                else if ("led2_bri".equals(id)) led2Bri = val;
                else if ("door_lock".equals(id)) doorLock = val;
                else if ("aq".equals(id)) aq = val;
                else if ("aq_level".equals(id)) aqLevel = val;
            }
            if (temp != null && !temp.isEmpty()) {
                tvTemp.setText(temp + "°");
            }
            if (humi != null && !humi.isEmpty()) {
                tvHumi.setText(humi + "%");
            }
            if (led != null) {
                boolean on = "true".equalsIgnoreCase(led) || "1".equals(led);
                tvLed.setText(on ? "开启" : "关闭");
            }
            /* 若距离刚手动下发超过 3 秒且未在拖动滑块, 则用云端最新状态同步两路开关、滑块与门锁 */
            if (System.currentTimeMillis() - lastSetMs > 3000L) {
                syncLightRow(true, led, ledBri);
                syncLightRow(false, led2, led2Bri);
                if (doorLock != null && !doorLock.isEmpty()) {
                    doorUnlocked = "true".equalsIgnoreCase(doorLock) || "1".equals(doorLock);
                    renderDoorState();
                }
            }
            if (aq != null || aqLevel != null) {
                applyAq(aq, aqLevel);
            }
            tvTime.setText(fmt.format(new Date()));
            setStatus("实时", Color.parseColor("#16A34A"));
        } catch (Exception e) {
            setStatus("解析失败: " + safe(e.getMessage()), Color.parseColor("#DC2626"));
        }
    }

    private void syncLightRow(boolean isLiving, String swStr, String briStr) {
        if (isLiving && dragging1) return;
        if (!isLiving && dragging2) return;
        Switch sw = isLiving ? swLed1 : swLed2;
        SeekBar sb = isLiving ? sbLed1 : sbLed2;
        TextView tvPct = isLiving ? tvBri1 : tvBri2;
        if (sw == null || sb == null || tvPct == null) return;

        boolean hasSw = (swStr != null && !swStr.isEmpty());
        boolean hasBri = (briStr != null && !briStr.isEmpty());
        if (!hasSw && !hasBri) return;

        int bri = sb.getProgress();
        if (hasBri) {
            try {
                bri = (int) Math.round(Double.parseDouble(briStr.trim()));
            } catch (Exception ignored) { }
            if (bri < 0) bri = 0;
            if (bri > 100) bri = 100;
        }
        boolean on = hasSw
                ? ("true".equalsIgnoreCase(swStr) || "1".equals(swStr))
                : (bri > 0);
        int showBri = on ? bri : 0;

        syncingUi = true;
        sw.setChecked(on);
        sb.setProgress(showBri);
        tvPct.setText(showBri + "%");
        syncingUi = false;
        refreshSceneHighlight();
    }

    /* 空气质量: ppm 大数字 + 等级徽标 + 四段刻度条 */
    private void applyAq(String aqStr, String levelStr) {
        if (tvAq == null || tvAqLevel == null) return;

        double ppm = 0.0;
        int lv = 0;
        boolean hasPpm = false;

        if (aqStr != null && !aqStr.isEmpty()) {
            try {
                ppm = Double.parseDouble(aqStr.trim());
                hasPpm = true;
            } catch (Exception ignored) { }
        }
        if (levelStr != null && !levelStr.isEmpty()) {
            try {
                lv = (int) Math.round(Double.parseDouble(levelStr.trim()));
            } catch (Exception ignored) { }
        }
        if (lv < 0) lv = 0;
        if (lv > 3) lv = 3;

        if (hasPpm) {
            String s = (ppm >= 100.0)
                    ? String.format(Locale.US, "%.0f", ppm)
                    : String.format(Locale.US, "%.1f", ppm);
            tvAq.setText(s);
        }
        tvAq.setTextColor(AQ_MAIN[lv]);

        tvAqLevel.setText(AQ_NAMES[lv]);
        tvAqLevel.setTextColor(AQ_MAIN[lv]);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(9));
        bg.setColor(AQ_SOFT[lv]);
        tvAqLevel.setBackground(bg);

        for (int i = 0; i < bars.length; i++) {
            bars[i].setBackgroundColor(i <= lv ? AQ_MAIN[lv] : C_BAR_OFF);
        }
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void setStatus(String text, int color) {
        tvStatus.setText(text);
        tvStatus.setTextColor(color);
    }

    private static String safe(String s) {
        if (s == null) return "unknown";
        return s.replace("\\", " ").replace("\"", " ").replace("\n", " ");
    }
}
