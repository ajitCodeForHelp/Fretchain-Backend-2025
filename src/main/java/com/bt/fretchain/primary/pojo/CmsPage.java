package com.bt.fretchain.primary.pojo;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * A page of text the admin keeps in the panel (terms, privacy policy ...) and the apps and the website show.
 * The text is written in a small Markdown subset (headings, lists, bold, links) so it looks the same everywhere.
 */
@Entity
@Table(name = "cms_pages", uniqueConstraints = @UniqueConstraint(name = "uk_cms_slug", columnNames = "slug"))
@Getter
@Setter
public class CmsPage extends BaseEntity {

    @Column(name = "slug", nullable = false, length = 80)
    private String slug;

    /** CUSTOMER, DRIVER or ALL: which app lists the page. */
    @Column(name = "audience", nullable = false, length = 12)
    private String audience = "ALL";

    @Column(name = "sort_order")
    private Integer sortOrder = 0;

    @Column(name = "title_en", length = 200)
    private String titleEn;

    @Column(name = "title_fr", length = 200)
    private String titleFr;

    @Column(name = "content_en", columnDefinition = "MEDIUMTEXT")
    private String contentEn;

    @Column(name = "content_fr", columnDefinition = "MEDIUMTEXT")
    private String contentFr;

    @Column(name = "published")
    private Boolean published = true;

    /** Raised on every save, so the admin can see how many times the text was revised. */
    @Column(name = "version")
    private Integer version = 1;
}
