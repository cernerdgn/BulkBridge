package com.bulkbridge;

import org.springframework.boot.SpringApplication;

public class TestBulkBridgeApplication {

    public static void main(String[] args) {
        SpringApplication.from(BulkBridgeApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
