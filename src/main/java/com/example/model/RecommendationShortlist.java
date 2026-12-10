package com.example.model;

import io.micronaut.jsonschema.JsonSchema;

import java.util.List;

/**
 * An ordered selection of catalog references.
 *
 * @param items Up to five items from the supplied candidates, in recommendation order.
 */
@JsonSchema
public record RecommendationShortlist(List<Item> items) {
    /**
     * A reference to a single candidate.
     *
     * @param itemType The candidate type, exactly destination, hotel, or activity.
     * @param itemId The candidate's numeric catalog ID.
     */
    public record Item(String itemType, Long itemId) {}
}
