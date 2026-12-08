package de.billery.service;

import de.billery.numbering.NumberPattern;
import de.billery.repository.DocumentNumberSeriesRepository;
import de.billery.repository.UserSettingsRepository;
import java.time.LocalDate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Hands out document numbers in the structure chosen per type ({@link NumberPattern}, #82; by
 * default {@code RE-2026-007}) and builds the version numbers of offers ({@code AN-2026-005/2}).
 */
@Service
public class DocumentNumberService {

  private static final int INITIAL_VERSION = 1;

  private final UserSettingsRepository settingsRepository;
  private final DocumentNumberSeriesRepository seriesRepository;

  /**
   * Creates the service.
   *
   * @param settingsRepository reads the per-type number prefix
   * @param seriesRepository reserves the per-year numbers
   */
  public DocumentNumberService(
      UserSettingsRepository settingsRepository, DocumentNumberSeriesRepository seriesRepository) {
    this.settingsRepository = settingsRepository;
    this.seriesRepository = seriesRepository;
  }

  /**
   * A number just handed out, with where it stands in the order of numbers (the year of its date
   * and its counter), recorded once the document carrying it is saved ({@link #recordOrder}).
   *
   * @param number the document number
   * @param year the year of the document's date
   * @param sequence the counter
   */
  public record DocumentNumber(String number, int year, int sequence) {}

  /**
   * Reserves the next number of a type for today.
   *
   * @param documentTypeId the document type
   * @return the number, e.g. {@code RE-2026-007}
   */
  public String generateDocumentNumber(int documentTypeId) {
    return generateDocumentNumber(documentTypeId, LocalDate.now());
  }

  /**
   * Reserves the next number of a type for a date ({@link #reserve}) and, when the caller's
   * transaction commits, records where it stands in the order of numbers: by then the document
   * carrying it is saved. A rolled-back transaction records nothing.
   *
   * @param documentTypeId the document type
   * @param date the document's date (year and month of the number)
   * @return the number, e.g. {@code RE-2026-007}
   */
  public String generateDocumentNumber(int documentTypeId, LocalDate date) {
    DocumentNumber number = reserve(documentTypeId, date);
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
              recordOrder(number);
            }
          });
    }
    return number.number();
  }

  /**
   * Reserves the next number of a type in the structure the user chose ({@link NumberPattern},
   * #82): the counter of the date's year, or of all years for a counter that never starts again.
   * Invoices are numbered when issued, with their invoice date, so a backdated invoice does not
   * carry next year's number.
   *
   * <p>No number is given twice: one that a document already carries (after the user changed the
   * structure, or from an import) is skipped and the counter moves on. Takes the numbering lock
   * first, so a change of the structure waits for it and it waits for the change.
   *
   * @param documentTypeId the document type
   * @param date the document's date (year and month of the number)
   * @return the number with its year and counter
   * @throws IllegalStateException if no free number is found within 1000 steps
   */
  public DocumentNumber reserve(int documentTypeId, LocalDate date) {
    settingsRepository.lockNumbering(); // one at a time with a change of the structure (#82)
    String prefix = settingsRepository.getPrefixForDocumentType(documentTypeId);
    NumberPattern pattern = patternOf(documentTypeId);
    int seriesYear =
        settingsRepository.isYearlyCounter(documentTypeId) && pattern.hasYear()
            ? date.getYear()
            : 0;
    for (int attempt = 0; attempt < 1000; attempt++) {
      int sequence = seriesRepository.getNextNumber(documentTypeId, seriesYear);
      String number = pattern.format(prefix, date, sequence);
      if (!seriesRepository.isNumberTaken(number)) {
        return new DocumentNumber(number, date.getYear(), sequence);
      }
    }
    throw new IllegalStateException("No free document number for type " + documentTypeId);
  }

  /**
   * The number a type's next document would get, without reserving it (the preview of the form). A
   * number that is taken would be skipped when handed out; the preview does not look for that.
   *
   * @param documentTypeId the document type
   * @param date the date the number would belong to
   * @return the number
   */
  public String preview(int documentTypeId, LocalDate date) {
    NumberPattern pattern = patternOf(documentTypeId);
    boolean yearly = settingsRepository.isYearlyCounter(documentTypeId) && pattern.hasYear();
    int last = seriesRepository.getLastNumber(documentTypeId, yearly ? date.getYear() : 0);
    return pattern.format(
        settingsRepository.getPrefixForDocumentType(documentTypeId), date, last + 1);
  }

  /**
   * Records where a saved document's number stands in the order of numbers (the list sorts by it).
   *
   * @param number a number from {@link #reserve}, now carried by a saved document
   */
  public void recordOrder(DocumentNumber number) {
    seriesRepository.recordOrder(number.number(), number.year(), number.sequence());
  }

  /** The type's stored structure; the default if it cannot be read (never stored that way). */
  private NumberPattern patternOf(int documentTypeId) {
    try {
      return NumberPattern.parse(settingsRepository.getNumberPattern(documentTypeId));
    } catch (IllegalArgumentException e) {
      return NumberPattern.parse(NumberPattern.DEFAULT);
    }
  }

  /**
   * Generates a document number for a new version of an existing document. Format:
   * {PREFIX}-{YEAR}-{NUMBER}/{VERSION} Example: RE-2024-001/2
   *
   * @param baseDocumentNumber the original document number (e.g., RE-2024-001)
   * @param version the version number (1, 2, 3...)
   * @return the versioned document number
   */
  public String generateVersionedNumber(String baseDocumentNumber, int version) {
    if (version <= INITIAL_VERSION) {
      return baseDocumentNumber;
    }
    return String.format("%s/%d", baseDocumentNumber, version);
  }

  /**
   * Extracts the base number from a versioned number. RE-2024-001/2 → RE-2024-001
   *
   * @param versionedNumber the versioned number
   * @return the base number
   */
  public String extractBaseNumber(String versionedNumber) {
    if (versionedNumber == null) {
      return null;
    }
    int slashIndex = versionedNumber.lastIndexOf('/');
    if (slashIndex > 0) {
      return versionedNumber.substring(0, slashIndex);
    }
    return versionedNumber;
  }

  /**
   * Extracts the version from a versioned number. RE-2024-001/2 → 2
   *
   * @param versionedNumber the versioned number
   * @return the version number (1 if no version)
   */
  public int extractVersion(String versionedNumber) {
    if (versionedNumber == null) {
      return 1;
    }
    int slashIndex = versionedNumber.lastIndexOf('/');
    if (slashIndex > 0 && slashIndex < versionedNumber.length() - 1) {
      try {
        return Integer.parseInt(versionedNumber.substring(slashIndex + 1));
      } catch (NumberFormatException e) {
        return 1;
      }
    }
    return 1;
  }

  /**
   * Generates the next version number for an existing document. Finds the current version and
   * increments it.
   *
   * @param documentNumber the current document number
   * @return the next version number string
   */
  public String generateNextVersion(String documentNumber) {
    String baseNumber = extractBaseNumber(documentNumber);
    int currentVersion = extractVersion(documentNumber);
    return generateVersionedNumber(baseNumber, currentVersion + 1);
  }

  /**
   * Checks if a document number is a versioned number.
   *
   * @param documentNumber the document number to check
   * @return true if it contains a version suffix
   */
  public boolean isVersioned(String documentNumber) {
    return documentNumber != null && documentNumber.contains("/");
  }
}
