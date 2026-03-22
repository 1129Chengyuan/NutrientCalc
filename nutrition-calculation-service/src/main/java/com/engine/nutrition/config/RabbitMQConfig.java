package com.engine.nutrition.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ infrastructure configuration.
 * <p>
 * Declares the following topology:
 * <pre>
 *   parsed_ingredients_queue  ──►  (consumer processes)
 *         │ on failure
 *         ▼
 *   dlx.exchange  ──►  parsed_ingredients_queue.dlq
 * </pre>
 * <p>
 * <b>Dead Letter Exchange (DLX) Strategy</b>:
 * If a message fails processing (exception thrown by the listener) and
 * exhausts its retry attempts, Spring AMQP will {@code nack} it.  Because
 * the main queue is bound to a DLX, RabbitMQ automatically routes the
 * rejected message to the dead-letter queue ({@code .dlq}) for manual
 * review — the message is <b>never lost</b>.
 */
@Configuration
public class RabbitMQConfig {

    // -----------------------------------------------------------------------
    // Queue names
    // -----------------------------------------------------------------------
    public static final String PARSED_QUEUE = "parsed_ingredients_queue";
    public static final String DLX_EXCHANGE = "dlx.exchange";
    public static final String DLQ_QUEUE = "parsed_ingredients_queue.dlq";
    public static final String DLQ_ROUTING_KEY = "parsed_ingredients_queue.dlq";

    // -----------------------------------------------------------------------
    // Dead-Letter Exchange
    // -----------------------------------------------------------------------

    /**
     * A direct exchange dedicated to dead-lettering.  Failed messages are
     * routed here by RabbitMQ when the main queue rejects them.
     */
    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DLX_EXCHANGE, true, false);
    }

    /**
     * The dead-letter queue where failed messages land for manual inspection.
     * Durable so it survives broker restarts.
     */
    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(DLQ_QUEUE).build();
    }

    /**
     * Binds the DLQ to the DLX with a fixed routing key.
     */
    @Bean
    public Binding dlqBinding() {
        return BindingBuilder
                .bind(deadLetterQueue())
                .to(deadLetterExchange())
                .with(DLQ_ROUTING_KEY);
    }

    // -----------------------------------------------------------------------
    // Main queue (with DLX arguments)
    // -----------------------------------------------------------------------

    /**
     * The primary consumption queue.  Two special arguments instruct
     * RabbitMQ to route rejected messages to the DLX:
     * <ul>
     *   <li>{@code x-dead-letter-exchange} — the exchange to forward to</li>
     *   <li>{@code x-dead-letter-routing-key} — the routing key for the DLQ</li>
     * </ul>
     */
    @Bean
    public Queue parsedIngredientsQueue() {
        return QueueBuilder
                .durable(PARSED_QUEUE)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE)
                .withArgument("x-dead-letter-routing-key", DLQ_ROUTING_KEY)
                .build();
    }

    // -----------------------------------------------------------------------
    // Message converter (JSON ↔ Java objects)
    // -----------------------------------------------------------------------

    /**
     * Uses Jackson to automatically deserialise incoming JSON messages and
     * serialise outgoing ones.  This eliminates manual
     * {@code ObjectMapper.readValue()} calls in the listener.
     */
    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    /**
     * Configures the {@link RabbitTemplate} with the JSON converter so that
     * any messages published from this service are also JSON-encoded.
     */
    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter());
        return template;
    }
}
