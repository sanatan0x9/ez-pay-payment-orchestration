package com.ezpay.common.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
@ConditionalOnProperty(prefix = "ezpay.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class KafkaConfig {

    @Bean
    public NewTopic ezpayEventsTopic(EzPayProperties props) {
        return TopicBuilder.name(props.getKafka().getTopic())
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic ezpayEventsDltTopic(EzPayProperties props) {
        return TopicBuilder.name(props.getKafka().getDltTopic())
                .partitions(1)
                .replicas(1)
                .build();
    }

    @Bean
    public CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafkaTemplate, EzPayProperties props) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(
                kafkaTemplate,
                (ConsumerRecord<?, ?> record, Exception ex) ->
                        new TopicPartition(props.getKafka().getDltTopic(), 0)
        );
        // Bounded retries (2 retries, 500ms apart) before forwarding poison pill to DLT
        return new DefaultErrorHandler(recoverer, new FixedBackOff(500L, 2L));
    }
}
