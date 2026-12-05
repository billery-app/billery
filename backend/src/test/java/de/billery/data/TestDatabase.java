package de.billery.data;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * The test database for a test class (#84), instead of the same three lifecycle methods in every
 * class: before all tests {@link TestDatabaseConfig#setupH2Database()} (H2 in memory, or the
 * PostgreSQL of {@code POSTGRES_TEST_URL}), before each test {@link TestDatabaseConfig#clearData()}
 * (unless {@link #clearBeforeEach()} is {@code false}), after all tests {@link
 * TestDatabaseConfig#resetDatabaseConfig()}.
 *
 * <p>JUnit runs these callbacks before the class's own {@code @BeforeAll} / {@code @BeforeEach}
 * methods and after its {@code @AfterAll}: fixtures a class inserts there land in a set-up, emptied
 * database.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@ExtendWith(TestDatabase.Lifecycle.class)
public @interface TestDatabase {

  /**
   * @return whether every test starts with empty tables ({@code false}: the tests share the rows of
   *     the class)
   */
  boolean clearBeforeEach() default true;

  /** The callbacks behind {@link TestDatabase}. */
  final class Lifecycle implements BeforeAllCallback, BeforeEachCallback, AfterAllCallback {

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
      TestDatabaseConfig.setupH2Database();
    }

    @Override
    public void beforeEach(ExtensionContext context) throws Exception {
      TestDatabase settings = context.getRequiredTestClass().getAnnotation(TestDatabase.class);
      if (settings == null || settings.clearBeforeEach()) {
        TestDatabaseConfig.clearData();
      }
    }

    @Override
    public void afterAll(ExtensionContext context) {
      TestDatabaseConfig.resetDatabaseConfig();
    }
  }
}
