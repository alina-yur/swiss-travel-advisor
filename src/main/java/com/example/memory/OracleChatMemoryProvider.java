package com.example.memory;

import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import io.micronaut.langchain4j.store.memory.chat.MessageWindowChatMemoryConfiguration;
import jakarta.inject.Singleton;

@Singleton
public class OracleChatMemoryProvider {
    private final OracleChatMemoryStore store;
    private final MessageWindowChatMemoryConfiguration configuration;

    public OracleChatMemoryProvider(
        OracleChatMemoryStore store,
        MessageWindowChatMemoryConfiguration configuration
    ) {
        this.store = store;
        this.configuration = configuration;
    }

    public ChatMemory get(Object memoryId) {
        return MessageWindowChatMemory.builder()
            .id(memoryId)
            .maxMessages(configuration.getMaxMessages())
            .chatMemoryStore(store)
            .build();
    }
}
