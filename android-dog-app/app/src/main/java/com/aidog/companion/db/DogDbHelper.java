package com.aidog.companion.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.aidog.companion.model.ChatMessage;
import com.aidog.companion.model.CommandLog;
import com.aidog.companion.model.DogMemory;

import java.util.ArrayList;
import java.util.List;

/**
 * 独立智能机器小狗本地数据库：持久化对话历史、长期记忆库、硬件指令日志。
 */
public class DogDbHelper extends SQLiteOpenHelper {

    private static final String DB_NAME = "ai_dog_companion.db";
    private static final int DB_VERSION = 1;

    private static volatile DogDbHelper instance;

    public static DogDbHelper getInstance(Context context) {
        if (instance == null) {
            synchronized (DogDbHelper.class) {
                if (instance == null) {
                    instance = new DogDbHelper(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private DogDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE chat_message (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "role TEXT NOT NULL," +
                "content TEXT NOT NULL," +
                "action_tag TEXT," +
                "memory_tag TEXT," +
                "created_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE dog_memory (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "category TEXT NOT NULL," +
                "content TEXT NOT NULL," +
                "importance INTEGER NOT NULL DEFAULT 2," +
                "source TEXT NOT NULL DEFAULT 'auto'," +
                "created_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE command_log (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT," +
                "timestamp INTEGER NOT NULL," +
                "source TEXT NOT NULL," +
                "command_name TEXT NOT NULL," +
                "hex_code TEXT NOT NULL," +
                "mode_label TEXT NOT NULL," +
                "success INTEGER NOT NULL," +
                "detail TEXT)");

        long now = System.currentTimeMillis();
        // 初始长期记忆种子
        insertSeedMemory(db, "profile", "我是主人的 DIY STM32 + ESP32-S3 桌面智能机器小狗，喜欢边聊天边做动作。", 3, "manual", now - 3000);
        insertSeedMemory(db, "habit", "聊天时可以随时对我说“记住我……”，我会自动存入长期记忆库。", 2, "manual", now - 2000);

        // 欢迎对话
        ContentValues cv = new ContentValues();
        cv.put("role", "assistant");
        cv.put("content", "汪！主人你好呀～我是你的桌面 AI 机器小狗！你可以直接和我聊天、让我记住你的习惯，或者叫我打招呼、摇尾巴、向前跳、开呼吸灯。没接真机前默认开启「模拟模式」，随时都能玩～");
        cv.put("action_tag", "打招呼 (0x43)");
        cv.put("memory_tag", "");
        cv.put("created_at", now);
        db.insert("chat_message", null, cv);
    }

    private void insertSeedMemory(SQLiteDatabase db, String cat, String content, int imp, String source, long ts) {
        ContentValues cv = new ContentValues();
        cv.put("category", cat);
        cv.put("content", content);
        cv.put("importance", imp);
        cv.put("source", source);
        cv.put("created_at", ts);
        db.insert("dog_memory", null, cv);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 后续版本增量迁移
    }

    // ==================== Chat ====================

    public synchronized long addMessage(String role, String content, String actionTag, String memoryTag) {
        ContentValues cv = new ContentValues();
        cv.put("role", role);
        cv.put("content", content);
        cv.put("action_tag", actionTag == null ? "" : actionTag);
        cv.put("memory_tag", memoryTag == null ? "" : memoryTag);
        cv.put("created_at", System.currentTimeMillis());
        return getWritableDatabase().insert("chat_message", null, cv);
    }

    public synchronized List<ChatMessage> getRecentMessages(int limit) {
        List<ChatMessage> reversed = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, role, content, action_tag, memory_tag, created_at FROM chat_message ORDER BY id DESC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                reversed.add(new ChatMessage(
                        c.getLong(0), c.getString(1), c.getString(2),
                        c.getString(3), c.getString(4), c.getLong(5)));
            }
        }
        List<ChatMessage> result = new ArrayList<>(reversed.size());
        for (int i = reversed.size() - 1; i >= 0; i--) {
            result.add(reversed.get(i));
        }
        return result;
    }

    public synchronized void clearMessages() {
        getWritableDatabase().delete("chat_message", null, null);
    }

    // ==================== Long-term Memory ====================

    public synchronized long addMemory(String category, String content, int importance, String source) {
        if (content == null || content.trim().isEmpty()) return -1;
        String clean = content.trim();
        // 去重：避免完全相同记忆重复写入
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id FROM dog_memory WHERE content = ? LIMIT 1", new String[]{clean})) {
            if (c.moveToFirst()) {
                return c.getLong(0);
            }
        }
        ContentValues cv = new ContentValues();
        cv.put("category", category == null ? "moment" : category);
        cv.put("content", clean);
        cv.put("importance", Math.max(1, Math.min(3, importance)));
        cv.put("source", source == null ? "auto" : source);
        cv.put("created_at", System.currentTimeMillis());
        return getWritableDatabase().insert("dog_memory", null, cv);
    }

    public synchronized List<DogMemory> getMemories(String categoryFilter) {
        List<DogMemory> list = new ArrayList<>();
        String sql;
        String[] args;
        if (categoryFilter == null || categoryFilter.isEmpty() || "all".equals(categoryFilter)) {
            sql = "SELECT id, category, content, importance, source, created_at FROM dog_memory ORDER BY importance DESC, created_at DESC";
            args = null;
        } else {
            sql = "SELECT id, category, content, importance, source, created_at FROM dog_memory WHERE category = ? ORDER BY importance DESC, created_at DESC";
            args = new String[]{categoryFilter};
        }
        try (Cursor c = getReadableDatabase().rawQuery(sql, args)) {
            while (c.moveToNext()) {
                list.add(new DogMemory(
                        c.getLong(0), c.getString(1), c.getString(2),
                        c.getInt(3), c.getString(4), c.getLong(5)));
            }
        }
        return list;
    }

    public synchronized List<DogMemory> getTopMemoriesForPrompt(int limit) {
        List<DogMemory> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, category, content, importance, source, created_at FROM dog_memory ORDER BY importance DESC, created_at DESC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                list.add(new DogMemory(
                        c.getLong(0), c.getString(1), c.getString(2),
                        c.getInt(3), c.getString(4), c.getLong(5)));
            }
        }
        return list;
    }

    public synchronized void updateMemory(long id, String category, String content, int importance) {
        ContentValues cv = new ContentValues();
        cv.put("category", category);
        cv.put("content", content.trim());
        cv.put("importance", Math.max(1, Math.min(3, importance)));
        getWritableDatabase().update("dog_memory", cv, "id = ?", new String[]{String.valueOf(id)});
    }

    public synchronized void deleteMemory(long id) {
        getWritableDatabase().delete("dog_memory", "id = ?", new String[]{String.valueOf(id)});
    }

    public synchronized int countMemories() {
        try (Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM dog_memory", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    // ==================== Command Logs ====================

    public synchronized void addCommandLog(String source, String commandName, String hexCode,
                                           String modeLabel, boolean success, String detail) {
        ContentValues cv = new ContentValues();
        cv.put("timestamp", System.currentTimeMillis());
        cv.put("source", source);
        cv.put("command_name", commandName);
        cv.put("hex_code", hexCode);
        cv.put("mode_label", modeLabel);
        cv.put("success", success ? 1 : 0);
        cv.put("detail", detail == null ? "" : detail);
        getWritableDatabase().insert("command_log", null, cv);
        // 保留最近 120 条
        getWritableDatabase().execSQL(
                "DELETE FROM command_log WHERE id NOT IN (SELECT id FROM command_log ORDER BY id DESC LIMIT 120)");
    }

    public synchronized List<CommandLog> getRecentLogs(int limit) {
        List<CommandLog> list = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, timestamp, source, command_name, hex_code, mode_label, success, detail FROM command_log ORDER BY id DESC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                list.add(new CommandLog(
                        c.getLong(0), c.getLong(1), c.getString(2), c.getString(3),
                        c.getString(4), c.getString(5), c.getInt(6) == 1, c.getString(7)));
            }
        }
        return list;
    }

    public synchronized void clearLogs() {
        getWritableDatabase().delete("command_log", null, null);
    }
}
