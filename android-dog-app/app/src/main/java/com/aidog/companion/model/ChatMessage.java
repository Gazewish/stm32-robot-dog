package com.aidog.companion.model;

public class ChatMessage {
    public long id;
    public String role; // "user" | "assistant"
    public String content;
    public String actionTag; // e.g. "wag_tail · 摇尾巴"
    public String memoryTag; // e.g. "已记住：主人喜欢喝拿铁"
    public long createdAt;

    public ChatMessage(long id, String role, String content, String actionTag, String memoryTag, long createdAt) {
        this.id = id;
        this.role = role;
        this.content = content;
        this.actionTag = actionTag;
        this.memoryTag = memoryTag;
        this.createdAt = createdAt;
    }
}
