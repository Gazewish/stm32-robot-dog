package com.aidog.companion.logic;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.aidog.companion.db.DogDbHelper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 桌面机器小狗硬件通信桥接层：
 * - 模拟模式：零硬件直接维护虚拟小狗状态、OLED 表情、4 角呼吸灯与指令日志
 * - 真机模式：通过局域网 HTTP 请求 ESP32-S3 (默认端口 8088) 转发至 STM32 UART1
 */
public class DogBridgeClient {

    public static class DogState {
        public boolean simMode = true;
        public boolean online = true;
        public String lastActionKey = "stand";
        public String lastActionLabel = "站立待命";
        public String expression = DogProtocol.EXPR_HAPPY;
        public String ledMode = "breathe_on";
        public boolean batteryDisplay = false;
        public String firmwareVersion = "sim-1.1.0";
        public String deviceIp = "模拟本机";
    }

    public interface StateListener {
        void onStateChanged(DogState state);
    }

    public interface Callback {
        void onResult(boolean ok, String message);
    }

    private static volatile DogBridgeClient instance;

    public static DogBridgeClient getInstance(Context context) {
        if (instance == null) {
            synchronized (DogBridgeClient.class) {
                if (instance == null) {
                    instance = new DogBridgeClient(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private final Context appContext;
    private final DogSettings settings;
    private final DogDbHelper db;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<StateListener> listeners = new CopyOnWriteArrayList<>();
    private final DogState state = new DogState();

    private DogBridgeClient(Context context) {
        this.appContext = context;
        this.settings = new DogSettings(context);
        this.db = DogDbHelper.getInstance(context);
        syncStateFromSettings();
    }

    public void syncStateFromSettings() {
        state.simMode = settings.isSimMode();
        if (state.simMode) {
            state.online = true;
            state.deviceIp = "模拟小狗";
            state.firmwareVersion = "sim-1.1.0";
        } else {
            state.deviceIp = settings.getDogIp() + ":" + settings.getDogPort();
        }
        notifyListeners();
    }

    public DogState getState() {
        return state;
    }

    public void addListener(StateListener l) {
        if (l != null && !listeners.contains(l)) {
            listeners.add(l);
        }
    }

    public void removeListener(StateListener l) {
        listeners.remove(l);
    }

    private void notifyListeners() {
        mainHandler.post(() -> {
            for (StateListener l : listeners) {
                l.onStateChanged(state);
            }
        });
    }

    public void executeAction(String actionKey, String source, Callback callback) {
        DogProtocol.CommandSpec spec = DogProtocol.findAction(actionKey);
        if (spec == null) {
            dispatchCallback(callback, false, "未知动作指令: " + actionKey);
            return;
        }
        executor.execute(() -> {
            boolean sim = settings.isSimMode();
            String modeLabel = sim ? "模拟" : "真机";
            boolean ok;
            String msg;
            if (sim) {
                ok = true;
                msg = "模拟执行：" + spec.label + " (" + spec.hexString() + ")";
            } else {
                JSONObject req = new JSONObject();
                try {
                    req.put("action", spec.key);
                    req.put("source", source);
                } catch (Exception ignored) {}
                HttpResp resp = postJson(settings.getDogBaseUrl() + "/api/action", req.toString());
                ok = resp.ok;
                msg = resp.message;
                state.online = ok;
            }
            if (ok) {
                state.simMode = sim;
                state.lastActionKey = spec.key;
                state.lastActionLabel = spec.label;
                state.expression = spec.expression;
            }
            db.addCommandLog(source, spec.label, spec.hexString(), modeLabel, ok, msg);
            notifyListeners();
            dispatchCallback(callback, ok, msg);
        });
    }

    public void setLedMode(String modeKey, String source, Callback callback) {
        DogProtocol.CommandSpec spec = DogProtocol.findLed(modeKey);
        if (spec == null) {
            dispatchCallback(callback, false, "未知灯光模式: " + modeKey);
            return;
        }
        executor.execute(() -> {
            boolean sim = settings.isSimMode();
            String modeLabel = sim ? "模拟" : "真机";
            boolean ok;
            String msg;
            if (sim) {
                ok = true;
                msg = "模拟切换灯光：" + spec.label + " (" + spec.hexString() + ")";
            } else {
                JSONObject req = new JSONObject();
                try {
                    req.put("mode", spec.key);
                } catch (Exception ignored) {}
                HttpResp resp = postJson(settings.getDogBaseUrl() + "/api/led", req.toString());
                ok = resp.ok;
                msg = resp.message;
                state.online = ok;
            }
            if (ok) {
                state.simMode = sim;
                state.ledMode = spec.key;
            }
            db.addCommandLog(source, spec.label, spec.hexString(), modeLabel, ok, msg);
            notifyListeners();
            dispatchCallback(callback, ok, msg);
        });
    }

    public void toggleBatteryDisplay(String source, Callback callback) {
        DogProtocol.CommandSpec spec = DogProtocol.BATTERY_TOGGLE;
        executor.execute(() -> {
            boolean sim = settings.isSimMode();
            String modeLabel = sim ? "模拟" : "真机";
            boolean ok;
            String msg;
            if (sim) {
                ok = true;
                state.batteryDisplay = !state.batteryDisplay;
                msg = state.batteryDisplay ? "模拟 OLED 已显示电量图标 (0x50)" : "模拟 OLED 已隐藏电量图标 (0x50)";
            } else {
                HttpResp resp = postJson(settings.getDogBaseUrl() + "/api/battery/toggle", "{}");
                ok = resp.ok;
                msg = resp.message;
                state.online = ok;
                if (ok) {
                    state.batteryDisplay = !state.batteryDisplay;
                }
            }
            if (ok && state.batteryDisplay) {
                state.expression = DogProtocol.EXPR_BATTERY;
            } else if (ok) {
                state.expression = DogProtocol.EXPR_HAPPY;
            }
            db.addCommandLog(source, spec.label, spec.hexString(), modeLabel, ok, msg);
            notifyListeners();
            dispatchCallback(callback, ok, msg);
        });
    }

    /** 执行组合动作表演宏 */
    public void runCombo(String comboName, String[] steps, String ledMode, Callback callback) {
        executor.execute(() -> {
            boolean allOk = true;
            StringBuilder summary = new StringBuilder();
            for (int i = 0; i < steps.length; i++) {
                DogProtocol.CommandSpec spec = DogProtocol.findAction(steps[i]);
                if (spec == null) continue;
                boolean sim = settings.isSimMode();
                boolean ok;
                String msg;
                if (sim) {
                    ok = true;
                    msg = spec.label;
                } else {
                    JSONObject req = new JSONObject();
                    try { req.put("action", spec.key); } catch (Exception ignored) {}
                    HttpResp resp = postJson(settings.getDogBaseUrl() + "/api/action", req.toString());
                    ok = resp.ok;
                    msg = resp.message;
                    state.online = ok;
                }
                db.addCommandLog("macro", comboName + "·" + spec.label, spec.hexString(), sim ? "模拟" : "真机", ok, msg);
                if (ok) {
                    state.lastActionKey = spec.key;
                    state.lastActionLabel = spec.label;
                    state.expression = spec.expression;
                    notifyListeners();
                } else {
                    allOk = false;
                }
                if (summary.length() > 0) summary.append(" → ");
                summary.append(spec.label);
                try { Thread.sleep(450); } catch (InterruptedException ignored) {}
            }
            if (ledMode != null && !ledMode.isEmpty()) {
                DogProtocol.CommandSpec ledSpec = DogProtocol.findLed(ledMode);
                if (ledSpec != null) {
                    boolean sim = settings.isSimMode();
                    if (!sim) {
                        JSONObject req = new JSONObject();
                        try { req.put("mode", ledSpec.key); } catch (Exception ignored) {}
                        postJson(settings.getDogBaseUrl() + "/api/led", req.toString());
                    }
                    state.ledMode = ledSpec.key;
                    db.addCommandLog("macro", comboName + "·" + ledSpec.label, ledSpec.hexString(), sim ? "模拟" : "真机", true, ledSpec.label);
                    notifyListeners();
                }
            }
            dispatchCallback(callback, allOk, allOk ? "组合表演完成：" + summary : "部分动作执行失败，请检查小狗连接");
        });
    }

    public void pingDevice(Callback callback) {
        executor.execute(() -> {
            if (settings.isSimMode()) {
                state.online = true;
                state.firmwareVersion = "sim-1.1.0";
                state.deviceIp = "模拟小狗";
                notifyListeners();
                dispatchCallback(callback, true, "当前为虚拟模拟模式，内置 21 条 STM32 协议已就绪");
                return;
            }
            HttpResp resp = getJson(settings.getDogBaseUrl() + "/api/status");
            state.online = resp.ok;
            if (resp.ok && resp.json != null) {
                state.firmwareVersion = resp.json.optString("firmware", "1.1.0");
                state.deviceIp = resp.json.optString("ip", settings.getDogIp()) + ":" + settings.getDogPort();
                String la = resp.json.optString("last_action", "");
                DogProtocol.CommandSpec spec = DogProtocol.findAction(la);
                if (spec != null) {
                    state.lastActionKey = spec.key;
                    state.lastActionLabel = spec.label;
                }
                state.ledMode = resp.json.optString("led_mode", state.ledMode);
            }
            notifyListeners();
            dispatchCallback(callback, resp.ok, resp.ok
                    ? "已连接真机 ai-dog-s3（固件 v" + state.firmwareVersion + "）"
                    : "连接失败：" + resp.message);
        });
    }

    private void dispatchCallback(Callback cb, boolean ok, String msg) {
        if (cb != null) {
            mainHandler.post(() -> cb.onResult(ok, msg));
        }
    }

    private static class HttpResp {
        boolean ok;
        String message;
        JSONObject json;
    }

    private HttpResp getJson(String urlStr) {
        HttpResp r = new HttpResp();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(3000);
            int code = conn.getResponseCode();
            String body = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code >= 200 && code < 300) {
                JSONObject obj = new JSONObject(body);
                r.json = obj;
                r.ok = obj.optBoolean("ok", true);
                r.message = obj.optString("message", "OK");
            } else {
                r.ok = false;
                r.message = "HTTP " + code;
            }
        } catch (Exception e) {
            r.ok = false;
            r.message = e.getMessage() == null ? "无法访问设备 IP，请确认同一 Wi-Fi" : e.getMessage();
        } finally {
            if (conn != null) conn.disconnect();
        }
        return r;
    }

    private HttpResp postJson(String urlStr, String jsonBody) {
        HttpResp r = new HttpResp();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(3500);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBody.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            String body = readStream(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            if (code >= 200 && code < 300) {
                JSONObject obj = new JSONObject(body);
                r.json = obj;
                r.ok = obj.optBoolean("ok", true);
                r.message = obj.optString("message", "执行成功");
            } else {
                r.ok = false;
                r.message = "HTTP " + code + " " + body;
            }
        } catch (Exception e) {
            r.ok = false;
            r.message = "连接超时或不可达（" + (e.getMessage() == null ? "请检查 IP" : e.getMessage()) + "）";
        } finally {
            if (conn != null) conn.disconnect();
        }
        return r;
    }

    private static String readStream(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        } catch (Exception ignored) {}
        return sb.toString();
    }
}
