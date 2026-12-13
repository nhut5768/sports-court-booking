package vn.uth.court;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
@SpringBootTest(properties={"app.demo.seed=false","spring.datasource.url=jdbc:h2:mem:autopayschema;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE","app.hold-job.enabled=false"})
@ActiveProfiles("demo")
/**
 * Production chạy Flyway rồi Hibernate ddl-auto=validate; test thường dùng create-drop nên không thấy lệch kiểu cột.
 * Ở đây dựng lại hai bảng thanh toán tự động đúng bằng V35 rồi validate toàn bộ entity.
 */
class AutoPaymentSchemaTest {
 @Autowired EntityManagerFactory emf; @Autowired DataSource ds;
 @Test void theV35TablesPassHibernateValidation(){
  var jdbc=new JdbcTemplate(ds);
  jdbc.execute("drop table payment_transactions");jdbc.execute("drop table payment_hooks");
  new ResourceDatabasePopulator(new ClassPathResource("db/migration/V35__sepay_auto_payment.sql")).execute(ds);
  emf.unwrap(SessionFactory.class).getSchemaManager().validateMappedObjects();
 }
}
