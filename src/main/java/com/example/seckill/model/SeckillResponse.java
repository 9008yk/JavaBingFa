package com.example.seckill.model;

public record SeckillResponse(
        ResultStatus status,
        OrderRecord order,
        Integer remainingStock
) {

    public static SeckillResponse accepted(OrderRecord order, int remainingStock) {
        return new SeckillResponse(ResultStatus.ACCEPTED, order, remainingStock);
    }

    public static SeckillResponse duplicate(OrderRecord order, int remainingStock) {
        return new SeckillResponse(ResultStatus.DUPLICATE, order, remainingStock);
    }

    public static SeckillResponse soldOut(int remainingStock) {
        return new SeckillResponse(ResultStatus.SOLD_OUT, null, remainingStock);
    }
}

