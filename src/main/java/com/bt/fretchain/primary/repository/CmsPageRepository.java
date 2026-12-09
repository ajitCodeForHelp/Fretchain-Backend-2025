package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.CmsPage;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CmsPageRepository extends JpaRepository<CmsPage, Long> {
    Optional<CmsPage> findBySlugAndDeletedFalse(String slug);
    List<CmsPage> findByDeletedFalseOrderBySortOrderAscSlugAsc();
}
