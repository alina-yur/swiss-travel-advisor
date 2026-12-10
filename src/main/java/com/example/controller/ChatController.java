package com.example.controller;

import com.example.memory.OracleChatMemoryStore;
import com.example.model.RecommendationCard;
import com.example.observability.AiObservability;
import com.example.service.ChatTurnContext;
import com.example.service.RecommendationSelector;
import com.example.service.SwissTravelAssistant;
import io.micronaut.http.MediaType;
import io.micronaut.http.HttpStatus;
import io.micronaut.http.annotation.Body;
import io.micronaut.http.annotation.Controller;
import io.micronaut.http.annotation.Get;
import io.micronaut.http.annotation.PathVariable;
import io.micronaut.http.annotation.Post;
import io.micronaut.http.annotation.QueryValue;
import io.micronaut.http.exceptions.HttpStatusException;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.scheduling.TaskExecutors;
import io.micronaut.scheduling.annotation.ExecuteOn;
import io.micronaut.serde.ObjectMapper;
import io.micronaut.serde.annotation.Serdeable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Controller("/api")
@ExecuteOn(TaskExecutors.BLOCKING)
public class ChatController {
    private static final Logger LOG = LoggerFactory.getLogger(ChatController.class);
    private static final int LOCK_STRIPES = 64;

    private final SwissTravelAssistant assistant;
    private final RecommendationSelector selector;
    private final ObjectMapper objectMapper;
    private final OracleChatMemoryStore chatMemoryStore;
    private final AiObservability observability;
    private final Object[] conversationLocks = new Object[LOCK_STRIPES];

    public ChatController(
            SwissTravelAssistant assistant,
            OracleChatMemoryStore chatMemoryStore,
            AiObservability observability,
            RecommendationSelector selector,
            ObjectMapper objectMapper) {
        this.assistant = assistant;
        this.chatMemoryStore = chatMemoryStore;
        this.observability = observability;
        this.selector = selector;
        this.objectMapper = objectMapper;
        for (int i = 0; i < conversationLocks.length; i++) {
            conversationLocks[i] = new Object();
        }
    }

    @Get(uri = "/conversations", produces = MediaType.APPLICATION_JSON)
    public List<OracleChatMemoryStore.ConversationSummary> conversations() {
        return chatMemoryStore.listConversations();
    }

    @Get(uri = "/conversations/{conversationId}", produces = MediaType.APPLICATION_JSON)
    public OracleChatMemoryStore.ConversationDetail conversation(@PathVariable String conversationId) {
        OracleChatMemoryStore.ConversationDetail conversation = chatMemoryStore.getConversation(conversationId);
        if (conversation == null) {
            throw new HttpStatusException(HttpStatus.NOT_FOUND, "Conversation not found");
        }
        return conversation;
    }

    @Serdeable
    public record ChatRequest(String message, @Nullable String conversationId) {}

    @Serdeable
    public record ChatReply(
        String conversationId, String message, @Nullable String spanId, List<RecommendationCard> recommendations
    ) {}

    @Post(uri = "/chat", consumes = MediaType.APPLICATION_JSON, produces = MediaType.APPLICATION_JSON)
    public ChatReply chat(@Body ChatRequest req) {
        return chat(req.message(), req.conversationId());
    }

    @Get(uri = "/chat", produces = MediaType.APPLICATION_JSON)
    public ChatReply chatGet(
        @QueryValue("q") String query,
        @Nullable @QueryValue("conversationId") String conversationId
    ) {
        return chat(query, conversationId);
    }

    private ChatReply chat(String message, @Nullable String requestedConversationId) {
        if (message == null || message.isBlank()) {
            throw new HttpStatusException(HttpStatus.BAD_REQUEST, "message must not be blank");
        }

        String conversationId = normalizeConversationId(requestedConversationId);
        Object lock = conversationLocks[Math.floorMod(conversationId.hashCode(), conversationLocks.length)];
        synchronized (lock) {
            ChatTurnContext context = new ChatTurnContext(message);
            return ScopedValue.where(ChatTurnContext.CURRENT, context)
                .call(() -> runTurn(conversationId, message, context));
        }
    }

    private ChatReply runTurn(String conversationId, String message, ChatTurnContext context) {
        AiObservability.AgentTurn<Answer> turn = observability.traceAgentTurn(
            conversationId, message, () -> {
                String reply = assistant.chat(conversationId, message);
                return new Answer(reply, selectCards(context, message, reply));
            }, Answer::message);
        return new ChatReply(conversationId, turn.output().message(), turn.spanId(), turn.output().cards());
    }

    private List<RecommendationCard> selectCards(ChatTurnContext context, String request, String reply) {
        List<RecommendationCard> candidates = context.candidates();
        if (candidates.isEmpty() || reply == null || reply.isBlank()) {
            return List.of();
        }
        try {
            String input = objectMapper.writeValueAsString(Map.of(
                "request", request, "reply", reply, "candidates", candidates));
            return context.verify(selector.select(input));
        } catch (IOException | RuntimeException e) {
            LOG.warn("Recommendation shortlist unavailable ({})", e.getClass().getSimpleName());
            return List.of();
        }
    }

    private record Answer(String message, List<RecommendationCard> cards) {}

    private String normalizeConversationId(@Nullable String requestedConversationId) {
        return requestedConversationId == null || requestedConversationId.isBlank()
            ? UUID.randomUUID().toString()
            : requireConversationId(requestedConversationId);
    }

    static String requireConversationId(@Nullable String requestedConversationId) {
        if (requestedConversationId == null || requestedConversationId.isBlank()) {
            throw new HttpStatusException(HttpStatus.BAD_REQUEST, "conversationId must be a UUID");
        }
        try {
            UUID id = UUID.fromString(requestedConversationId);
            if (!id.toString().equalsIgnoreCase(requestedConversationId)) {
                throw new IllegalArgumentException("Non-canonical UUID");
            }
            return id.toString();
        } catch (IllegalArgumentException e) {
            throw new HttpStatusException(HttpStatus.BAD_REQUEST, "conversationId must be a UUID");
        }
    }
}
