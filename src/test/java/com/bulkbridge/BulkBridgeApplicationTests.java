package com.bulkbridge;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
class BulkBridgeApplicationTests {

    @Test
    void contextLoads() {
    }

}
