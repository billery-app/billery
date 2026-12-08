package de.billery.saas;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Scheduled tasks of the SaaS profile: the hourly removal of sign-in records past their retention
 * ({@code SignInLog.prune}), the notices about new terms ({@code LegalNoticeMailer}) and the drafts
 * of recurring invoices ({@code SaasRecurringInvoiceJob}). Self-host and desktop have their own
 * configuration ({@code SchedulingConfig}).
 */
@Configuration
@Profile("saas")
@EnableScheduling
public class SaasSchedulingConfig {}
