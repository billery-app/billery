package de.billery.statistics;

import de.billery.data.Article;
import de.billery.data.InvoiceItem;
import de.billery.document.DocumentNotFoundException;
import de.billery.repository.ArticleRepository;
import de.billery.repository.InvoiceItemRepository;
import de.billery.repository.InvoiceRepository;
import de.billery.repository.PostCalculationRepository;
import de.billery.repository.PostCalculationRepository.Entry;
import de.billery.statistics.PostCalculation.PostCalculationPage;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Loads plans, issued items and article costs in batches for both report views. */
@Service
public class PostCalculationService {
  private final PostCalculationRepository reports;
  private final InvoiceItemRepository items;
  private final ArticleRepository articles;
  private final InvoiceRepository invoices;

  public PostCalculationService(
      PostCalculationRepository reports,
      InvoiceItemRepository items,
      ArticleRepository articles,
      InvoiceRepository invoices) {
    this.reports = reports;
    this.items = items;
    this.articles = articles;
    this.invoices = invoices;
  }

  /** A known plan without any issued invoice has no comparison yet. */
  public Optional<PostCalculation> detail(int id) {
    List<PostCalculation> result = compare(List.of(id), true);
    if (result.isEmpty() && invoices.findById(id) == null) {
      throw new DocumentNotFoundException(id);
    }
    return result.stream().findFirst();
  }

  /** Latest invoice selects the period, the comparison always covers the entire job. */
  public PostCalculationPage page(LocalDate from, LocalDate to, int page, int size) {
    List<Integer> ids = reports.page(from, to, page * size, size + 1);
    return new PostCalculationPage(
        compare(ids.stream().limit(size).toList(), false), ids.size() > size);
  }

  private List<PostCalculation> compare(List<Integer> ids, boolean detail) {
    List<Entry> entries = reports.entries(ids);
    if (entries.isEmpty()) {
      return List.of();
    }
    Map<Integer, List<Entry>> jobs = entries.stream().collect(Collectors.groupingBy(Entry::planId));
    Set<Integer> documents = new HashSet<>(ids);
    Set<Integer> articleIds = new HashSet<>();
    for (Entry entry : entries) {
      documents.add(entry.invoiceId());
    }
    Map<Integer, List<InvoiceItem>> trees = items.findGroupedByInvoiceIds(documents);
    for (Entry entry : entries) {
      collectArticles(trees.getOrDefault(entry.invoiceId(), List.of()), articleIds);
    }
    Map<Integer, Article> catalog =
        articles.findByIds(List.copyOf(articleIds)).stream()
            .collect(Collectors.toMap(Article::getId, Function.identity()));
    List<PostCalculation> result = new ArrayList<>();
    for (int id : ids) {
      if (jobs.containsKey(id)) {
        result.add(new JobComparison(catalog).compare(jobs.get(id), trees, detail));
      }
    }
    return result;
  }

  private static void collectArticles(List<InvoiceItem> lines, Set<Integer> ids) {
    for (InvoiceItem line : lines) {
      if (line.isArticle() && line.getItemId() > 0) {
        ids.add(line.getItemId());
      }
      if (line.getChildren() != null) {
        collectArticles(line.getChildren(), ids);
      }
    }
  }
}
