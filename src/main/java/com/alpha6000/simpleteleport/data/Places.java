package com.alpha6000.simpleteleport.data;

import com.alpha6000.simpleteleport.util.Locations;
import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

/** The lobby and the event location, both set by admins and open to everyone. */
public final class Places {
    public static final int MAX_EVENT_DAYS = 60;

    /** An event location, open through {@code lastDay} (server time zone). */
    public record EventSpot(String name, Location location, LocalDate lastDay) {
    }

    private final DataStore store;
    /** Told after the lobby or the event changed; the wiki page listens. */
    private Runnable onChange = () -> {
    };

    public Places(DataStore store) {
        this.store = store;
    }

    public void setOnChange(Runnable onChange) {
        this.onChange = onChange;
    }

    private FileConfiguration data() {
        return store.config();
    }

    // ---- Lobby

    /** The lobby set with /stp admin lobby, or null if unset or its world is not loaded. */
    public Location lobby() {
        try {
            Location lobby = data().getLocation("lobby");
            return lobby != null && lobby.getWorld() != null ? lobby : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Sets the lobby (block centre, facing tidied) and returns where it ended up. */
    public Location setLobby(Location location) {
        Location lobby = Locations.tidy(location);
        data().set("lobby", lobby);
        store.save();
        onChange.run();
        return lobby;
    }

    // ---- Event location: open until the end of its last day

    /** The event if one is set, its world is loaded and its last day has not passed. */
    public EventSpot activeEvent() {
        EventSpot event = storedEvent();
        return event != null && !LocalDate.now().isAfter(event.lastDay()) ? event : null;
    }

    /** The stored event even if it has expired (null if none or unreadable). */
    public EventSpot storedEvent() {
        try {
            Location location = data().getLocation("event.location");
            String until = data().getString("event.until");
            if (location == null || location.getWorld() == null || until == null) {
                return null;
            }
            return new EventSpot(data().getString("event.name", "イベント"), location, LocalDate.parse(until));
        } catch (IllegalArgumentException | DateTimeParseException exception) {
            return null;
        }
    }

    /** Sets the event at the location, open for {@code days} days counting today. */
    public EventSpot setEvent(String name, Location location, int days) {
        LocalDate lastDay = LocalDate.now().plusDays(Math.max(1, Math.min(MAX_EVENT_DAYS, days)) - 1L);
        Location tidy = Locations.tidy(location);
        String label = name == null || name.isBlank() ? "イベント" : name.trim();
        data().set("event.name", label);
        data().set("event.location", tidy);
        data().set("event.until", lastDay.toString());
        store.save();
        onChange.run();
        return new EventSpot(label, tidy, lastDay);
    }

    public void clearEvent() {
        data().set("event", null);
        store.save();
        onChange.run();
    }

    /** "12月9日" */
    public static String formatDay(LocalDate day) {
        return day.getMonthValue() + "月" + day.getDayOfMonth() + "日";
    }
}
