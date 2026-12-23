package com.dayo.careround.patientservice.config;

import net.devh.boot.grpc.client.channelfactory.GrpcChannelConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.TimeUnit;

@Configuration
public class GrpcClientConfig {

    // After an outage gRPC keeps its reconnect backoff (it grows to 2 minutes), so discharges would go on failing with
    // 503 after round-service is back. An idle channel drops that backoff and the next call connects afresh.
    // Discharges are rare, so one new connection for each is cheap; an unreachable round-service still fails at once.
    @Bean
    public GrpcChannelConfigurer roundServiceChannelConfigurer() {
        return (builder, name) -> {
            if ("round-service".equals(name)) {
                builder.idleTimeout(1, TimeUnit.SECONDS);
            }
        };
    }
}
