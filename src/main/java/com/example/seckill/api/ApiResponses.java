package com.example.seckill.api;

import com.example.seckill.model.SeckillResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

final class ApiResponses {

    private ApiResponses() {
    }

    static ResponseEntity<SeckillResponse> from(SeckillResponse response) {
        HttpStatus status = switch (response.status()) {
            case ACCEPTED -> HttpStatus.CREATED;
            case DUPLICATE -> HttpStatus.OK;
            case SOLD_OUT -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).body(response);
    }
}

