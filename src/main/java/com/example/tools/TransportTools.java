package com.example.tools;

import com.example.observability.AiObservability;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import io.micronaut.http.client.exceptions.HttpClientException;
import jakarta.inject.Singleton;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Singleton
public class TransportTools {
    private static final ZoneId SWISS_TIME = ZoneId.of("Europe/Zurich");
    private static final DateTimeFormatter TIMETABLE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm z", Locale.ROOT);
    private static final DateTimeFormatter REQUEST_TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    private static final int LIMIT = 3;

    private final SwissTransportClient client;
    private final AiObservability observability;

    public TransportTools(SwissTransportClient client, AiObservability observability) {
        this.client = client;
        this.observability = observability;
    }

    @Tool("Look up upcoming Swiss public transport connections, including trains, from one station or town to another.")
    public String findTransportConnections(
        @P("Origin station or town") String from,
        @P("Destination station or town") String to,
        @P(value = "Departure date: YYYY-MM-DD, today, or tomorrow. Omit for today.", required = false) String date,
        @P(value = "Departure time in Swiss local time (HH:mm). Omit for the next departures, or midnight on another date.", required = false) String time
    ) {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("from", from);
        parameters.put("to", to);
        parameters.put("date", date);
        parameters.put("time", time);
        try {
            return observability.traceTool("findTransportConnections", parameters, () -> lookup(from, to, date, time));
        } catch (HttpClientException error) {
            return "The Swiss public transport timetable is unavailable. Try again shortly.";
        }
    }

    private String lookup(String from, String to, String date, String time) {
        if (from == null || from.isBlank() || to == null || to.isBlank()) {
            return "Both an origin and a destination are required for a timetable lookup.";
        }

        LocalDate today = LocalDate.now(SWISS_TIME);
        LocalDate departureDate;
        String departureTime;
        try {
            departureDate = switch (date == null ? "" : date.strip().toLowerCase(Locale.ROOT)) {
                case "", "today" -> today;
                case "tomorrow" -> today.plusDays(1);
                default -> LocalDate.parse(date.strip());
            };
            departureTime = time == null || time.isBlank()
                ? (departureDate.equals(today) ? LocalTime.now(SWISS_TIME).format(REQUEST_TIME) : "00:00")
                : LocalTime.parse(time.strip()).format(REQUEST_TIME);
        } catch (DateTimeParseException error) {
            return "Use a departure date in YYYY-MM-DD format and a time in HH:mm format.";
        }

        SwissTransportClient.Timetable timetable =
            client.connections(from.strip(), to.strip(), departureDate.toString(), departureTime, LIMIT);
        List<String> connections = timetable == null || timetable.connections() == null ? List.of()
            : timetable.connections().stream()
                .filter(connection -> connection.from().departureTimestamp() != null
                    && connection.to().arrivalTimestamp() != null)
                .limit(LIMIT)
                .map(this::formatConnection)
                .toList();
        return connections.isEmpty() ? "No Swiss public transport connections were found for that request."
            : "Swiss public transport connections (source: transport.opendata.ch, times in Europe/Zurich):\n"
                + String.join("\n", connections);
    }

    private String formatConnection(SwissTransportClient.Connection connection) {
        return "- %s %s → %s %s (%s; transfers: %d)".formatted(
            connection.from().station().name(), formatTime(connection.from().departureTimestamp()),
            connection.to().station().name(), formatTime(connection.to().arrivalTimestamp()),
            String.join(", ", connection.products()), connection.transfers());
    }

    private static String formatTime(long timestamp) {
        return Instant.ofEpochSecond(timestamp).atZone(SWISS_TIME).format(TIMETABLE_TIME);
    }
}
