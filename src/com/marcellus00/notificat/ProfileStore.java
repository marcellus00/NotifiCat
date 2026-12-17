package com.marcellus00.notificat;

import android.content.SharedPreferences;
import android.net.Uri;
import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class ProfileStore {
    static final class Profile {
        final String name;
        final ChannelSettings settings;

        Profile(String name, ChannelSettings settings) {
            this.name = name;
            this.settings = settings;
        }
    }

    private final SharedPreferences preferences;

    ProfileStore(SharedPreferences preferences) {
        this.preferences = preferences;
    }

    List<Profile> list() {
        List<Profile> profiles = new ArrayList<>();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            if (!(entry.getValue() instanceof String)) continue;
            try {
                JSONObject data = new JSONObject((String) entry.getValue());
                JSONArray values = data.getJSONArray("choices");
                if (values.length() != 8) continue;
                int[] choices = new int[values.length()];
                for (int index = 0; index < choices.length; index++) choices[index] = values.getInt(index);
                boolean changeSound = data.getBoolean("changeSound");
                Uri sound = data.isNull("sound") ? null : Uri.parse(data.getString("sound"));
                ChannelSettings settings = new ChannelSettings(choices, changeSound, sound);
                if (!settings.conflicts()) profiles.add(new Profile(entry.getKey(), settings));
            } catch (JSONException | IllegalArgumentException ignored) {
                // An invalid entry must not prevent access to other profiles.
            }
        }
        Collator collator = Collator.getInstance();
        profiles.sort((first, second) -> collator.compare(first.name, second.name));
        return profiles;
    }

    boolean contains(String name) {
        return preferences.contains(name);
    }

    boolean save(String name, ChannelSettings settings) {
        try {
            JSONArray values = new JSONArray();
            for (int choice : settings.choices()) values.put(choice);
            JSONObject data = new JSONObject()
                    .put("choices", values)
                    .put("changeSound", settings.changeSound)
                    .put("sound", settings.sound == null ? JSONObject.NULL : settings.sound.toString());
            return preferences.edit().putString(name, data.toString()).commit();
        } catch (JSONException error) {
            return false;
        }
    }

    boolean remove(String name) {
        return preferences.edit().remove(name).commit();
    }
}
