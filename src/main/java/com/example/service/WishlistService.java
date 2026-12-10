package com.example.service;

import com.example.entity.ActivityEntity;
import com.example.entity.DestinationEntity;
import com.example.entity.HotelEntity;
import com.example.model.WishlistItem;
import com.example.repository.ActivityRepository;
import com.example.repository.DestinationRepository;
import com.example.repository.HotelRepository;
import com.example.repository.WishlistRepository;
import jakarta.inject.Singleton;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Singleton
public class WishlistService {
    private final DestinationRepository destinations;
    private final HotelRepository hotels;
    private final ActivityRepository activities;
    private final WishlistRepository wishlist;

    public WishlistService(DestinationRepository destinations, HotelRepository hotels,
                           ActivityRepository activities, WishlistRepository wishlist) {
        this.destinations = destinations;
        this.hotels = hotels;
        this.activities = activities;
        this.wishlist = wishlist;
    }

    public Optional<WishlistItem> findCatalogItem(String itemType, Long itemId) {
        if (itemType == null || itemId == null || itemId <= 0) {
            return Optional.empty();
        }
        String type = itemType.toLowerCase(Locale.ROOT);
        Optional<String> name = switch (type) {
            case "destination" -> destinations.findById(itemId).map(DestinationEntity::name);
            case "hotel" -> hotels.findById(itemId).map(HotelEntity::name);
            case "activity" -> activities.findById(itemId).map(ActivityEntity::name);
            default -> Optional.empty();
        };
        return name.map(value -> new WishlistItem(null, type, itemId, value, null));
    }

    public boolean save(String conversationId, WishlistItem item) {
        return wishlist.save(conversationId, item);
    }

    public List<WishlistItem> findAll(String conversationId) {
        return wishlist.findAll(conversationId);
    }
}
