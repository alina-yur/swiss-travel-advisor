package com.example.service;

import com.example.memory.OracleChatMemoryProvider;
import com.example.observability.ToolTracingListener;
import dev.langchain4j.service.tool.ToolArgumentsErrorHandler;
import dev.langchain4j.service.tool.ToolExecutionErrorHandler;
import io.micronaut.langchain4j.aiservices.AiServiceCreationContext;
import io.micronaut.langchain4j.aiservices.AiServiceCustomizer;
import jakarta.inject.Singleton;

import java.util.Optional;

/** Gives the conversational service Oracle memory and optional tool tracing. */
@Singleton
public final class SwissTravelAssistantCustomizer implements AiServiceCustomizer<SwissTravelAssistant> {

    private final OracleChatMemoryProvider memory;
    private final Optional<ToolTracingListener> toolTracingListener;

    public SwissTravelAssistantCustomizer(
            OracleChatMemoryProvider memory, Optional<ToolTracingListener> toolTracingListener) {
        this.memory = memory;
        this.toolTracingListener = toolTracingListener;
    }

    @Override
    public void customize(AiServiceCreationContext<SwissTravelAssistant> context) {
        context.aiServices()
            .chatMemoryProvider(memory::get)
            .toolArgumentsErrorHandler(ToolArgumentsErrorHandler.sendExceptionMessageToLlm())
            .toolExecutionErrorHandler(ToolExecutionErrorHandler.failInvocationUnlessVisibleToLlm());
        toolTracingListener.ifPresent(context.aiServices()::registerListener);
    }
}
