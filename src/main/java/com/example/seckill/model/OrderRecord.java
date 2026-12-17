package com.example.seckill.model;

import java.time.Instant;

public record OrderRecord(
        String orderId,
        String requestId,
        String productId,
        String userId,
        int quantity,
        Instant createdAt
) {
}

