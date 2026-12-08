package de.billery.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Scheduled tasks of self-host and desktop: the drafts of recurring invoices ({@code
 * RecurringInvoiceJob}, #71). The SaaS profile has its own configuration ({@code
 * SaasSchedulingConfig}).
 */
@Configuration
@Profile("!saas")
@EnableScheduling
public class SchedulingConfig {}
