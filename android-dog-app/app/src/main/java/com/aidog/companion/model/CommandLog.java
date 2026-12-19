package com.aidog.companion.model;

public class CommandLog {
    public long id;
    public long timestamp;
    public String source; // "chat" | "control" | "macro"
    public String commandName;
    public String hexCode;
    public String modeLabel; // "模拟" | "真机"
    public boolean success;
    public String detail;

    public CommandLog(long id, long timestamp, String source, String commandName, String hexCode,
                      String modeLabel, boolean success, String detail) {
        this.id = id;
        this.timestamp = timestamp;
        this.source = source;
        this.commandName = commandName;
        this.hexCode = hexCode;
        this.modeLabel = modeLabel;
        this.success = success;
        this.detail = detail;
    }
}
