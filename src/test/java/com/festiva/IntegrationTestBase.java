package com.festiva;

import com.festiva.bot.BirthdayBot;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    @MockitoBean
    @SuppressWarnings("unused")
    BirthdayBot birthdayBot;

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.mongodb.uri", () -> MongoFixture.MONGO.getReplicaSetUrl("festiva-test"));
    }
}
