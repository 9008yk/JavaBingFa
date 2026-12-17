package com.example.seckill.service;

import com.example.seckill.model.OrderRecord;
import com.example.seckill.model.OrderRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.regex.Pattern;

final class SeckillValidator {

    private static final Pattern KEY_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    private SeckillValidator() {
    }

    static void validateProductId(String productId) {
        requireKey(productId, "productId");
    }

    static void validateRequestId(String requestId) {
        requireKey(requestId, "requestId");
    }

    static void validateInitialStock(int stock) {
        if (stock < 0) {
            throw badRequest("stock must be zero or greater");
        }
    }

    static void validateOrder(OrderRequest request) {
        if (request == null) {
            throw badRequest("request body is required");
        }
        validateRequestId(request.requestId());
        validateProductId(request.productId());
        if (request.userId() == null || request.userId().isBlank() || request.userId().length() > 128) {
            throw badRequest("userId must contain 1 to 128 characters");
        }
        if (request.quantity() == null || request.quantity() <= 0) {
            throw badRequest("quantity must be greater than zero");
        }
    }

    static void validateRetry(OrderRecord existing, OrderRequest request) {
        if (!existing.userId().equals(request.userId()) || existing.quantity() != request.quantity()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "requestId was already used with different order data"
            );
        }
    }

    private static void requireKey(String value, String name) {
        if (value == null || !KEY_PATTERN.matcher(value).matches()) {
            throw badRequest(name + " must match [A-Za-z0-9_-]{1,64}");
        }
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}

