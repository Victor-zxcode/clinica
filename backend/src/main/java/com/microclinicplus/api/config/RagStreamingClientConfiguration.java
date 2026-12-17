package com.microclinicplus.api.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.netty.http.client.HttpClient;
import reactor.netty.resources.ConnectionProvider;

@Configuration(proxyBeanMethods = false)
public class RagStreamingClientConfiguration {

    @Bean(destroyMethod = "dispose")
    ConnectionProvider ragStreamConnectionProvider() {
        return ConnectionProvider.builder("rag-sse")
                .maxConnections(20)
                .pendingAcquireMaxCount(50)
                .pendingAcquireTimeout(Duration.ofSeconds(5))
                .maxIdleTime(Duration.ofSeconds(60))
                .build();
    }

    @Bean
    WebClient ragStreamingWebClient(
            ConnectionProvider ragStreamConnectionProvider,
            @Value("${app.rag.service-url}") String serviceUrl) {
        HttpClient httpClient = HttpClient.create(ragStreamConnectionProvider)
                .keepAlive(true)
                .responseTimeout(Duration.ofMinutes(2));
        return WebClient.builder()
                .baseUrl(serviceUrl)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .build();
    }
}