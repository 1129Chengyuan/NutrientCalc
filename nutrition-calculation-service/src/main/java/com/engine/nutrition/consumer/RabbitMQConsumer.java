package com.engine.nutrition.consumer;

import com.engine.nutrition.config.RabbitMQConfig;
import com.engine.nutrition.service.NutritionCalculationService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * RabbitMQ message consumer for the {@code parsed_ingredients_queue}.
 * <p>
 * Listens for {@code RecipeParsed} events published by the NLP Parsing
 * Service.  Each event contains structured ingredient data which is
 * forwarded to the {@link NutritionCalculationService} for nutritional
 * profiling and database persistence.
 *
 * <h3>Error Handling — Dead Letter Exchange</h3>
 * <p>
 * If processing throws an unchecked exception, Spring AMQP will
 * {@code nack} the message.  Because the queue is configured with a DLX
 * (see {@link RabbitMQConfig}), RabbitMQ routes the rejected message to
 * {@code parsed_ingredients_queue.dlq} for manual review — the message
 * is <b>never lost</b>.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class RabbitMQConsumer {

    private final NutritionCalculationService calculationService;
    private final ObjectMapper objectMapper;

    /**
     * Asynchronously consumes messages from {@code parsed_ingredients_queue}.
     * <p>
     * The {@code @RabbitListener} annotation registers this method as the
     * callback for incoming messages.  Spring deserialises the message body
     * based on the configured {@link com.fasterxml.jackson.databind.ObjectMapper}.
     * <p>
     * If an exception escapes this method, the message is nack'd and routed
     * to the dead-letter queue by RabbitMQ.
     *
     * @param rawMessage the raw JSON map from the RabbitMQ message body
     */
    @RabbitListener(queues = RabbitMQConfig.PARSED_QUEUE)
    public void onRecipeParsed(@Payload Map<String, Object> rawMessage) {
        String eventId = (String) rawMessage.getOrDefault("event_id", "unknown");
        String eventType = (String) rawMessage.getOrDefault("event_type", "unknown");
        String originalRecipeId = (String) rawMessage.getOrDefault("original_recipe_id", "unknown");

        log.info("Received {} event [{}] for original recipe [{}]",
                eventType, eventId, originalRecipeId);

        // -----------------------------------------------------------------
        // Extract the nested payload
        // -----------------------------------------------------------------
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>)
                rawMessage.getOrDefault("payload", Collections.emptyMap());

        String recipeName = (String) payload.getOrDefault("recipe_name", "Unknown Recipe");
        String imageUrl   = (String) payload.getOrDefault("plating_image_url", "");
        String rawText    = (String) payload.getOrDefault("raw_text", "");

        // The "ingredients" field is a List<Map<String, Object>>, each map
        // having keys: name, amount, unit, preparation.
        List<Map<String, Object>> ingredients = extractIngredients(payload);

        if (ingredients.isEmpty()) {
            log.warn("RecipeParsed [{}] contained no ingredients — " +
                    "storing profile with zero totals.", eventId);
        }

        // -----------------------------------------------------------------
        // Delegate to the calculation service
        // -----------------------------------------------------------------
        calculationService.calculateAndPersist(
                originalRecipeId,
                recipeName,
                imageUrl,
                rawText,
                ingredients
        );

        log.info("Successfully processed RecipeParsed [{}].", eventId);
    }

    /**
     * Safely extract the ingredients list from the payload, handling
     * potential type-casting issues from Jackson deserialisation.
     */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> extractIngredients(Map<String, Object> payload) {
        Object raw = payload.get("ingredients");
        if (raw == null) {
            return Collections.emptyList();
        }

        try {
            // If Jackson already deserialised to List<Map>, cast directly
            if (raw instanceof List<?>) {
                return (List<Map<String, Object>>) raw;
            }

            // Fallback: re-parse from the raw JSON string
            String json = objectMapper.writeValueAsString(raw);
            return objectMapper.readValue(json,
                    new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            log.error("Failed to extract ingredients from payload: {}", e.getMessage());
            return Collections.emptyList();
        }
    }
}
