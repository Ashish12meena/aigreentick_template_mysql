package com.apargo.services.template.domain.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.apargo.services.template.domain.model.TemplateStatusHistory;

/** Append-only history of template status, quality and category (doc 98 task 1.2). */
@Repository
public interface TemplateStatusHistoryRepository extends JpaRepository<TemplateStatusHistory, Long> {
}
