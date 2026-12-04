package com.apargo.services.template.domain.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.apargo.services.template.domain.model.WhatsappTemplateShortLink;

/**
 * Click-tracking short links on template buttons (doc 84). Rows are written through
 * {@code WhatsappTemplate.shortLinks} (cascade); this repository is for the checks that must not
 * load a whole template.
 */
@Repository
public interface WhatsappTemplateShortLinkRepository extends JpaRepository<WhatsappTemplateShortLink, Long> {

    /** Rows holding any of these short links, on any template, soft-deleted ones included. */
    List<WhatsappTemplateShortLink> findByShortLinkIdIn(Collection<String> shortLinkIds);

    /** Whether the template has any tracked button. Usable outside a transaction. */
    boolean existsByTemplateId(Long templateId);
}
