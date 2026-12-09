package de.billery.api.dto;

import java.math.BigDecimal;

/**
 * The defaults of one dunning stage (#70), which prefill the dialog that creates a dunning.
 *
 * @param stage 0 Zahlungserinnerung, 1 = 1. Mahnung, 2 = 2. Mahnung
 * @param fee the default fee, 0 or more
 * @param days the default payment period in days from the letter's date, 1 to 365
 * @param text the default letter text with {@code {{variables}}}
 */
public record DunningStageSettings(int stage, BigDecimal fee, int days, String text) {}
