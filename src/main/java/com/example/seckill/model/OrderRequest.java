package com.example.seckill.model;

public record OrderRequest(
        String requestId,
        String productId,
        String userId,
        Integer quantity
) {
}

