package com.example.repository;

import com.example.entity.WishlistItemEntity;
import com.example.model.WishlistItem;
import io.micronaut.context.ApplicationContext;
import io.micronaut.data.annotation.Query;
import io.micronaut.data.exceptions.EntityExistsException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WishlistRepositoryTest {

    @Test
    void saveDelegatesToGeneratedUpsert() {
        AtomicReference<WishlistItemEntity> saved = new AtomicReference<>();
        WishlistRepository repository = new WishlistRepository(null, saved::set);

        assertTrue(repository.save(
            "bda209a4-c8c6-4b75-9d42-44767be3ae9e",
            new WishlistItem("hotel", 42L)));

        assertEquals(new WishlistItemEntity(
            "bda209a4-c8c6-4b75-9d42-44767be3ae9e", "hotel", 42L), saved.get());
    }

    @Test
    void upsertHasAnOracleQueryAtCompileTime() {
        try (ApplicationContext context = ApplicationContext.builder()
            .deduceEnvironment(false).enableDefaultPropertySources(false).start()) {
            String sql = context.getBeanDefinition(WishlistWriteRepository.class)
                .findMethod("upsert", WishlistItemEntity.class).orElseThrow()
                .stringValue(Query.class).orElseThrow();
            assertTrue(sql.startsWith("MERGE INTO \"WISHLIST_ITEMS\""));
        }
    }

    @Test
    void concurrentDuplicateSucceedsWhenThatItemIsAlreadySaved() {
        WishlistItem item = new WishlistItem("hotel", 42L);
        WishlistRepository repository = new WishlistRepository(null, entry -> {
            throw new EntityExistsException("Another request saved the item");
        }) {
            @Override
            public List<WishlistItem> findAll(String conversationId) {
                assertEquals("bda209a4-c8c6-4b75-9d42-44767be3ae9e", conversationId);
                return List.of(item);
            }
        };
        assertTrue(repository.save("bda209a4-c8c6-4b75-9d42-44767be3ae9e", item));
    }
}
