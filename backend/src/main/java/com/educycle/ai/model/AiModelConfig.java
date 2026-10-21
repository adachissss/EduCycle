package com.educycle.ai.model;

import com.educycle.infrastructure.config.EduCycleProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/** 模型客户端配置（10 §2.1）：基址/密钥仅来自服务端配置，不随请求体覆盖。 */
@Configuration
public class AiModelConfig {

    static final String DEFAULT_BASE_URL = "https://api.deepseek.com";

    @Bean
    public RestClient aiModelRestClient(EduCycleProperties props) {
        String baseUrl = props.getAi().getBaseUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            baseUrl = DEFAULT_BASE_URL;
        }
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(props.getAi().getTimeout());
        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl).requestFactory(factory);
        String apiKey = props.getAi().getApiKey();
        if (apiKey != null && !apiKey.isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey.trim());
        }
        return builder.build();
    }
}
