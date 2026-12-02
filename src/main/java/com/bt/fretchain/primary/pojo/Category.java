package com.bt.fretchain.primary.pojo;

import com.bt.fretchain.primary.pojo.enums.FreightOrderType;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Entity
@Table(name = "categories")
@Getter
@Setter
public class Category extends BaseEntity {

    @Column(name = "name_en", nullable = false, length = 255)
    private String nameEn;

    @Column(name = "name_fr", nullable = false, length = 255)
    private String nameFr;

    @Column(name = "description_en", columnDefinition = "TEXT")
    private String descriptionEn;

    @Column(name = "description_fr", columnDefinition = "TEXT")
    private String descriptionFr;

    @Column(name = "image_url")
    private String imageUrl;

    @OneToMany(
            mappedBy = "category",
            cascade = CascadeType.ALL,
            orphanRemoval = true,
            fetch = FetchType.LAZY
    )
    private List<SubCategory> subCategories;

    @Enumerated(EnumType.STRING)
    @Column(name = "order_type", nullable = false, length = 50)
    private FreightOrderType orderType;

    /** Insurance is compulsory for this cargo category (the customer cannot untick it and must declare the cargo value). */
    @Column(name = "insurance_required")
    private Boolean insuranceRequired = false;
}
