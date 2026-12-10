package com.example.controller;

import com.example.model.WishlistItem;
import com.example.service.WishlistService;
import io.micronaut.http.HttpResponse;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.http.exceptions.HttpStatusException;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.serde.annotation.Serdeable;

import java.util.List;

@Controller("/api")
@ExecuteOn(TaskExecutors.BLOCKING)
public class WishlistController {
    private final WishlistService wishlist;

    public WishlistController(WishlistService wishlist) {
        this.wishlist = wishlist;
    }

    @Get("/wishlist")
    public List<WishlistItem> getWishlist(@Nullable @QueryValue String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return List.of();
        }
        return wishlist.findAll(conversationId);
    }

    @Post("/wishlist")
    public HttpResponse<?> save(@Body SaveRequest request) {
        String conversationId = ChatController.requireConversationId(request.conversationId());
        WishlistItem item = wishlist.findCatalogItem(request.itemType(), request.itemId())
            .orElseThrow(() -> new HttpStatusException(HttpStatus.NOT_FOUND, "Catalog item not found"));
        if (!wishlist.save(conversationId, item)) {
            throw new HttpStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Could not save this item to the wishlist");
        }
        return HttpResponse.noContent();
    }

    @Serdeable
    public record SaveRequest(@Nullable String conversationId, @Nullable String itemType, @Nullable Long itemId) {}
}
