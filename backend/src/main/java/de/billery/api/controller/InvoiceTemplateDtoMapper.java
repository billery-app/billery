package de.billery.api.controller;

import de.billery.api.dto.InvoiceTemplateDto;
import de.billery.data.InvoiceTemplate;

/** Converts template payloads. The controller enforces the stored scope on updates. */
final class InvoiceTemplateDtoMapper {
  private InvoiceTemplateDtoMapper() {}

  /** Includes scope so the editor can distinguish document layouts. */
  static InvoiceTemplateDto toDto(InvoiceTemplate template) {
    return new InvoiceTemplateDto(
        template.getId(),
        template.getName(),
        template.getDocumentTypeId(),
        template.getHtmlContent(),
        template.getCssContent(),
        template.getHeaderHtml(),
        template.getFooterHtml(),
        template.isDefault(),
        template.getMarginTopMm(),
        template.getMarginBottomMm(),
        template.getMarginLeftMm(),
        template.getMarginRightMm(),
        template.getCreatedAt(),
        template.getUpdatedAt(),
        template.getBlocks(),
        template.isDocumentSpecific());
  }

  /** Applies the editor defaults to an incoming payload. */
  static InvoiceTemplate fromDto(InvoiceTemplateDto dto) {
    InvoiceTemplate template = new InvoiceTemplate();
    template.setId(dto.id() != null ? dto.id() : 0);
    template.setName(dto.name());
    template.setDocumentTypeId(dto.documentTypeId() != null ? dto.documentTypeId() : 1);
    template.setHtmlContent(dto.htmlContent());
    template.setCssContent(dto.cssContent());
    template.setHeaderHtml(dto.headerHtml());
    template.setFooterHtml(dto.footerHtml());
    template.setDefault(Boolean.TRUE.equals(dto.isDefault()));
    template.setMarginTopMm(dto.marginTopMm() != null ? dto.marginTopMm() : 10);
    template.setMarginBottomMm(dto.marginBottomMm() != null ? dto.marginBottomMm() : 10);
    template.setMarginLeftMm(dto.marginLeftMm() != null ? dto.marginLeftMm() : 10);
    template.setMarginRightMm(dto.marginRightMm() != null ? dto.marginRightMm() : 10);
    template.setBlocks(dto.blocks());
    template.setDocumentSpecific(Boolean.TRUE.equals(dto.documentSpecific()));
    return template;
  }
}
