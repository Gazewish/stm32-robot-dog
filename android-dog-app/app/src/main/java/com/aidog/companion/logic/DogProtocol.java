package com.aidog.companion.logic;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 与 STM32 v1.2.1 底板 USART1 (9600 8N1) 及 ESP32-S3 ai-dog-s3 固件完全对齐的指令协议表。
 */
public final class DogProtocol {

    public static final String EXPR_HAPPY = "happy";
    public static final String EXPR_PROUD = "proud";
    public static final String EXPR_SLEEP = "sleep";
    public static final String EXPR_WALK = "walk";
    public static final String EXPR_JUMP = "jump";
    public static final String EXPR_LOVE = "love";
    public static final String EXPR_STRETCH = "stretch";
    public static final String EXPR_BATTERY = "battery";

    public static class CommandSpec {
        public final String key;
        public final String label;
        public final int hex;
        public final String type; // "action" | "led" | "battery"
        public final String expression;

        public CommandSpec(String key, String label, int hex, String type, String expression) {
            this.key = key;
            this.label = label;
            this.hex = hex;
            this.type = type;
            this.expression = expression;
        }

        public String hexString() {
            return String.format(Locale.US, "0x%02X", hex);
        }
    }

    public static final List<CommandSpec> ACTIONS = Collections.unmodifiableList(Arrays.asList(
            new CommandSpec("stand", "站立停止", 0x31, "action", EXPR_HAPPY),
            new CommandSpec("sit", "坐下蹲下", 0x30, "action", EXPR_HAPPY),
            new CommandSpec("lie_down", "趴下休息", 0x32, "action", EXPR_SLEEP),
            new CommandSpec("sleep", "放松睡觉", 0x29, "action", EXPR_SLEEP),
            new CommandSpec("forward", "前进走路", 0x33, "action", EXPR_WALK),
            new CommandSpec("backward", "后退走路", 0x34, "action", EXPR_WALK),
            new CommandSpec("turn_left", "向左转弯", 0x35, "action", EXPR_WALK),
            new CommandSpec("turn_right", "向右转弯", 0x36, "action", EXPR_WALK),
            new CommandSpec("wiggle", "摇摆撒娇", 0x37, "action", EXPR_LOVE),
            new CommandSpec("wag_tail", "摇尾巴", 0x40, "action", EXPR_LOVE),
            new CommandSpec("greet", "打招呼握手", 0x43, "action", EXPR_PROUD),
            new CommandSpec("jump_forward", "向前跳跃", 0x41, "action", EXPR_JUMP),
            new CommandSpec("jump_backward", "向后跳跃", 0x42, "action", EXPR_JUMP),
            new CommandSpec("stretch", "伸个懒腰", 0x48, "action", EXPR_STRETCH),
            new CommandSpec("leg_stretch", "拉伸小腿", 0x49, "action", EXPR_STRETCH),
            new CommandSpec("speed_walk", "切换步速", 0x38, "action", EXPR_WALK)
    ));

    public static final List<CommandSpec> LED_MODES = Collections.unmodifiableList(Arrays.asList(
            new CommandSpec("on", "常亮开灯", 0x44, "led", EXPR_HAPPY),
            new CommandSpec("off", "关闭灯光", 0x45, "led", EXPR_HAPPY),
            new CommandSpec("breathe_on", "开启呼吸灯", 0x46, "led", EXPR_LOVE),
            new CommandSpec("breathe_off", "关闭呼吸灯", 0x47, "led", EXPR_HAPPY)
    ));

    public static final CommandSpec BATTERY_TOGGLE =
            new CommandSpec("toggle_battery", "切换电量显示", 0x50, "battery", EXPR_BATTERY);

    private static final Map<String, CommandSpec> ACTION_LOOKUP = new LinkedHashMap<>();
    private static final Map<String, CommandSpec> LED_LOOKUP = new LinkedHashMap<>();

    static {
        for (CommandSpec spec : ACTIONS) {
            ACTION_LOOKUP.put(spec.key, spec);
        }
        ACTION_LOOKUP.put("stop", ACTION_LOOKUP.get("stand"));
        ACTION_LOOKUP.put("squat", ACTION_LOOKUP.get("sit"));
        ACTION_LOOKUP.put("lie", ACTION_LOOKUP.get("lie_down"));
        ACTION_LOOKUP.put("walk_forward", ACTION_LOOKUP.get("forward"));
        ACTION_LOOKUP.put("walk_backward", ACTION_LOOKUP.get("backward"));
        ACTION_LOOKUP.put("left", ACTION_LOOKUP.get("turn_left"));
        ACTION_LOOKUP.put("right", ACTION_LOOKUP.get("turn_right"));
        ACTION_LOOKUP.put("shake", ACTION_LOOKUP.get("wiggle"));
        ACTION_LOOKUP.put("tail", ACTION_LOOKUP.get("wag_tail"));
        ACTION_LOOKUP.put("jump", ACTION_LOOKUP.get("jump_forward"));
        ACTION_LOOKUP.put("handshake", ACTION_LOOKUP.get("greet"));
        ACTION_LOOKUP.put("hello", ACTION_LOOKUP.get("greet"));

        for (CommandSpec spec : LED_MODES) {
            LED_LOOKUP.put(spec.key, spec);
        }
    }

    public static CommandSpec findAction(String key) {
        if (key == null) return null;
        String normalized = key.trim().toLowerCase(Locale.US).replace('-', '_').replace(' ', '_');
        return ACTION_LOOKUP.get(normalized);
    }

    public static CommandSpec findLed(String mode) {
        if (mode == null) return null;
        String normalized = mode.trim().toLowerCase(Locale.US).replace('-', '_').replace(' ', '_');
        return LED_LOOKUP.get(normalized);
    }

    private DogProtocol() {}
}
