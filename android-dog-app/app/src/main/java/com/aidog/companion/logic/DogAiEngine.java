package com.aidog.companion.logic;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.aidog.companion.db.DogDbHelper;
import com.aidog.companion.model.ChatMessage;
import com.aidog.companion.model.DogMemory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 智能机器小狗 AI 对话与长期记忆引擎：
 * 1. 配置了 OpenAI 兼容 API Key 时，携带人设 + SQLite 长期记忆 + 最近上下文调用大模型，
 *    并自动解析 [ACTION:xxx]、[LED:xxx]、[MEMORY:分类|内容] 驱动硬件动作与记忆沉淀；
 * 2. 未配置 API Key 或断网时，自动切换至本地拟人对话 + 动作/记忆识别引擎，保证开箱即用。
 */
public class DogAiEngine {

    public static class ReplyResult {
        public String replyText;
        public String actionKey;
        public String ledMode;
        public boolean toggleBattery;
        public String memoryCategory;
        public String memoryContent;
        public boolean usedCloudLlm;
    }

    public interface Callback {
        void onReply(ReplyResult result);
    }

    private static final Pattern ACTION_PATTERN = Pattern.compile("\\[ACTION:([a-zA-Z0-9_\\-]+)\\]");
    private static final Pattern LED_PATTERN = Pattern.compile("\\[LED:([a-zA-Z0-9_\\-]+)\\]");
    private static final Pattern BATTERY_PATTERN = Pattern.compile("\\[BATTERY\\]");
    private static final Pattern MEMORY_PATTERN = Pattern.compile("\\[MEMORY:([^\\]]+)\\]");

    private final DogSettings settings;
    private final DogDbHelper db;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public DogAiEngine(Context context) {
        this.settings = new DogSettings(context);
        this.db = DogDbHelper.getInstance(context);
    }

    public void chat(String userText, Callback callback) {
        executor.execute(() -> {
            ReplyResult result = null;
            String apiKey = YOUR_SECRET_HERE;
            String baseUrl = settings.getLlmBaseUrl();
            if (apiKey != null && !apiKey.isEmpty() && baseUrl != null && !baseUrl.isEmpty()) {
                result = callCloudLlm(userText, baseUrl, apiKey, settings.getLlmModel());
            }
            if (result == null) {
                result = runLocalSmartEngine(userText, settings.getDogName(), settings.getOwnerName(), db.getTopMemoriesForPrompt(15));
            }
            ReplyResult finalResult = result;
            mainHandler.post(() -> callback.onReply(finalResult));
        });
    }

    private ReplyResult callCloudLlm(String userText, String baseUrl, String apiKey, String model) {
        HttpURLConnection conn = null;
        try {
            String endpoint = baseUrl.endsWith("/") ? baseUrl + "chat/completions" : baseUrl + "/chat/completions";
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(22000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);

            JSONArray messages = new JSONArray();
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", buildSystemPrompt());
            messages.put(sys);

            List<ChatMessage> history = db.getRecentMessages(10);
            for (ChatMessage m : history) {
                JSONObject item = new JSONObject();
                item.put("role", "user".equals(m.role) ? "user" : "assistant");
                item.put("content", m.content);
                messages.put(item);
            }

            JSONObject userMsg = new JSONObject();
            userMsg.put("role", "user");
            userMsg.put("content", userText);
            messages.put(userMsg);

            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("temperature", 0.75);
            body.put("max_tokens", 320);
            body.put("messages", messages);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                return null;
            }
            String respStr = readStream(conn.getInputStream());
            JSONObject respJson = new JSONObject(respStr);
            String rawContent = respJson.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content");

            ReplyResult parsed = parseTaggedReply(rawContent);
            parsed.usedCloudLlm = true;
            return parsed;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String buildSystemPrompt() {
        StringBuilder sb = new StringBuilder();
        sb.append("你是桌面智能机器小狗「").append(settings.getDogName()).append("」，称呼用户为「")
                .append(settings.getOwnerName()).append("」。\n");
        sb.append("人设：").append(settings.getDogPersona()).append("\n\n");

        List<DogMemory> memories = db.getTopMemoriesForPrompt(12);
        if (!memories.isEmpty()) {
            sb.append("【关于主人的长期记忆（请自然地记住并在合适时呼应）】\n");
            for (DogMemory m : memories) {
                sb.append("- [").append(m.categoryLabel()).append("] ").append(m.content).append("\n");
            }
            sb.append("\n");
        }

        sb.append("【硬件动作与记忆控制约定】\n")
                .append("回复请保持自然简短（1~3句口语）。如需同步触发身体动作、灯光或记录新长期记忆，请在回复末尾附加标签（标签不会读给用户听）：\n")
                .append("1. 动作标签（每次最多1个）：[ACTION:stand|sit|lie_down|sleep|forward|backward|turn_left|turn_right|wiggle|wag_tail|greet|jump_forward|jump_backward|stretch|leg_stretch|speed_walk]\n")
                .append("2. 灯光标签（可选）：[LED:on|off|breathe_on|breathe_off]\n")
                .append("3. 电量图标（可选）：[BATTERY]\n")
                .append("4. 长期记忆（当用户透露姓名/偏好/计划/重要日期/明确让你记住某事时附加）：[MEMORY:profile|内容] 或 [MEMORY:habit|内容] 或 [MEMORY:event|内容] 或 [MEMORY:moment|内容]");
        return sb.toString();
    }

    /** 解析大模型返回文本中的结构化控制标签 */
    public static ReplyResult parseTaggedReply(String raw) {
        ReplyResult r = new ReplyResult();
        if (raw == null) {
            r.replyText = "汪！我刚刚走神了，再和我说一次吧～";
            return r;
        }
        String text = raw;

        Matcher mAction = ACTION_PATTERN.matcher(text);
        if (mAction.find()) {
            r.actionKey = mAction.group(1);
            text = mAction.replaceAll("");
        }

        Matcher mLed = LED_PATTERN.matcher(text);
        if (mLed.find()) {
            r.ledMode = mLed.group(1);
            text = mLed.replaceAll("");
        }

        Matcher mBat = BATTERY_PATTERN.matcher(text);
        if (mBat.find()) {
            r.toggleBattery = true;
            text = mBat.replaceAll("");
        }

        Matcher mMem = MEMORY_PATTERN.matcher(text);
        if (mMem.find()) {
            String memRaw = mMem.group(1).trim();
            int sep = memRaw.indexOf('|');
            if (sep > 0 && sep < memRaw.length() - 1) {
                r.memoryCategory = normalizeCategory(memRaw.substring(0, sep).trim());
                r.memoryContent = memRaw.substring(sep + 1).trim();
            } else {
                r.memoryCategory = "moment";
                r.memoryContent = memRaw;
            }
            text = mMem.replaceAll("");
        }

        r.replyText = text.trim();
        if (r.replyText.isEmpty()) {
            r.replyText = "汪！收到啦，这就照做～";
        }
        return r;
    }

    private static String normalizeCategory(String raw) {
        if ("profile".equalsIgnoreCase(raw) || raw.contains("画像")) return "profile";
        if ("habit".equalsIgnoreCase(raw) || raw.contains("偏好") || raw.contains("习惯")) return "habit";
        if ("event".equalsIgnoreCase(raw) || raw.contains("事项") || raw.contains("计划")) return "event";
        return "moment";
    }

    /** 离线 / 无 Key 时的本地智能语义与记忆引擎 */
    public static ReplyResult runLocalSmartEngine(String input, String dogName, String ownerName, List<DogMemory> memories) {
        ReplyResult r = new ReplyResult();
        r.usedCloudLlm = false;
        String text = input == null ? "" : input.trim();

        // 1. 主动记忆提取：记住 / 我叫 / 我喜欢 / 提醒我 / 别忘了
        if (text.contains("记住") || text.contains("别忘了") || text.startsWith("我叫") || text.contains("我喜欢")) {
            String clean = text
                    .replace("帮我记住", "")
                    .replace("请记住", "")
                    .replace("记住我", "主人")
                    .replace("记住", "")
                    .replace("别忘了", "")
                    .trim();
            if (clean.length() >= 2) {
                r.memoryContent = clean;
                if (text.contains("我叫") || text.contains("名字") || text.contains("专业")) {
                    r.memoryCategory = "profile";
                } else if (text.contains("喜欢") || text.contains("习惯") || text.contains("讨厌") || text.contains("爱喝")) {
                    r.memoryCategory = "habit";
                } else if (text.contains("明天") || text.contains("考试") || text.contains("提醒") || text.contains("周")) {
                    r.memoryCategory = "event";
                } else {
                    r.memoryCategory = "moment";
                }
                r.actionKey = "wag_tail";
                r.replyText = "汪！我已经牢牢记在小脑瓜里啦：「" + clean + "」。以后聊天我会一直记得的，" + ownerName + "放心！";
                return r;
            }
        }

        // 2. 询问记住什么
        if (text.contains("记得什么") || text.contains("还记得") || text.contains("我的记忆")) {
            r.actionKey = "greet";
            if (memories == null || memories.isEmpty()) {
                r.replyText = "我现在脑海里还空空的呢，" + ownerName + "可以告诉我你的名字或习惯，我马上记住！";
            } else {
                StringBuilder sb = new StringBuilder("我当然记得呀！最近记住的有：");
                int shown = Math.min(3, memories.size());
                for (int i = 0; i < shown; i++) {
                    if (i > 0) sb.append("；");
                    sb.append(memories.get(i).content);
                }
                sb.append("。一共存了 ").append(memories.size()).append(" 条记忆呢！");
                r.replyText = sb.toString();
            }
            return r;
        }

        // 3. 灯光与电量控制
        if (text.contains("呼吸灯")) {
            if (text.contains("关")) {
                r.ledMode = "breathe_off";
                r.replyText = "好哒，呼吸灯关掉啦～";
            } else {
                r.ledMode = "breathe_on";
                r.replyText = "呼吸灯已点亮！一闪一闪陪着" + ownerName + "～";
            }
            return r;
        }
        if (text.contains("开灯") || text.contains("亮灯")) {
            r.ledMode = "on";
            r.replyText = "咔哒！机身 4 角小灯全打开啦！";
            return r;
        }
        if (text.contains("关灯")) {
            r.ledMode = "off";
            r.replyText = "灯关好啦，眼睛好好休息哦。";
            return r;
        }
        if (text.contains("电量") || text.contains("多少电")) {
            r.toggleBattery = true;
            r.replyText = "好嘞，我已经在眼睛 OLED 屏幕上切换电量显示啦！";
            return r;
        }

        // 4. 身体动作指令
        if (text.contains("打招呼") || text.contains("握手") || text.contains("你好") || text.contains("哈喽")) {
            r.actionKey = "greet";
            r.replyText = "汪汪！" + ownerName + "你好呀，我是" + dogName + "，伸出小爪爪和你握个手～";
            return r;
        }
        if (text.contains("摇尾巴") || text.contains("开心") || text.contains("乖")) {
            r.actionKey = "wag_tail";
            r.replyText = "嘿嘿被夸奖啦！尾巴摇成小风扇～";
            return r;
        }
        if (text.contains("撒娇") || text.contains("摇摆") || text.contains("哄哄") || text.contains("抱抱")) {
            r.actionKey = "wiggle";
            r.ledMode = "breathe_on";
            r.replyText = "呜呜贴贴" + ownerName + "～我摇着小屁股来给你充电啦，不开心的都赶跑！";
            return r;
        }
        if (text.contains("前进") || text.contains("往前") || text.contains("走两步")) {
            r.actionKey = "forward";
            r.replyText = "收到！迈开四条小短腿向前走咯，注意桌边别让我掉下去呀～";
            return r;
        }
        if (text.contains("后退") || text.contains("往后")) {
            r.actionKey = "backward";
            r.replyText = "倒车请注意～滴滴滴，正在往后退！";
            return r;
        }
        if (text.contains("左转") || text.contains("往左")) {
            r.actionKey = "turn_left";
            r.replyText = "向左转弯完成！";
            return r;
        }
        if (text.contains("右转") || text.contains("往右")) {
            r.actionKey = "turn_right";
            r.replyText = "向右转弯完成！";
            return r;
        }
        if (text.contains("坐下") || text.contains("蹲下")) {
            r.actionKey = "sit";
            r.replyText = "乖乖坐好啦，小眼睛盯着你呢！";
            return r;
        }
        if (text.contains("趴下")) {
            r.actionKey = "lie_down";
            r.replyText = "好哒，我趴在桌边安安静静陪你。";
            return r;
        }
        if (text.contains("睡觉") || text.contains("晚安") || text.contains("困了")) {
            r.actionKey = "sleep";
            r.ledMode = "off";
            r.replyText = "晚安" + ownerName + "～我也缩成一团进入休眠模式，明天继续加油！";
            return r;
        }
        if (text.contains("向后跳")) {
            r.actionKey = "jump_backward";
            r.replyText = "咻——向后起跳！稳稳落地！";
            return r;
        }
        if (text.contains("跳")) {
            r.actionKey = "jump_forward";
            r.replyText = "嘿呀！向前跳一下，是不是超灵活！";
            return r;
        }
        if (text.contains("伸懒腰") || text.contains("累") || text.contains("疲惫")) {
            r.actionKey = "stretch";
            r.ledMode = "breathe_on";
            r.replyText = ownerName + "辛苦啦！跟我一起伸个大大的懒腰吧，喝口水歇五分钟再继续～";
            return r;
        }
        if (text.contains("拉伸")) {
            r.actionKey = "leg_stretch";
            r.replyText = "一二三四，拉伸小腿保持敏捷！";
            return r;
        }
        if (text.contains("站起来") || text.contains("站立") || text.contains("停")) {
            r.actionKey = "stand";
            r.replyText = "立正站好！随时听候差遣！";
            return r;
        }

        // 5. 默认拟人陪伴回复（并提示可配置大模型 Key 获得自由对话）
        r.actionKey = "wag_tail";
        r.replyText = "汪！" + dogName + "听到啦～我现在运行在本地离线模式，已经会听懂常见动作指令和「记住我……」啦；如果在「设备」页填上你的大模型 API Key，我就能和你自由天南地北地聊哦！";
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
