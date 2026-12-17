package de.billery.api.dto;

import java.util.List;

/**
 * A service package (#143): a named set of catalog lines that the document editor inserts at once.
 * The inserted lines are ordinary lines; the document keeps no link to the package.
 *
 * @param id the database id (ignored on create and update)
 * @param name shown in the catalog and the editor's picker, at most 120 characters
 * @param description optional, for the catalog only (never printed)
 * @param lines the top-level lines in order, each with its sub-lines
 */
public record ServicePackageDto(
    Integer id, String name, String description, List<ServicePackageLineDto> lines) {

  /** A missing list is an empty one. */
  public ServicePackageDto {
    lines = lines == null ? List.of() : lines;
  }
}
