package com.example.malodyreplaygen;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

public class MalodyParser {
    private static class BpmChange {
        double beat;
        double bpm;
        BpmChange(double beat, double bpm) { this.beat = beat; this.bpm = bpm; }
    }

    public static Object[] parse(InputStream inputStream) {
        List<Note> notes = new ArrayList<>();
        MapInfo info = new MapInfo();
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            
            String jsonStr = sb.toString();
            int startIndex = jsonStr.indexOf("{");
            if (startIndex == -1) return new Object[]{notes, info};
            jsonStr = jsonStr.substring(startIndex);

            JSONObject root = new JSONObject(jsonStr);
            
            if (root.has("meta")) {
                JSONObject meta = root.getJSONObject("meta");
                if (meta.has("creator")) info.artist = meta.getString("creator");
                if (meta.has("version")) info.version = meta.getString("version");
                if (meta.has("song")) {
                    JSONObject song = meta.getJSONObject("song");
                    if (song.has("title")) info.title = song.getString("title");
                }
            }

            List<BpmChange> bpmChanges = new ArrayList<>();
            if (root.has("time")) {
                JSONArray timeArr = root.getJSONArray("time");
                for (int i = 0; i < timeArr.length(); i++) {
                    JSONObject tObj = timeArr.getJSONObject(i);
                    double bpm = tObj.getDouble("bpm");
                    JSONArray beatArr = tObj.getJSONArray("beat");
                    double beat = beatArr.getInt(0) + (double)beatArr.getInt(1) / beatArr.getInt(2);
                    bpmChanges.add(new BpmChange(beat, bpm));
                }
            }
            bpmChanges.sort((a, b) -> Double.compare(a.beat, b.beat));

            JSONArray noteArray = root.getJSONArray("note");
            for (int i = 0; i < noteArray.length(); i++) {
                JSONObject obj = noteArray.getJSONObject(i);
                if (obj.has("sound")) continue; // 跳过 BGM
                if (!obj.has("column")) continue; 
                
                Note note = new Note();
                note.column = obj.getInt("column");
                
                JSONArray beat = obj.getJSONArray("beat");
                double beatPos = beat.getInt(0) + (double) beat.getInt(1) / beat.getInt(2);
                // 回归纯粹：直接使用 beat 换算时间，引擎会自动对齐 offset
                note.time = beatToMs(beatPos, bpmChanges);
                
                if (obj.has("endbeat")) {
                    JSONArray endBeat = obj.getJSONArray("endbeat");
                    double endBeatPos = endBeat.getInt(0) + (double) endBeat.getInt(1) / endBeat.getInt(2);
                    note.endTime = beatToMs(endBeatPos, bpmChanges);
                } else {
                    note.endTime = 0;
                }
                notes.add(note);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new Object[]{notes, info};
    }

    private static long beatToMs(double targetBeat, List<BpmChange> bpmChanges) {
        double totalMs = 0;
        double currentBeat = 0;
        double currentBpm = 120;

        for (BpmChange change : bpmChanges) {
            if (change.beat > targetBeat) break; 
            double beatDelta = change.beat - currentBeat;
            totalMs += beatDelta * (60000.0 / currentBpm);
            currentBeat = change.beat;
            currentBpm = change.bpm;
        }
        double remainingBeat = targetBeat - currentBeat;
        totalMs += remainingBeat * (60000.0 / currentBpm);
        return (long) totalMs;
    }
}