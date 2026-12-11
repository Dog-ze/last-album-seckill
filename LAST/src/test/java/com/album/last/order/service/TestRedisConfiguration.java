package com.album.last.order.service;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;

@TestConfiguration(proxyBeanMethods = false)
class TestRedisConfiguration {
    @Bean(destroyMethod = "close")
    TestRedisServer testRedisServer() throws Exception {
        return TestRedisServer.start();
    }

    @Bean
    DynamicPropertyRegistrar redisProperties(TestRedisServer server) {
        return properties -> properties.add("spring.data.redis.url",
                () -> "redis://:" + server.password + "@127.0.0.1:" + server.port + "/0");
    }
}
