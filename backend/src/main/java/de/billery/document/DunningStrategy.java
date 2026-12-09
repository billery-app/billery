package de.billery.document;

import java.util.List;

/**
 * Zahlungserinnerung or Mahnung (#70). It is created already issued by {@code DunningService} from
 * an overdue invoice and never changes status afterwards. It has no number of its own: its PDF
 * prints the number of the dunned invoice, hence the number label.
 */
public class DunningStrategy extends BaseDocumentTypeStrategy {

  public DunningStrategy() {
    super(DocumentType.DUNNING, "Mahnung", "Rechnungsnummer");
  }

  @Override
  public int getDefaultStatus() {
    return DocumentStatus.SENT;
  }

  @Override
  public boolean isValidTransition(int fromStatus, int toStatus) {
    return false;
  }

  @Override
  public List<Integer> getAvailableStatuses(int currentStatus) {
    return List.of(currentStatus);
  }
}
