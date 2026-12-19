package com.aidog.companion.logic;

import android.content.Context;
import android.content.SharedPreferences;

public class DogSettings {

    private static final String PREF = "ai_dog_companion_prefs";

    private static final String KEY_DOG_NAME = "dog_name";
    private static final String KEY_OWNER_NAME = "owner_name";
    private static final String KEY_DOG_PERSONA = "dog_persona";
    private static final String KEY_SIM_MODE = "sim_mode";
    private static final String KEY_DOG_IP = "dog_ip";
    private static final String KEY_DOG_PORT = "dog_port";

    private static final String KEY_LLM_BASE_URL = "llm_base_url";
    private static final String KEY_LLM_API_KEY = "YOUR_SECRET_HERE";
    private static final String KEY_LLM_MODEL = "llm_model";

    private static final String KEY_TTS_ENABLED = "tts_enabled";
    private static final String KEY_AUTO_MEMORY = "auto_memory";
    private static final String KEY_AUTO_ACTION = "auto_action";

    private final SharedPreferences sp;

    public DogSettings(Context context) {
        this.sp = context.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public String getDogName() {
        return sp.getString(KEY_DOG_NAME, "小墨");
    }

    public void setDogName(String name) {
        sp.edit().putString(KEY_DOG_NAME, name == null || name.trim().isEmpty() ? "小墨" : name.trim()).apply();
    }

    public String getOwnerName() {
        return sp.getString(KEY_OWNER_NAME, "主人");
    }

    public void setOwnerName(String name) {
        sp.edit().putString(KEY_OWNER_NAME, name == null || name.trim().isEmpty() ? "主人" : name.trim()).apply();
    }

    public String getDogPersona() {
        return sp.getString(KEY_DOG_PERSONA,
                "一只住在书桌上的白色 DIY 机械小狗，性格活泼暖心、偶尔撒娇，能记住主人的习惯，说话简洁自然（每次2~3句话），会配合情绪摇尾巴、打招呼或伸懒腰。");
    }

    public void setDogPersona(String persona) {
        sp.edit().putString(KEY_DOG_PERSONA, persona == null ? "" : persona.trim()).apply();
    }

    public boolean isSimMode() {
        return sp.getBoolean(KEY_SIM_MODE, true);
    }

    public void setSimMode(boolean sim) {
        sp.edit().putBoolean(KEY_SIM_MODE, sim).apply();
    }

    public String getDogIp() {
        return sp.getString(KEY_DOG_IP, "192.168.1.108");
    }

    public void setDogIp(String ip) {
        sp.edit().putString(KEY_DOG_IP, ip == null ? "" : ip.trim()).apply();
    }

    public int getDogPort() {
        return sp.getInt(KEY_DOG_PORT, 8088);
    }

    public void setDogPort(int port) {
        sp.edit().putInt(KEY_DOG_PORT, port <= 0 ? 8088 : port).apply();
    }

    public String getDogBaseUrl() {
        return "http://" + getDogIp() + ":" + getDogPort();
    }

    public String getLlmBaseUrl() {
        return sp.getString(KEY_LLM_BASE_URL, "https://api.deepseek.com/v1");
    }

    public void setLlmBaseUrl(String url) {
        sp.edit().putString(KEY_LLM_BASE_URL, url == null ? "" : url.trim()).apply();
    }

    public String getLlmApiKey() {
        return sp.getString(KEY_LLM_API_KEY, "");
    }

    public void setLlmApiKey(String key) {
        sp.edit().putString(KEY_LLM_API_KEY, key == null ? "" : key.trim()).apply();
    }

    public String getLlmModel() {
        return sp.getString(KEY_LLM_MODEL, "deepseek-chat");
    }

    public void setLlmModel(String model) {
        sp.edit().putString(KEY_LLM_MODEL, model == null || model.trim().isEmpty() ? "deepseek-chat" : model.trim()).apply();
    }

    public boolean isTtsEnabled() {
        return sp.getBoolean(KEY_TTS_ENABLED, true);
    }

    public void setTtsEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_TTS_ENABLED, enabled).apply();
    }

    public boolean isAutoMemoryEnabled() {
        return sp.getBoolean(KEY_AUTO_MEMORY, true);
    }

    public void setAutoMemoryEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_AUTO_MEMORY, enabled).apply();
    }

    public boolean isAutoActionEnabled() {
        return sp.getBoolean(KEY_AUTO_ACTION, true);
    }

    public void setAutoActionEnabled(boolean enabled) {
        sp.edit().putBoolean(KEY_AUTO_ACTION, enabled).apply();
    }
}
