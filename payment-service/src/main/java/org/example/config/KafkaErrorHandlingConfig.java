package org.example.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.TopicPartition;
import org.example.messaging.PoisonMessageException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ConsumerRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;

/**
 * What happens when a listener throws: the message is retried a few times with a growing pause,
 * then moved to the dead-letter topic "&lt;topic&gt;.DLT" with the error attached, and the consumer
 * carries on with the next message. Spring Boot applies this handler to every @KafkaListener.
 * Messages that can never succeed (PoisonMessageException) skip the retries.
 */
@Configuration
public class KafkaErrorHandlingConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaErrorHandlingConfig.class);

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate,
                                                 MeterRegistry meterRegistry) {
        // partition -1: let Kafka choose, so the DLT does not need the same partition count
        DeadLetterPublishingRecoverer publisher = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, exception) -> new TopicPartition(record.topic() + ".DLT", -1));

        ConsumerRecordRecoverer recoverer = (record, exception) -> {
            Counter.builder("kafka.dead.lettered")
                    .description("Messages moved to a dead-letter topic")
                    .tag("topic", record.topic())
                    .register(meterRegistry)
                    .increment();
            log.error("Moving message (topic {}, partition {}, offset {}) to {}.DLT: {}",
                    record.topic(), record.partition(), record.offset(), record.topic(), exception.getMessage());
            publisher.accept(record, exception);
        };

        // 4 retries after the first attempt, pausing 200, 400, 800 and 1600 ms
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(4);
        backOff.setInitialInterval(200);
        backOff.setMultiplier(2.0);
        backOff.setMaxInterval(2000);

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(PoisonMessageException.class);
        return handler;
    }

    // All services declare all dead-letter topics, so start order does not matter (creation is idempotent).
    @Bean
    public NewTopic orderEventsDltTopic() {
        return TopicBuilder.name("order-events.DLT").partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic inventoryEventsDltTopic() {
        return TopicBuilder.name("inventory-events.DLT").partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic paymentEventsDltTopic() {
        return TopicBuilder.name("payment-events.DLT").partitions(1).replicas(1).build();
    }
}
