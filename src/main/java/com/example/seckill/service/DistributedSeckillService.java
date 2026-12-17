package com.example.seckill.service;

import com.example.seckill.model.OrderRecord;
import com.example.seckill.model.OrderRequest;
import com.example.seckill.model.SeckillResponse;
import com.example.seckill.model.StockResponse;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class DistributedSeckillService {

    private static final DefaultRedisScript<List> ORDER_SCRIPT = new DefaultRedisScript<>("""
            local existing = redis.call('GET', KEYS[2])
            if existing then
                local currentStock = redis.call('GET', KEYS[1])
                return {'DUPLICATE', existing, currentStock or '0'}
            end

            local stockValue = redis.call('GET', KEYS[1])
            if not stockValue then
                return {'NOT_FOUND'}
            end

            local remaining = tonumber(stockValue) - tonumber(ARGV[1])
            if remaining < 0 then
                return {'SOLD_OUT', stockValue}
            end

            redis.call('DECRBY', KEYS[1], ARGV[1])
            redis.call('SET', KEYS[2], ARGV[2])
            return {'ACCEPTED', ARGV[2], tostring(remaining)}
            """, List.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public DistributedSeckillService(StringRedisTemplate redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    public StockResponse initialize(String productId, int stock) {
        SeckillValidator.validateProductId(productId);
        SeckillValidator.validateInitialStock(stock);

        Boolean created = redis.opsForValue().setIfAbsent(stockKey(productId), String.valueOf(stock));
        if (!Boolean.TRUE.equals(created)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "product is already initialized"
            );
        }
        return new StockResponse(productId, stock);
    }

    public StockResponse stock(String productId) {
        SeckillValidator.validateProductId(productId);

        String value = redis.opsForValue().get(stockKey(productId));
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "product not found");
        }
        return new StockResponse(productId, Integer.parseInt(value));
    }

    public SeckillResponse placeOrder(OrderRequest request) {
        SeckillValidator.validateOrder(request);

        OrderRecord candidate = new OrderRecord(
                UUID.randomUUID().toString(),
                request.requestId(),
                request.productId(),
                request.userId(),
                request.quantity(),
                Instant.now()
        );

        List<?> result = redis.execute(
                ORDER_SCRIPT,
                List.of(stockKey(request.productId()), orderKey(request.productId(), request.requestId())),
                String.valueOf(request.quantity()),
                toJson(candidate)
        );
        if (result == null || result.isEmpty()) {
            throw new IllegalStateException("Redis order script returned no result");
        }

        String status = asText(result.getFirst());
        return switch (status) {
            case "ACCEPTED" -> SeckillResponse.accepted(candidate, Integer.parseInt(asText(result.get(2))));
            case "DUPLICATE" -> {
                OrderRecord existing = fromJson(asText(result.get(1)));
                SeckillValidator.validateRetry(existing, request);
                yield SeckillResponse.duplicate(existing, Integer.parseInt(asText(result.get(2))));
            }
            case "SOLD_OUT" -> SeckillResponse.soldOut(Integer.parseInt(asText(result.get(1))));
            case "NOT_FOUND" -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "product not found");
            default -> throw new IllegalStateException("Unexpected Redis order script result: " + status);
        };
    }

    public OrderRecord findOrder(String productId, String requestId) {
        SeckillValidator.validateProductId(productId);
        SeckillValidator.validateRequestId(requestId);

        String value = redis.opsForValue().get(orderKey(productId, requestId));
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found");
        }
        return fromJson(value);
    }

    private static String stockKey(String productId) {
        return "seckill:{" + productId + "}:stock";
    }

    private static String orderKey(String productId, String requestId) {
        return "seckill:{" + productId + "}:order:" + requestId;
    }

    private String toJson(OrderRecord order) {
        try {
            return objectMapper.writeValueAsString(order);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize order", exception);
        }
    }

    private OrderRecord fromJson(String value) {
        try {
            return objectMapper.readValue(value, OrderRecord.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to deserialize order", exception);
        }
    }

    private static String asText(Object value) {
        if (value instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return String.valueOf(value);
    }
}

