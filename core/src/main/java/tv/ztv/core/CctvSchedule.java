package tv.ztv.core;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** CCTV's public programme guide uses seconds and channel-specific keys. */
final class CctvSchedule {
    private CctvSchedule() {}

    static Map<String, ProgramGuide> parse(String date, String body) throws JSONException {
        JSONObject data = new JSONObject(body).getJSONObject("data");
        Map<String, ProgramGuide> result = new LinkedHashMap<>();
        for (Channel channel : Channel.ALL) {
            if (!channel.isCctv()) continue;
            JSONObject station = data.optJSONObject(channel.code);
            JSONArray items = station == null ? null : station.optJSONArray("list");
            if (items == null) continue;
            List<ProgramGuide.Program> programs = new ArrayList<>(items.length());
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null || item.isNull("title")) continue;
                long start = item.optLong("startTime", -1);
                long end = item.optLong("endTime", -1);
                if (start <= 0 || start > Long.MAX_VALUE / 1000 || end > Long.MAX_VALUE / 1000
                        || end < start || end - start > 86_400) continue;
                programs.add(new ProgramGuide.Program(item.optString("title", ""),
                        start * 1000, (end - start) * 1000));
            }
            ProgramGuide guide = new ProgramGuide(date, programs);
            // A partial outage must not poison other channels or replace a valid cached day.
            if (!guide.programs.isEmpty() || items.length() == 0) result.put(channel.code, guide);
        }
        if (result.isEmpty()) throw new JSONException("No matching CCTV schedule");
        return result;
    }
}
