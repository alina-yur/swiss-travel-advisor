package com.example.tools;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.http.client.annotation.Client;
import io.micronaut.serde.annotation.Serdeable;

import java.util.List;

@Client(id = "swiss-transport")
public interface SwissTransportClient {
    @Get("/v1/connections")
    Timetable connections(@QueryValue String from, @QueryValue String to,
                          @Nullable @QueryValue String date, @Nullable @QueryValue String time,
                          @QueryValue int limit);

    @Serdeable.Deserializable
    record Timetable(@Nullable List<Connection> connections) {}

    @Serdeable.Deserializable
    record Connection(Stop from, Stop to, List<String> products, int transfers) {}

    @Serdeable.Deserializable
    record Stop(Station station, @Nullable Long departureTimestamp, @Nullable Long arrivalTimestamp) {}

    @Serdeable.Deserializable
    record Station(String name) {}
}
