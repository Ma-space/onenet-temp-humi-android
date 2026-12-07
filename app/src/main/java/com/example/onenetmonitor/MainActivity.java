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
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {

    /* 设备级 token: 由 token.py 生成, 换设备/过期时改这一行即可 */
    private static final String TOKEN =
            "version=2022-05-01&res=products%2FSTjNz5W51T%2Fdevices%2Fmyt&et=2111998391&method=sha1&sign=0DEbXjvq6ndaIF3ZTPlS6D0ynKU%3D";

    private static final String API =
            "https://iot-api.heclouds.com/thingmodel/query-device-property?product_id=STjNz5W51T&device_name=myt";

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

    private TextView tvTemp, tvHumi, tvLed, tvTime, tvStatus, tvAq, tvAqLevel;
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
            ((TextView) parent.getChildAt(0)).setText("OneNET 环境监测");
            ((TextView) parent.getChildAt(1))
                    .setText("STjNz5W51T / myt · SHT40 + MQ2 · 每 5 秒刷新");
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
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.getJSONObject(i);
                String id = it.optString("identifier");
                String val = it.optString("value");
                if ("temp".equals(id)) temp = val;
                else if ("humi".equals(id)) humi = val;
                else if ("led".equals(id)) led = val;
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
            if (aq != null || aqLevel != null) {
                applyAq(aq, aqLevel);
            }
            tvTime.setText(fmt.format(new Date()));
            setStatus("实时", Color.parseColor("#16A34A"));
        } catch (Exception e) {
            setStatus("解析失败: " + safe(e.getMessage()), Color.parseColor("#DC2626"));
        }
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
