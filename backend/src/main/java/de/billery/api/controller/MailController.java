package de.billery.api.controller;

import de.billery.api.error.ApiException;
import de.billery.api.error.ErrorCode;
import de.billery.api.error.RequestErrorCode;
import de.billery.config.DemoMode;
import de.billery.mail.MailAccountService;
import de.billery.mail.MailTemplateService;
import de.billery.tenant.ManagerAccess;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Einstellungen → E-Mail-Versand: the company's own SMTP accounts and the templates of the mails to
 * customers. Everyone sees sender identities for the send dialog. Only managers see connection
 * details, change accounts and templates or send test mail. Passwords are never returned ({@link
 * ManagerAccess}: owners and administrators in SaaS).
 */
@RestController
@RequestMapping("/api/mail")
public class MailController {

  private final MailAccountService accounts;
  private final MailTemplateService templates;
  private final ManagerAccess managers;
  private final DemoMode demo;

  /**
   * @param accounts the SMTP accounts
   * @param templates subject and text per kind of document
   * @param managers who may change them
   * @param demo the public demo, which offers no mail accounts (any visitor could make the server
   *     connect to any host)
   */
  public MailController(
      MailAccountService accounts,
      MailTemplateService templates,
      ManagerAccess managers,
      DemoMode demo) {
    this.accounts = accounts;
    this.templates = templates;
    this.managers = managers;
    this.demo = demo;
  }

  /**
   * What this installation allows, and the templates.
   *
   * @return {@code passwordsStorable}, {@code restricted}, {@code templates}
   */
  @GetMapping("/settings")
  public Map<String, Object> settings() {
    MailAccountService.Capabilities capabilities = accounts.capabilities();
    return Map.of(
        "passwordsStorable", capabilities.passwordsStorable(),
        "restricted", capabilities.restricted(),
        "templates", templates.all());
  }

  /**
   * Stores the templates.
   *
   * @param body templates keyed by kind ({@code invoice}, {@code credit_note}, {@code offer},
   *     {@code cost_calculation}, and per dunning stage {@code reminder}, {@code dunning_1}, {@code
   *     dunning_2})
   * @return every template afterwards
   */
  @PutMapping("/templates")
  public Map<String, MailTemplateService.Template> saveTemplates(
      @RequestBody Map<String, MailTemplateService.Template> body) {
    managers.requireManager();
    return templates.save(body);
  }

  /**
   * @return sender identities, default first, with SMTP details only for managers
   */
  @GetMapping("/accounts")
  public List<MailAccountService.AccountView> list() {
    List<MailAccountService.AccountView> views = accounts.list();
    return managers.canManageSettings()
        ? views
        : views.stream().map(MailAccountService.AccountView::senderOnly).toList();
  }

  /**
   * Adds an account.
   *
   * @param input the settings
   * @return 201 with the account
   */
  @PostMapping("/accounts")
  public ResponseEntity<MailAccountService.AccountView> create(
      @RequestBody MailAccountService.AccountInput input) {
    managers.requireManager();
    demo.refuse(ErrorCode.DEMO_MAIL_DISABLED);
    return ResponseEntity.status(HttpStatus.CREATED).body(accounts.create(input));
  }

  /**
   * Changes an account.
   *
   * @param id the account
   * @param input the settings; a missing password keeps the stored one
   * @return the account, 404 if the company has none with this id
   */
  @PutMapping("/accounts/{id}")
  public ResponseEntity<MailAccountService.AccountView> update(
      @PathVariable int id, @RequestBody MailAccountService.AccountInput input) {
    managers.requireManager();
    demo.refuse(ErrorCode.DEMO_MAIL_DISABLED);
    MailAccountService.AccountView updated = accounts.update(id, input);
    if (updated == null) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_MAIL_ACCOUNT);
    }
    return ResponseEntity.ok(updated);
  }

  /**
   * Deletes an account.
   *
   * @param id the account
   * @return 204, or 404
   */
  @DeleteMapping("/accounts/{id}")
  public ResponseEntity<Void> delete(@PathVariable int id) {
    managers.requireManager();
    if (!accounts.delete(id)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_MAIL_ACCOUNT);
    }
    return ResponseEntity.noContent().build();
  }

  /**
   * Makes an account the default of the send dialog.
   *
   * @param id the account
   * @return 204, or 404
   */
  @PostMapping("/accounts/{id}/default")
  public ResponseEntity<Void> makeDefault(@PathVariable int id) {
    managers.requireManager();
    if (!accounts.makeDefault(id)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_MAIL_ACCOUNT);
    }
    return ResponseEntity.noContent().build();
  }

  /**
   * Sends a test mail through the account to its own sender address.
   *
   * @param id the account
   * @return 204 when sent, 404, or 502 with the reason
   */
  @PostMapping("/accounts/{id}/test")
  public ResponseEntity<Void> test(@PathVariable int id) {
    managers.requireManager();
    demo.refuse(ErrorCode.DEMO_MAIL_DISABLED);
    if (!accounts.test(id)) {
      throw ApiException.notFound(RequestErrorCode.NOT_FOUND_MAIL_ACCOUNT);
    }
    return ResponseEntity.noContent().build();
  }
}
