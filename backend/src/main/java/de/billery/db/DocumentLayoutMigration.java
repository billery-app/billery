package de.billery.db;

import de.billery.repository.InvoiceTemplateRepository;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Desktop counterpart of V16. Only the first document keeps each shared private layout. */
final class DocumentLayoutMigration {

  private DocumentLayoutMigration() {}

  /** Rebinds duplicate references atomically without regenerating any saved document snapshot. */
  static void splitSharedLayouts() {
    DataSource source = Database.dataSource();
    JdbcClient jdbc = JdbcClient.create(source);
    InvoiceTemplateRepository templates = new InvoiceTemplateRepository(jdbc);
    new TransactionTemplate(new JdbcTransactionManager(source))
        .executeWithoutResult(
            status -> {
              List<Binding> duplicates =
                  jdbc.sql(
                          """
                          SELECT id, template_id FROM (
                              SELECT i.id, i.template_id,
                                     ROW_NUMBER() OVER (PARTITION BY i.template_id ORDER BY i.id) AS position_in_group
                              FROM invoice i JOIN invoice_template t ON t.id = i.template_id
                              WHERE t.is_document_specific
                          ) layouts WHERE position_in_group > 1
                          """)
                      .query((rs, row) -> new Binding(rs.getInt("id"), rs.getInt("template_id")))
                      .list();
              for (Binding binding : duplicates) {
                jdbc.sql("UPDATE invoice SET template_id = :layout WHERE id = :id")
                    .param("layout", templates.copyForDocument(binding.templateId()))
                    .param("id", binding.id())
                    .update();
              }
            });
  }

  private record Binding(int id, int templateId) {}
}
