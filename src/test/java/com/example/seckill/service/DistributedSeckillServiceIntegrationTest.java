package com.example.seckill.service;

import com.example.seckill.model.OrderRequest;
import com.example.seckill.model.ResultStatus;
import com.example.seckill.model.SeckillResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntFunction;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_REDIS_TESTS", matches = "true")
class DistributedSeckillServiceIntegrationTest {

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add(
                "spring.data.redis.host",
                () -> System.getenv().getOrDefault("REDIS_TEST_HOST", "127.0.0.1")
        );
        registry.add(
                "spring.data.redis.port",
                () -> System.getenv().getOrDefault("REDIS_TEST_PORT", "6380")
        );
    }

    @Autowired
    private DistributedSeckillService service;

    @Test
    void concurrentRequestsNeverOversell() throws Exception {
        String productId = unique("distributed-oversell");
        int initialStock = 50;
        service.initialize(productId, initialStock);

        List<SeckillResponse> results = runConcurrently(200, index ->
                service.placeOrder(new OrderRequest(
                        "request-" + index,
                        productId,
                        "user-" + index,
                        1
                ))
        );

        assertThat(results.stream().filter(result -> result.status() == ResultStatus.ACCEPTED).count())
                .isEqualTo(initialStock);
        assertThat(results.stream().filter(result -> result.status() == ResultStatus.SOLD_OUT).count())
                .isEqualTo(150);
        assertThat(results.stream()
                .filter(result -> result.status() == ResultStatus.ACCEPTED)
                .map(result -> result.order().orderId())
                .distinct()
                .count()).isEqualTo(initialStock);
        assertThat(service.stock(productId).stock()).isZero();
    }

    @Test
    void duplicateRequestDeductsStockOnlyOnce() throws Exception {
        String productId = unique("distributed-duplicate");
        String requestId = unique("request");
        service.initialize(productId, 10);
        OrderRequest request = new OrderRequest(requestId, productId, "user-1", 2);

        List<SeckillResponse> results = runConcurrently(20, ignored -> service.placeOrder(request));

        assertThat(results.stream().filter(result -> result.status() == ResultStatus.ACCEPTED).count())
                .isEqualTo(1);
        assertThat(results.stream().filter(result -> result.status() == ResultStatus.DUPLICATE).count())
                .isEqualTo(19);
        assertThat(results.stream().map(result -> result.order().orderId()).distinct().count())
                .isEqualTo(1);
        assertThat(service.stock(productId).stock()).isEqualTo(8);
        assertThat(service.findOrder(productId, requestId).orderId())
                .isEqualTo(results.getFirst().order().orderId());
    }

    private static List<SeckillResponse> runConcurrently(
            int requestCount,
            IntFunction<SeckillResponse> action
    ) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<SeckillResponse>> futures = new ArrayList<>();
            for (int index = 0; index < requestCount; index++) {
                int taskIndex = index;
                futures.add(executor.submit(() -> {
                    start.await();
                    return action.apply(taskIndex);
                }));
            }

            start.countDown();
            List<SeckillResponse> results = new ArrayList<>();
            for (Future<SeckillResponse> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(5, TimeUnit.SECONDS);
        }
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
