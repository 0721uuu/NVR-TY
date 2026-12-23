package com.example.malodyreplaygen;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

public class OsuParser {
    public static Object[] parse(InputStream inputStream) {
        List<Note> notes = new ArrayList<>();
        MapInfo info = new MapInfo();
        try {
            BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
            String line;
            boolean isHitObjects = false;

            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("//")) continue;

                if (line.startsWith("Title:")) info.title = line.substring(6).trim();
                if (line.startsWith("Artist:")) info.artist = line.substring(7).trim();
                if (line.startsWith("Version:")) info.version = line.substring(8).trim();
                if (line.startsWith("CircleSize:")) {
                    try { info.keyCount = (int) Double.parseDouble(line.substring(11).trim()); } catch (Exception ignored) {}
                }

                if (line.equals("[HitObjects]")) {
                    isHitObjects = true;
                    continue;
                }

                if (isHitObjects) {
                    String[] parts = line.split(",");
                    if (parts.length >= 3) {
                        try {
                            int x = Integer.parseInt(parts[0]);
                            long time = Long.parseLong(parts[2]);
                            int column = x / 128;
                            if (column > 3) column = 3;
                            if (column < 0) column = 0;

                            Note note = new Note();
                            note.column = column;
                            note.time = time;
                            notes.add(note);
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new Object[]{notes, info};
    }
}