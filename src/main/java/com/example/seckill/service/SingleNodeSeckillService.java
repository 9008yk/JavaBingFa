package com.example.seckill.service;

import com.example.seckill.model.OrderRecord;
import com.example.seckill.model.OrderRequest;
import com.example.seckill.model.SeckillResponse;
import com.example.seckill.model.StockResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class SingleNodeSeckillService {

    private record OrderKey(String productId, String requestId) {
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final Map<String, Integer> stocks = new HashMap<>();
    private final Map<OrderKey, OrderRecord> orders = new HashMap<>();

    public StockResponse initialize(String productId, int stock) {
        SeckillValidator.validateProductId(productId);
        SeckillValidator.validateInitialStock(stock);

        lock.lock();
        try {
            if (stocks.containsKey(productId)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "product is already initialized"
                );
            }
            stocks.put(productId, stock);
            return new StockResponse(productId, stock);
        } finally {
            lock.unlock();
        }
    }

    public StockResponse stock(String productId) {
        SeckillValidator.validateProductId(productId);

        lock.lock();
        try {
            return new StockResponse(productId, requireStock(productId));
        } finally {
            lock.unlock();
        }
    }

    public SeckillResponse placeOrder(OrderRequest request) {
        SeckillValidator.validateOrder(request);
        OrderKey key = new OrderKey(request.productId(), request.requestId());

        lock.lock();
        try {
            OrderRecord existing = orders.get(key);
            if (existing != null) {
                SeckillValidator.validateRetry(existing, request);
                return SeckillResponse.duplicate(existing, requireStock(request.productId()));
            }

            int currentStock = requireStock(request.productId());
            int quantity = request.quantity();
            if (currentStock < quantity) {
                return SeckillResponse.soldOut(currentStock);
            }

            int remainingStock = currentStock - quantity;
            stocks.put(request.productId(), remainingStock);

            OrderRecord order = new OrderRecord(
                    UUID.randomUUID().toString(),
                    request.requestId(),
                    request.productId(),
                    request.userId(),
                    quantity,
                    Instant.now()
            );
            orders.put(key, order);
            return SeckillResponse.accepted(order, remainingStock);
        } finally {
            lock.unlock();
        }
    }

    public OrderRecord findOrder(String productId, String requestId) {
        SeckillValidator.validateProductId(productId);
        SeckillValidator.validateRequestId(requestId);

        lock.lock();
        try {
            OrderRecord order = orders.get(new OrderKey(productId, requestId));
            if (order == null) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "order not found");
            }
            return order;
        } finally {
            lock.unlock();
        }
    }

    private int requireStock(String productId) {
        Integer stock = stocks.get(productId);
        if (stock == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "product not found");
        }
        return stock;
    }
}

