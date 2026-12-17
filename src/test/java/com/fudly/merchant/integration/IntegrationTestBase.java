package com.fudly.merchant.integration;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import({ContainersConfig.class, TestSecurityConfig.class})
@AutoConfigureMockMvc
public abstract class IntegrationTestBase {
}
