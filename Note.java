package com.example.malodyreplaygen;

public class Note {
    public int column;   // 轨道
    public long time;    // 按下时间
    public long endTime; // 松开时间（如果是长条，否则为 0）
}