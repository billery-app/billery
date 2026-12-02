package de.billery.tour;

import de.billery.api.dto.InvoiceDto;
import de.billery.data.Article;
import de.billery.data.Customer;
import de.billery.data.Owner;
import de.billery.data.Service;
import java.util.Map;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;

/**
 * Notes in {@link TourRecords} what a create request of the interactive first steps created: a
 * successful {@code POST} to one of the create endpoints that carries {@link TourRecords#HEADER}.
 * It reads the id from the answer, so only the record this very request created is marked; error
 * answers carry no such body and mark nothing.
 */
@ControllerAdvice
public class TourRecordAdvice implements ResponseBodyAdvice<Object> {

  private static final Map<String, TourRecords.Kind> CREATE_PATHS =
      Map.of(
          "/api/owners", TourRecords.Kind.OWNER,
          "/api/customers", TourRecords.Kind.CUSTOMER,
          "/api/articles", TourRecords.Kind.ARTICLE,
          "/api/services", TourRecords.Kind.SERVICE,
          "/api/invoices", TourRecords.Kind.DOCUMENT);

  private final TourRecords records;

  /**
   * Creates the advice.
   *
   * @param records where the created records are noted
   */
  public TourRecordAdvice(TourRecords records) {
    this.records = records;
  }

  @Override
  public boolean supports(
      MethodParameter returnType, Class<? extends HttpMessageConverter<?>> converterType) {
    return true;
  }

  @Override
  public Object beforeBodyWrite(
      Object body,
      MethodParameter returnType,
      MediaType selectedContentType,
      Class<? extends HttpMessageConverter<?>> selectedConverterType,
      ServerHttpRequest request,
      ServerHttpResponse response) {
    if (HttpMethod.POST.equals(request.getMethod())
        && "1".equals(request.getHeaders().getFirst(TourRecords.HEADER))) {
      TourRecords.Kind kind = CREATE_PATHS.get(request.getURI().getPath());
      Integer id = kind == null ? null : createdId(kind, body);
      if (id != null) {
        records.note(kind, id);
      }
    }
    return body;
  }

  /** The id of the record a create endpoint answered with, or {@code null}. */
  private static Integer createdId(TourRecords.Kind kind, Object body) {
    return switch (kind) {
      case OWNER -> body instanceof Owner owner ? owner.getId() : null;
      case CUSTOMER -> body instanceof Customer customer ? customer.getId() : null;
      case ARTICLE -> body instanceof Article article ? article.getId() : null;
      case SERVICE -> body instanceof Service service ? service.getId() : null;
      case DOCUMENT -> body instanceof InvoiceDto document ? document.id() : null;
    };
  }
}
