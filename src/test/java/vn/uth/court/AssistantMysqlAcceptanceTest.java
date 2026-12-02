package vn.uth.court;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/** Real MySQL, dedicated server/port/schema only; reuses the full conversation/security suite. */
@SpringBootTest(properties={"app.demo.seed=false","app.hold-job.enabled=false","spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true"})
@ActiveProfiles(profiles="mysql",inheritProfiles=false)
@org.springframework.context.annotation.Import(AssistantBookingIntegrationTest.Config.class)
@EnabledIfEnvironmentVariable(named="ASSISTANT_QA_JDBC_URL",matches="jdbc:mysql://127[.]0[.]0[.]1:13317/assistant_llm_qa.*")
class AssistantMysqlAcceptanceTest extends AssistantConversationIntegrationTest {
 @DynamicPropertySource static void mysql(DynamicPropertyRegistry registry){MysqlAssistantProperties.configure(registry);}
}

final class MysqlAssistantProperties {
 static void configure(DynamicPropertyRegistry registry){
  String url=System.getenv("ASSISTANT_QA_JDBC_URL");
  if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:13317/assistant_llm_qa(?:\\?.*)?"))throw new IllegalStateException("Dedicated QA MySQL endpoint required; refusing other datasets");
  registry.add("spring.datasource.url",()->url);
  registry.add("spring.datasource.username",()->"qa_assistant");
  registry.add("spring.datasource.password",()->System.getenv("ASSISTANT_QA_JDBC_PASSWORD"));
  registry.add("spring.jpa.hibernate.ddl-auto",()->"validate");registry.add("spring.flyway.enabled",()->"true");
 }
 private MysqlAssistantProperties(){}
}
