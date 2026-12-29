-- Keep the first binding per private layout. Rebind the others without touching frozen snapshots.
DO $$
DECLARE
    binding RECORD;
    layout_id INT;
BEGIN
    FOR binding IN
        SELECT * FROM (
            SELECT i.tenant_id, i.id, i.template_id,
                   row_number() OVER (PARTITION BY i.tenant_id, i.template_id ORDER BY i.id) AS ordinal
            FROM invoice i
            JOIN invoice_template t ON t.tenant_id = i.tenant_id AND t.id = i.template_id
            WHERE t.is_document_specific = 1
        ) layouts WHERE ordinal > 1
    LOOP
        INSERT INTO invoice_template (
            tenant_id, name, document_type_id, template_format, html_content, binary_content,
            file_name, css_content, header_html, footer_html, margin_top_mm,
            margin_bottom_mm, margin_left_mm, margin_right_mm, blocks, is_document_specific)
        SELECT tenant_id, name, document_type_id, template_format, html_content, binary_content,
               file_name, css_content, header_html, footer_html, margin_top_mm,
               margin_bottom_mm, margin_left_mm, margin_right_mm, blocks, is_document_specific
        FROM invoice_template WHERE tenant_id = binding.tenant_id AND id = binding.template_id
        RETURNING id INTO STRICT layout_id;

        UPDATE invoice SET template_id = layout_id
        WHERE tenant_id = binding.tenant_id AND id = binding.id;
    END LOOP;
END $$;
