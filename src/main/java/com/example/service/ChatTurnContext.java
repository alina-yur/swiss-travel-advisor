package com.example.service;

import com.example.model.RecommendationCard;
import com.example.model.RecommendationShortlist;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** Search results and wishlist permission for one synchronous agent turn. */
public final class ChatTurnContext {
    public static final ScopedValue<ChatTurnContext> CURRENT = ScopedValue.newInstance();
    private static final int MAX_CARDS = 5;
    private static final Pattern SAVE_REQUEST = Pattern.compile(
        "(?:^|[.!?;]\\s+|\\band\\s+)(?:please\\s+|(?:can|could|would|will) you\\s+(?:please\\s+)?)?"
            + "(?:(?:save|bookmark)\\s+\\S|(?:add|put|place)\\s+.+?\\b(?:wishlist|wish list)\\b)",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern DENIAL = Pattern.compile(
        "\\b(?:don't|do not|never|not)\\s+(?:add|put|place|save|bookmark)\\b", Pattern.CASE_INSENSITIVE);

    private final Map<RecommendationShortlist.Item, RecommendationCard> matches = new LinkedHashMap<>();
    private final boolean wishlistRequested;

    public ChatTurnContext(String message) {
        wishlistRequested = explicitlyRequestsWishlist(message);
    }

    public static boolean explicitlyRequestsWishlist(String message) {
        return SAVE_REQUEST.matcher(message.strip()).find() && !DENIAL.matcher(message).find();
    }

    public static boolean maySaveToWishlist() {
        return CURRENT.isBound() && CURRENT.get().wishlistRequested;
    }

    public static void recordSearchResult(RecommendationCard card) {
        if (CURRENT.isBound()) {
            CURRENT.get().matches.putIfAbsent(new RecommendationShortlist.Item(card.itemType(), card.itemId()), card);
        }
    }

    public List<RecommendationCard> candidates() {
        return List.copyOf(matches.values());
    }

    public List<RecommendationCard> verify(RecommendationShortlist shortlist) {
        if (shortlist == null || shortlist.items() == null) {
            return List.of();
        }
        return shortlist.items().stream()
            .map(matches::get)
            .filter(Objects::nonNull)
            .distinct()
            .limit(MAX_CARDS)
            .toList();
    }
}
