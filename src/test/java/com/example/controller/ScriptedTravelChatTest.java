package com.example.controller;

import com.example.entity.ActivityEntity;
import com.example.entity.DestinationEntity;
import com.example.entity.HotelEntity;
import com.example.memory.OracleChatMemoryConfiguration;
import com.example.memory.OracleChatMemoryStore;
import com.example.model.RecommendationCard;
import com.example.model.WishlistItem;
import com.example.repository.ActivityRepository;
import com.example.repository.DestinationRepository;
import com.example.repository.HotelRepository;
import com.example.repository.WishlistRepository;
import com.example.service.EmbeddingService;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ResponseFormatType;
import io.micronaut.context.ApplicationContext;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.exceptions.HttpStatusException;
import io.micronaut.langchain4j.test.ScriptedChatModel;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import static io.micronaut.langchain4j.test.ScriptedChatModel.lastToolResult;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptedTravelChatTest {
    private static final DestinationEntity DESTINATION =
        new DestinationEntity(1L, "Lucerne", "Central Switzerland", "Lake and mountain views", null, null);
    private static final HotelEntity HOTEL =
        new HotelEntity(1L, 1L, "Lakeside Inn", 185.5, "Quiet rooms by the lake", null, null);
    private static final HotelEntity OTHER_HOTEL =
        new HotelEntity(7L, 1L, "Other Inn", 210.0, "In the catalog but outside this search", null, null);
    private static final ActivityEntity ACTIVITY =
        new ActivityEntity(3L, 1L, "Rigi hike", "Summer", "A ridge above the lake", null, null);

    private final Map<String, List<WishlistItem>> saved = new HashMap<>();
    private final Map<Object, List<ChatMessage>> history = new HashMap<>();

    @Test
    void selectsTypedCardsFromAllThreeSearchesAndKeepsProse() {
        ScriptedChatModel model = ScriptedChatModel.builder()
            .whenUserMessageContains("\"candidates\"").respond("""
                {"items":[{"itemType":"hotel","itemId":1},{"itemType":"destination","itemId":1},
                          {"itemType":"activity","itemId":3}]}
                """)
            .when(request -> lastToolResult(request).startsWith("Found destinations:"))
            .callTool("searchHotels", """
                {"query":"lakeside","destinationId":1,"maxPrice":250}
                """)
            .when(request -> lastToolResult(request).startsWith("Found hotels:"))
            .callTool("searchActivities", """
                {"query":"hike","destinationId":1}
                """)
            .whenToolResult().respond("Try Lucerne, the Lakeside Inn, and a Rigi hike.")
            .whenUserMessageContains("a Swiss weekend").callTool("searchDestinations", """
                {"query":"lakeside"}
                """)
            .otherwise("Grüezi!")
            .build();

        try (ApplicationContext context = start(model)) {
            ChatController chat = context.getBean(ChatController.class);
            ChatController.ChatReply reply = chat.chat(new ChatController.ChatRequest("Plan a Swiss weekend", null));
            assertEquals("Try Lucerne, the Lakeside Inn, and a Rigi hike.", reply.message());
            assertEquals(List.of(
                new RecommendationCard("hotel", 1, "Lakeside Inn", "Quiet rooms by the lake", null, 185.5, null),
                new RecommendationCard("destination", 1, "Lucerne", "Lake and mountain views", "Central Switzerland", null, null),
                new RecommendationCard("activity", 3, "Rigi hike", "A ridge above the lake", null, null, "Summer")
            ), reply.recommendations());
            assertEquals(ResponseFormatType.JSON, model.lastRequest().responseFormat().type());
            assertTrue(model.lastRequest().responseFormat().jsonSchema().rootElement().toString()
                .contains("ordered selection of catalog references"));
            assertTrue(model.lastRequest().toolSpecifications().isEmpty());
            assertEquals(1, history.size());

            ChatController.ChatReply greeting = chat.chatGet("Hello", reply.conversationId());
            assertEquals(reply.conversationId(), greeting.conversationId());
            assertEquals("Grüezi!", greeting.message());
            assertTrue(greeting.recommendations().isEmpty());
            assertEquals(6, model.requests().size());
            assertTrue(saved.isEmpty());
        }
    }

    @Test
    void rejectsWrongTypesUnreturnedIdsAndDuplicates() {
        ScriptedChatModel model = hotelSearchModel("""
            {"items":[{"itemType":"destination","itemId":1},{"itemType":"train","itemId":1},
                      {"itemType":"hotel","itemId":7},{"itemType":"hotel","itemId":999},
                      {"itemType":"hotel","itemId":1},{"itemType":"hotel","itemId":1},
                      {"itemType":"hotel","itemId":null},null]}
            """);

        try (ApplicationContext context = start(model)) {
            ChatController.ChatReply reply = context.getBean(ChatController.class).chatGet("Find a hotel", null);
            assertEquals(List.of(1L), reply.recommendations().stream().map(RecommendationCard::itemId).toList());
            assertTrue(saved.isEmpty());
        }
    }

    @Test
    void preservesProseWhenTheShortlistCannotBeParsed() {
        try (ApplicationContext context = start(hotelSearchModel("No valid JSON here"))) {
            ChatController.ChatReply reply = context.getBean(ChatController.class).chatGet("Find a hotel", null);
            assertEquals("I suggest the Lakeside Inn.", reply.message());
            assertTrue(reply.recommendations().isEmpty());
        }
    }

    @Test
    void blocksUnrequestedAndNegatedToolWritesAndSavesOnExplicitIntent() {
        // The script tries the same write even when the user has not authorized it.
        ScriptedChatModel model = ScriptedChatModel.builder()
            .whenToolResult().respond(ScriptedChatModel::lastToolResult)
            .whenUserMessageContains("missing hotel").callTool("addToWishlist", """
                {"itemType":"hotel","itemId":999}
                """)
            .whenUserMessageContains("Lakeside Inn").callTool("addToWishlist", """
                {"itemType":"hotel","itemId":1}
                """)
            .otherwise("Grüezi!")
            .build();

        try (ApplicationContext context = start(model)) {
            ChatController chat = context.getBean(ChatController.class);
            String id = UUID.randomUUID().toString();
            assertTrue(chat.chatGet("I like Lakeside Inn and have a wishlist.", id).message().contains("unchanged"));
            assertTrue(chat.chatGet("Please don't save Lakeside Inn.", id).message().contains("unchanged"));
            assertTrue(chat.chatGet("Save the missing hotel to my wishlist.", id).message().contains("not found"));
            assertTrue(saved.isEmpty());

            assertTrue(chat.chatGet("Save Lakeside Inn to my wishlist.", id).message().contains("Wishlist confirmed"));
            assertEquals(List.of(HOTEL.id()), saved.get(id).stream().map(WishlistItem::itemId).toList());
        }
    }

    @Test
    void directCardSaveValidatesItemAndIsScopedAndIdempotent() {
        try (ApplicationContext context = start(ScriptedChatModel.respondingWith("Grüezi!"))) {
            WishlistController wishlist = context.getBean(WishlistController.class);
            String id = UUID.randomUUID().toString();
            var request = new WishlistController.SaveRequest(id, "hotel", 1L);
            assertEquals(HttpStatus.NO_CONTENT, wishlist.save(request).getStatus());
            assertEquals(HttpStatus.NO_CONTENT, wishlist.save(request).getStatus());
            assertEquals(1, wishlist.getWishlist(id).size());
            assertTrue(wishlist.getWishlist(UUID.randomUUID().toString()).isEmpty());

            var invalid = new WishlistController.SaveRequest(id, "activity", 1L);
            assertEquals(HttpStatus.NOT_FOUND, assertThrows(HttpStatusException.class, () -> wishlist.save(invalid)).getStatus());
            assertEquals(1, wishlist.getWishlist(id).size());
        }
    }

    private ScriptedChatModel hotelSearchModel(String shortlist) {
        return ScriptedChatModel.builder()
            .whenUserMessageContains("\"candidates\"").respond(shortlist)
            .whenToolResult().respond("I suggest the Lakeside Inn.")
            .whenUserMessageContains("Find a hotel").callTool("searchHotels", """
                {"query":"lakeside","destinationId":0,"maxPrice":0}
                """)
            .otherwise("Grüezi!")
            .build();
    }

    private ApplicationContext start(ScriptedChatModel model) {
        ApplicationContext context = ApplicationContext.builder()
            .deduceEnvironment(false)
            .enableDefaultPropertySources(false)
            .properties(Map.of("app.ai.tracing.enabled", false, "langchain4j.open-ai.enabled", false,
                "langchain4j.chat-memory.enabled", false,
                "langchain4j.chat-memory-store.inmemory.enabled", false,
                "langchain4j.structured-output.force-json-schema-response-format", true))
            .build();
        context.registerSingleton(ChatModel.class, model, null, false);
        context.registerSingleton(EmbeddingService.class, new EmbeddingService(null, null) {
            @Override
            public float[] generateEmbedding(String query) {
                return new float[]{1.0f};
            }
        }, null, false);
        context.registerSingleton(OracleChatMemoryStore.class,
            new OracleChatMemoryStore(null, new OracleChatMemoryConfiguration()) {
                @Override
                public List<ChatMessage> getMessages(Object id) {
                    return history.getOrDefault(id, List.of());
                }

                @Override
                public void updateMessages(Object id, List<ChatMessage> messages) {
                    history.put(id, List.copyOf(messages));
                }
            }, null, false);
        context.registerSingleton(WishlistRepository.class, new WishlistRepository(null) {
            @Override
            public boolean save(String id, WishlistItem item) {
                List<WishlistItem> items = saved.computeIfAbsent(id, ignored -> new ArrayList<>());
                if (!items.contains(item)) {
                    items.add(item);
                }
                return true;
            }

            @Override
            public List<WishlistItem> findAll(String id) {
                return saved.getOrDefault(id, List.of());
            }
        }, null, false);
        context.registerSingleton(DestinationRepository.class, repository(DestinationRepository.class, List.of(DESTINATION),
            id -> id == 1L ? Optional.of(DESTINATION) : Optional.empty()), null, false);
        context.registerSingleton(HotelRepository.class, repository(HotelRepository.class, List.of(HOTEL),
            id -> List.of(HOTEL, OTHER_HOTEL).stream().filter(hotel -> hotel.id().equals(id)).findFirst()), null, false);
        context.registerSingleton(ActivityRepository.class, repository(ActivityRepository.class, List.of(ACTIVITY),
            id -> id == 3L ? Optional.of(ACTIVITY) : Optional.empty()), null, false);
        return context.start();
    }

    private static <T> T repository(Class<T> type, List<?> results, Function<Long, Optional<?>> byId) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getName().startsWith("findTop5")) return results;
            if (method.getName().equals("findById")) return byId.apply((Long) args[0]);
            throw new UnsupportedOperationException(method.getName());
        }));
    }
}
