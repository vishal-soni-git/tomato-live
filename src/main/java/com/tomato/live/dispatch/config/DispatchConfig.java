package com.tomato.live.dispatch.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class DispatchConfig {

    @Bean
    public NewTopic orderReadyTopic() {
        return TopicBuilder.name("order-ready")
                .partitions(3)
                .replicas(1)
                .build();
    }
}
