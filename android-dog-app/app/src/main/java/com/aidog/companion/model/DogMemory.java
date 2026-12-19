package com.aidog.companion.model;

public class DogMemory {
    public long id;
    public String category; // "profile" | "habit" | "event" | "moment"
    public String content;
    public int importance; // 1..3 (3 = pinned/high)
    public String source; // "auto" | "manual"
    public long createdAt;

    public DogMemory(long id, String category, String content, int importance, String source, long createdAt) {
        this.id = id;
        this.category = category;
        this.content = content;
        this.importance = importance;
        this.source = source;
        this.createdAt = createdAt;
    }

    public String categoryLabel() {
        switch (category) {
            case "profile": return "主人画像";
            case "habit": return "偏好习惯";
            case "event": return "重要事项";
            default: return "互动回忆";
        }
    }
}
