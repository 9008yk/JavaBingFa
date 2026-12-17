package com.example.seckill.api;

import com.example.seckill.model.OrderRecord;
import com.example.seckill.model.OrderRequest;
import com.example.seckill.model.SeckillResponse;
import com.example.seckill.model.StockResponse;
import com.example.seckill.service.DistributedSeckillService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/distributed")
public class DistributedController {

    private final DistributedSeckillService service;

    public DistributedController(DistributedSeckillService service) {
        this.service = service;
    }

    @PostMapping("/products/{productId}/stock")
    @ResponseStatus(HttpStatus.CREATED)
    public StockResponse initialize(@PathVariable String productId, @RequestParam int stock) {
        return service.initialize(productId, stock);
    }

    @GetMapping("/products/{productId}/stock")
    public StockResponse stock(@PathVariable String productId) {
        return service.stock(productId);
    }

    @PostMapping("/orders")
    public ResponseEntity<SeckillResponse> placeOrder(@RequestBody OrderRequest request) {
        return ApiResponses.from(service.placeOrder(request));
    }

    @GetMapping("/orders/{productId}/{requestId}")
    public OrderRecord findOrder(@PathVariable String productId, @PathVariable String requestId) {
        return service.findOrder(productId, requestId);
    }
}

