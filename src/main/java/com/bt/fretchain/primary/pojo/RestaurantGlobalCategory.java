package com.bt.fretchain.primary.pojo;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

/**
 * Platform-level (admin managed) category - in practice the cuisine - used to
 * bifurcate restaurants, e.g. Pizza, Biryani, Chinese, North Indian, Desserts.
 *
 * A restaurant is assigned one or more of these at creation time
 * (see {@link RestaurantMaster#getGlobalCategories()}). The customer home screen shows
 * them as chips and the nearby-store list can be filtered by them.
 */
@Getter
@Setter
@Entity
@Table(
    name = "restaurant_global_category",
    indexes = {
        @Index(name = "idx_restaurant_gcat_name", columnList = "name_en")
    }
)
public class RestaurantGlobalCategory extends BaseEntity {

    @Column(name = "name_en", nullable = false, length = 150)
    private String nameEn;

    @Column(name = "name_fr", length = 150)
    private String nameFr;

    @Column(name = "description_en", columnDefinition = "TEXT")
    private String descriptionEn;

    @Column(name = "description_fr", columnDefinition = "TEXT")
    private String descriptionFr;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    /** VAT % on the items of this category (e.g. 0 for basic food, 19.25 for most goods). Empty = the platform VAT rule decides. */
    @Column(name = "tax_percent", precision = 5, scale = 2)
    private java.math.BigDecimal taxPercent;


    @Column(name = "display_order", nullable = false)
    private Integer displayOrder = 0;
}
