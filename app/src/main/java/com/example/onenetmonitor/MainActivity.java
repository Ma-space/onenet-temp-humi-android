package com.example.onenetmonitor;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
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

    private TextView tvTemp, tvHumi, tvLed, tvTime, tvStatus;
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

    /* ---------- 网络: 子线程请求, 主线程更新 UI ---------- */
    private void fetch() {
        setStatus("刷新中...", Color.parseColor("#7A8699"));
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
            String temp = null, humi = null, led = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject it = arr.getJSONObject(i);
                String id = it.optString("identifier");
                String val = it.optString("value");
                if ("temp".equals(id)) temp = val;
                else if ("humi".equals(id)) humi = val;
                else if ("led".equals(id)) led = val;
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
            tvTime.setText(fmt.format(new Date()));
            setStatus("实时", Color.parseColor("#16A34A"));
        } catch (Exception e) {
            setStatus("解析失败: " + safe(e.getMessage()), Color.parseColor("#DC2626"));
        }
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
