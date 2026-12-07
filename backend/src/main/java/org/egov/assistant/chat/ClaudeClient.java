package org.egov.assistant.chat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonMissing;
import com.anthropic.core.JsonValue;
import com.anthropic.core.ObjectMappers;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.helpers.MessageAccumulator;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.Tool;

import org.egov.assistant.tools.AdminTools;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The only class that calls Claude, with Anthropic's own Java library. */
@Component
public class ClaudeClient {

    /** A look-up Claude asks for. */
    public record ToolCall(String id, String tool, Map<String, Object> input) {}

    /** Claude's turn: its message as JSON (kept in the chat), the words in it, and the look-ups it wants. */
    public record Reply(String message, String text, List<ToolCall> toolCalls, String stopReason, long inputTokens,
            long outputTokens, long cachedTokens) {}

    private static final long MOST_TOKENS = 16_000;
    private static final Duration TIMEOUT = Duration.ofSeconds(65);

    private final AnthropicClient client;
    private final String model;
    private final com.fasterxml.jackson.databind.json.JsonMapper json = ObjectMappers.jsonMapper();

    public ClaudeClient(@Value("${assistant.claude.api-key}") String apiKey, @Value("${assistant.claude.model}") String model) {
        this.client = AnthropicOkHttpClient.builder().apiKey(apiKey).timeout(TIMEOUT).maxRetries(1).build();
        this.model = model;
    }

    /** Sends the chat so far; {@code onText} gets the words as Claude writes them. */
    public Reply ask(String rules, List<String> messages, List<AdminTools.Tool> tools, Consumer<String> onText) {
        MessageCreateParams.Builder request = MessageCreateParams.builder().model(model).maxTokens(MOST_TOKENS).system(rules)
            // The rules, tools and earlier turns are the same on every call of a chat: read from Claude's cache, at lower cost.
            .cacheControl(CacheControlEphemeral.builder().build());
        messages.forEach(message -> request.addMessage(read(message)));
        tools.forEach(tool -> request.addTool(describe(tool)));
        MessageAccumulator whole = MessageAccumulator.create();
        try (StreamResponse<RawMessageStreamEvent> stream = client.messages().createStreaming(request.build())) {
            stream.stream().forEach(event -> {
                whole.accumulate(event);
                event.contentBlockDelta().flatMap(block -> block.delta().text()).ifPresent(delta -> onText.accept(delta.text()));
            });
        }
        return reply(withInputs(whole.message()));
    }

    private Reply reply(Message message) {
        StringBuilder text = new StringBuilder();
        List<ToolCall> calls = new ArrayList<>();
        for (ContentBlock block : message.content()) {
            block.text().ifPresent(t -> text.append(text.isEmpty() ? "" : "\n").append(t.text()));
            block.toolUse().ifPresent(use -> calls.add(new ToolCall(use.id(), use.name(), input(use._input()))));
        }
        return new Reply(write(message.toParam()), text.toString(), calls, message.stopReason().map(Object::toString).orElse(""),
            message.usage().inputTokens() + message.usage().cacheCreationInputTokens().orElse(0L),
            message.usage().outputTokens(), message.usage().cacheReadInputTokens().orElse(0L));
    }

    /** The library leaves a streamed look-up with no inputs unreadable; the API itself would send {}. */
    private static Message withInputs(Message message) {
        return message.toBuilder().content(message.content().stream()
            .map(block -> block.toolUse().filter(use -> use._input() instanceof JsonMissing)
                .map(use -> ContentBlock.ofToolUse(use.toBuilder().input(JsonValue.from(Map.of())).build()))
                .orElse(block))
            .toList()).build();
    }

    private static Tool describe(AdminTools.Tool tool) {
        Tool.InputSchema.Properties.Builder inputs = Tool.InputSchema.Properties.builder();
        tool.inputs().forEach((name, description) ->
            inputs.putAdditionalProperty(name, JsonValue.from(Map.of("type", "string", "description", description))));
        return Tool.builder().name(tool.name()).description(tool.description())
            .inputSchema(Tool.InputSchema.builder().properties(inputs.build()).required(tool.required()).build()).build();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> input(JsonValue value) {
        Map<String, Object> map = value.convert(Map.class);
        return map == null ? Map.of() : map;
    }

    private MessageParam read(String message) {
        try {
            return json.readValue(message, MessageParam.class);
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("A saved message could not be read", e);
        }
    }

    private String write(MessageParam message) {
        try {
            return json.writeValueAsString(message);
        }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException("Claude's reply could not be saved", e);
        }
    }
}
