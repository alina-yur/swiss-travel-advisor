package com.example.model;

import io.micronaut.core.annotation.Nullable;
import io.micronaut.serde.annotation.Serdeable;

@Serdeable
public record RecommendationCard(
    String itemType,
    long itemId,
    String name,
    String description,
    @Nullable String region,
    @Nullable Double pricePerNight,
    @Nullable String season
) {}
