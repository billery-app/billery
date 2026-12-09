package de.billery.api.controller;

import de.billery.api.dto.DunningStageSettings;
import de.billery.document.DunningSettingsService;
import de.billery.tenant.ManagerAccess;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Settings → Mahnungen (#70): the defaults per dunning stage (fee, payment period, letter text).
 * Everyone in the company may read them (the dialog that creates a dunning starts from them);
 * changing them is for the people who manage the company ({@link ManagerAccess}). The mail texts
 * per stage are mail templates ({@code /api/mail/templates}).
 */
@RestController
@RequestMapping("/api/settings/dunning")
public class DunningSettingsController {

  private final DunningSettingsService settings;
  private final ManagerAccess managers;

  /**
   * Creates the controller.
   *
   * @param settings the defaults
   * @param managers who may change them
   */
  public DunningSettingsController(DunningSettingsService settings, ManagerAccess managers) {
    this.settings = settings;
    this.managers = managers;
  }

  /**
   * @return the defaults of every stage, lowest first
   */
  @GetMapping
  public List<DunningStageSettings> get() {
    return settings.all();
  }

  /**
   * Stores the defaults of the given stages.
   *
   * @param body the stages
   * @return the defaults of every stage afterwards
   */
  @PutMapping
  public List<DunningStageSettings> save(@RequestBody List<DunningStageSettings> body) {
    managers.requireManager();
    return settings.save(body);
  }
}
