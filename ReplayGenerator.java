package com.example.malodyreplaygen;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

public class ReplayGenerator {

    private static final String MR_HEADER      = "mr format head";
    private static final String MR_DATA_HEADER = "mr data";
    private static final byte[] MALODY_VERSION = {0x07, 0x03, 0x04, 0x00};
    // 回退：写死为 Auto 模式 (1)
    private static final int    MOD_AUTO       = 1;

    private static final int GLOBAL_DELAY_MS = 0; 

    public static int judgeLevelToCode(JudgeLevel level) {
        switch (level) {
            case A: return 0;
            case B: return 1;
            case C: return 2; // C 判
            case D: return 3;
            case E: return 4;
            default: return 2;
        }
    }

    public enum JudgeLevel { A, B, C, D, E }
    private enum Judgment { BEST, COOL, GOOD, MISS }

    public static String generateFromScratch(InputStream mapStream, OutputStream output)
            throws Exception {
        return generateFromScratch(mapStream, output, 1.0, 0, 0, 0, JudgeLevel.C);
    }

    public static String generateFromScratch(
            InputStream mapStream, OutputStream output,
            double bestRate, double coolRate, double goodRate, double missRate)
            throws Exception {
        return generateFromScratch(mapStream, output, bestRate, coolRate, goodRate, missRate, JudgeLevel.C);
    }

    public static String generateFromScratch(
            InputStream mapStream, OutputStream output,
            double bestRate, double coolRate, double goodRate, double missRate,
            JudgeLevel judgeLevel) throws Exception {

        if (bestRate < 0 || coolRate < 0 || goodRate < 0 || missRate < 0) {
            throw new IllegalArgumentException("判定占比不能为负");
        }
        double sum = bestRate + coolRate + goodRate + missRate;
        if (sum <= 0) throw new IllegalArgumentException("四个占比之和必须大于 0");

        double rBest = bestRate / sum;
        double rCool = coolRate / sum;
        double rGood = goodRate / sum;
        double rMiss = missRate / sum;

        int judgeCode = judgeLevelToCode(judgeLevel);

        byte[] mapBytes = readAll(mapStream);
        MessageDigest md = MessageDigest.getInstance("MD5");
        StringBuilder md5 = new StringBuilder(32);
        for (byte b : md.digest(mapBytes)) md5.append(String.format("%02x", b));

        Object[] parsed = MalodyParser.parse(new java.io.ByteArrayInputStream(mapBytes));
        @SuppressWarnings("unchecked")
        List<Note> notes = (List<Note>) parsed[0];
        MapInfo info = (MapInfo) parsed[1];
        if (notes.isEmpty()) return "错误：解析谱面无音符";

        Collections.sort(notes, (a, b) -> {
            int c = Long.compare(a.time, b.time);
            return c != 0 ? c : Integer.compare(a.column, b.column);
        });

        int totalNotes = notes.size();
        int targetBest = (int) Math.round(totalNotes * rBest);
        int targetCool = (int) Math.round(totalNotes * rCool);
        int targetGood = (int) Math.round(totalNotes * rGood);
        int targetMiss = totalNotes - targetBest - targetCool - targetGood;
        if (targetMiss < 0) {
            int adjust = -targetMiss;
            targetMiss = 0;
            while (adjust > 0 && targetGood > 0) { targetGood--; adjust--; }
            while (adjust > 0 && targetCool > 0) { targetCool--; adjust--; }
            while (adjust > 0 && targetBest > 0) { targetBest--; adjust--; }
        }

        Random rnd = new Random();
        Map<Note, Judgment> assignedJudgments = new HashMap<>();

        Map<Long, List<Note>> buckets = new TreeMap<>();
        for (Note n : notes) {
            long bucketId = n.time / 3000L; 
            buckets.computeIfAbsent(bucketId, k -> new ArrayList<>()).add(n);
        }

        double averageDensity = (double) totalNotes / Math.max(1, buckets.size());
        double threshold = averageDensity * 3.0 / 5.0;

        List<List<Note>> activeBuckets = new ArrayList<>();
        int activeNotesCount = 0;

        for (List<Note> bNotes : buckets.values()) {
            int size = bNotes.size();
            if (size >= threshold) {
                activeBuckets.add(bNotes);
                activeNotesCount += size;
            } else {
                for (Note n : bNotes) {
                    assignedJudgments.put(n, Judgment.BEST);
                }
            }
        }

        if (activeBuckets.isEmpty() && !buckets.isEmpty()) {
            List<Note> first = buckets.values().iterator().next();
            activeBuckets.add(first);
            activeNotesCount += first.size();
        }

        int remainActiveNotes = activeNotesCount;
        int remainCool = targetCool;
        int remainGood = targetGood;
        int remainMiss = targetMiss;

        for (int i = 0; i < activeBuckets.size(); i++) {
            List<Note> bNotes = activeBuckets.get(i);
            int size = bNotes.size();
            int bCool, bGood, bMiss;

            if (i == activeBuckets.size() - 1 || remainActiveNotes == size) {
                bCool = remainCool; bGood = remainGood; bMiss = remainMiss;
            } else {
                bCool = (int) Math.round((double) size * remainCool / remainActiveNotes);
                bGood = (int) Math.round((double) size * remainGood / remainActiveNotes);
                bMiss = (int) Math.round((double) size * remainMiss / remainActiveNotes);
            }

            if (bCool > size) { bCool = size; }
            if (bCool + bGood > size) { bGood = size - bCool; }
            if (bCool + bGood + bMiss > size) { bMiss = size - bCool - bGood; }

            remainCool -= bCool; remainGood -= bGood; remainMiss -= bMiss;
            remainActiveNotes -= size;

            int bBest = size - bCool - bGood - bMiss;
            List<Judgment> pool = new ArrayList<>(size);
            for (int j = 0; j < bBest; j++) pool.add(Judgment.BEST);
            for (int j = 0; j < bCool; j++) pool.add(Judgment.COOL);
            for (int j = 0; j < bGood; j++) pool.add(Judgment.GOOD);
            for (int j = 0; j < bMiss; j++) pool.add(Judgment.MISS);
            Collections.shuffle(pool, rnd);

            for (int j = 0; j < size; j++) {
                assignedJudgments.put(bNotes.get(j), pool.get(j));
            }
        }

        List<Ev> events = new ArrayList<>(totalNotes * 2);
        int actualBest = 0, actualCool = 0, actualGood = 0, actualMiss = 0;

        for (Note n : notes) {
            Judgment j = assignedJudgments.getOrDefault(n, Judgment.BEST);
            int offset = randomOffsetForSingle(j, rnd);

            switch (j) {
                case BEST: actualBest++; break;
                case COOL: actualCool++; break;
                case GOOD: actualGood++; break;
                case MISS: actualMiss++; break;
            }

            long press = Math.max(0L, n.time + offset + GLOBAL_DELAY_MS);
            long release = (n.endTime > 0)
                    ? Math.max(press + 1L, n.endTime + offset + GLOBAL_DELAY_MS)
                    : press;

            events.add(new Ev((int) press, 1, n.column));
            events.add(new Ev((int) release, 2, n.column));
        }

        events.sort((a, b) -> {
            int c = Integer.compare(a.time, b.time);
            if (c != 0) return c;
            c = Integer.compare(a.event, b.event);
            if (c != 0) return c;
            return Integer.compare(a.column, b.column);
        });

        ByteArrayOutputStream out = new ByteArrayOutputStream(1024 + events.size() * 6);
        writeString(out, MR_HEADER);
        out.write(MALODY_VERSION);
        writeString(out, md5.toString());
        writeString(out, safe(info.version));
        writeString(out, safe(info.title));
        writeString(out, safe(info.artist));

        writeI32(out, totalNotes * 2000);
        writeI32(out, totalNotes);
        writeI32(out, actualBest);
        writeI32(out, actualCool);
        writeI32(out, actualGood);
        writeI32(out, actualMiss);

        writeBytes(out, new byte[]{0, 0, 0, 0});
        
        // 回退：写死 Auto Mod
        writeI32(out, MOD_AUTO); 
        
        writeI32(out, judgeCode);

        writeString(out, MR_DATA_HEADER);
        out.write(MALODY_VERSION);
        writeI32(out, events.size() + 1);
        writeBytes(out, new byte[]{0});
        writeI32(out, (int) (System.currentTimeMillis() / 1000));
        writeBytes(out, new byte[]{0, 0, 0, 0});

        for (Ev e : events) {
            writeI32(out, e.time);
            out.write(e.event & 0xFF);
            out.write(e.column & 0xFF);
        }

        out.writeTo(output);

        return String.format(
                "回放生成成功：%s [%s]%n" +
                "判定等级：%s 判%n" +
                "总音符 %d，事件 %d 条%n" +
                "请求比例：Best=%.2f%%  Cool=%.2f%%  Good=%.2f%%  Miss=%.2f%%%n" +
                "实际判定：Best=%d  Cool=%d  Good=%d  Miss=%d%n" +
                "密度过滤：休息段（低于平均密度 3/5）已强制全 P",
                info.title, info.version, judgeLevel.name(),
                totalNotes, events.size(),
                rBest * 100, rCool * 100, rGood * 100, rMiss * 100,
                actualBest, actualCool, actualGood, actualMiss);
    }

    private static int randomOffsetForSingle(Judgment j, Random rnd) {
        switch (j) {
            case BEST: return -(5 + rnd.nextInt(4)); 
            case COOL: return -(47 + rnd.nextInt(5)); 
            case GOOD: return -(118 + rnd.nextInt(5));
            case MISS: return -(220 + rnd.nextInt(31));
            default: return 0;
        }
    }

    private static void writeString(ByteArrayOutputStream out, String v) {
        byte[] b = (v == null ? "" : v).getBytes(StandardCharsets.UTF_8);
        writeI32(out, b.length);
        out.write(b, 0, b.length);
    }

    private static void writeI32(ByteArrayOutputStream out, int v) {
        out.write(v & 0xFF); out.write((v >>> 8) & 0xFF);
        out.write((v >>> 16) & 0xFF); out.write((v >>> 24) & 0xFF);
    }

    private static void writeBytes(ByteArrayOutputStream out, byte[] b) {
        out.write(b, 0, b.length);
    }

    private static String safe(String s) { return s == null ? "" : s; }

    private static byte[] readAll(InputStream is) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = is.read(buf)) != -1) baos.write(buf, 0, n);
        return baos.toByteArray();
    }

    private static final class Ev {
        final int time, event, column;
        Ev(int t, int e, int c) { time = t; event = e; column = c; }
    }
}