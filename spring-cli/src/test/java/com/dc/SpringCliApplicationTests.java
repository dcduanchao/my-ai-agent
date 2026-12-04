package com.dc;

import org.junit.jupiter.api.Test;
import org.springframework.ai.session.SessionService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
        "spring.profiles.active=test",
        "spring.ai.openai.api-key=test-key",
        "spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration," +
                "org.springframework.ai.model.session.jdbc.autoconfigure.JdbcSessionRepositoryAutoConfiguration"
})
class SpringCliApplicationTests {

    @MockitoBean
    private SpringCliInitNew interactiveRunner;

    @MockitoBean
    private SessionService sessionService;

    @Test
    void contextLoads() {
    }

}
