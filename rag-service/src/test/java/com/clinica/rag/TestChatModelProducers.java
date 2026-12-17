package com.clinica.rag;

import static org.mockito.Mockito.mock;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class TestChatModelProducers {

    @Produces
    @ApplicationScoped
    @Alternative
    @Priority(1)
    ChatModel chatModel() {
        return mock(ChatModel.class);
    }

    @Produces
    @ApplicationScoped
    @Alternative
    @Priority(1)
    StreamingChatModel streamingChatModel() {
        return mock(StreamingChatModel.class);
    }
}