package vn.uth.court;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Reuses price/race/idempotency/rollback/ownership checks against a real isolated MySQL server. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
@ActiveProfiles(profiles="mysql",inheritProfiles=false)
@org.springframework.context.annotation.Import(AssistantBookingIntegrationTest.Config.class)
@EnabledIfEnvironmentVariable(named="ASSISTANT_QA_JDBC_URL",matches="jdbc:mysql://127[.]0[.]0[.]1:13317/assistant_llm_qa.*")
class AssistantBookingMysqlAcceptanceTest extends AssistantBookingIntegrationTest {
 @DynamicPropertySource static void mysql(DynamicPropertyRegistry registry){MysqlAssistantProperties.configure(registry);}
}
