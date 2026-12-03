package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.DuplicateResourceException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.CouponDTO;
import com.bt.fretchain.primary.mapper.CouponMapper;
import com.bt.fretchain.primary.pojo.Coupon;
import com.bt.fretchain.primary.pojo.RestaurantMaster;
import com.bt.fretchain.primary.pojo.ShopMaster;
import com.bt.fretchain.primary.pojo.enums.DeliveryService;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.CouponDiscountType;
import com.bt.fretchain.primary.repository.CouponRepository;
import com.bt.fretchain.primary.service.CouponService;
import com.bt.fretchain.utils.PaginationUtils;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

@Service
@RequiredArgsConstructor
public class CouponServiceImpl implements CouponService {

    private final CouponRepository couponRepository;

    private final CouponMapper couponMapper;

    @Override
    public CouponDTO.Detail save(
            CouponDTO.SaveOrUpdate request,
            SystemUser user
    ) {
        validateDuplicate(request);
        validateCoupon(request);

        Coupon entity = couponMapper.toEntity(request);

        entity.setCouponCode(request.getCouponCode().trim().toUpperCase());
        entity.setUsedCount(0);
        entity.setCreatedBy(user.getRecordId());
        entity.setModifiedBy(user.getRecordId());

        return detail(couponRepository.save(entity));
    }

    @Override
    public CouponDTO.Detail update(
            String uuid,
            CouponDTO.SaveOrUpdate request,
            SystemUser user
    ) {
        validateCoupon(request);

        Coupon entity =
                couponRepository.findByUuidAndDeletedFalse(uuid)
                        .orElseThrow(() ->
                                new ResourceNotFoundException("record.notfound")
                        );

        validateDuplicateForUpdate(request, entity);

        java.util.Set<DeliveryService> keep = entity.ownedByStore() ? new LinkedHashSet<>(entity.getAppliesTo()) : null;
        couponMapper.updateEntityFromDto(request, entity);
        if (keep != null) {
            entity.setAppliesTo(keep);   // a store's coupon stays limited to that store's order type
        }

        entity.setCouponCode(request.getCouponCode().trim().toUpperCase());
        entity.setModifiedBy(user.getRecordId());

        return detail(couponRepository.save(entity));
    }

    @Override
    public CouponDTO.Detail getById(String uuid) {

        Coupon entity =
                couponRepository.findByUuidAndDeletedFalse(uuid)
                        .orElseThrow(() ->
                                new ResourceNotFoundException("record.notfound")
                        );

        return detail(entity);
    }

    @Override
    public void updateStatus(
            String uuid,
            Boolean active,
            SystemUser user
    ) {
        Coupon entity =
                couponRepository.findByUuidAndDeletedFalse(uuid)
                        .orElseThrow(() ->
                                new ResourceNotFoundException("record.notfound")
                        );

        entity.setActive(active);
        entity.setModifiedBy(user.getRecordId());

        couponRepository.save(entity);
    }

    @Override
    public DataTableResponsePacket<CouponDTO.Detail> getListData(
            CouponDTO.ListOrSearchData request
    ) {
        Pageable pageable = pageRequestCreate(request);

        Specification<Coupon> specification =
                createFilterOrSearch(request);

        Page<Coupon> page =
                couponRepository.findAll(specification, pageable);

        return PaginationUtils.createResponse(
                page.map(this::detail)
        );
    }

    // ---------------------------------------------------------------- store-owned coupons

    /** A coupon of a shop or restaurant: it works for that store's orders only and the store funds the discount. */
    @org.springframework.transaction.annotation.Transactional
    public CouponDTO.Detail saveForStore(ShopMaster shop, RestaurantMaster restaurant, CouponDTO.SaveOrUpdate request, SystemUser user) {
        validateDuplicate(request);
        validateCoupon(request);
        Coupon entity = couponMapper.toEntity(request);
        entity.setCouponCode(request.getCouponCode().trim().toUpperCase());
        entity.setUsedCount(0);
        ownTo(entity, shop, restaurant);
        entity.setCreatedBy(user.getRecordId());
        entity.setModifiedBy(user.getRecordId());
        return detail(couponRepository.save(entity));
    }

    @org.springframework.transaction.annotation.Transactional
    public CouponDTO.Detail updateForStore(ShopMaster shop, RestaurantMaster restaurant, String uuid, CouponDTO.SaveOrUpdate request, SystemUser user) {
        validateCoupon(request);
        Coupon entity = ownCoupon(shop, restaurant, uuid);
        validateDuplicateForUpdate(request, entity);
        couponMapper.updateEntityFromDto(request, entity);
        entity.setCouponCode(request.getCouponCode().trim().toUpperCase());
        ownTo(entity, shop, restaurant);   // the store and the order type can never be changed
        entity.setModifiedBy(user.getRecordId());
        return detail(couponRepository.save(entity));
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public CouponDTO.Detail getForStore(ShopMaster shop, RestaurantMaster restaurant, String uuid) {
        return detail(ownCoupon(shop, restaurant, uuid));
    }

    @org.springframework.transaction.annotation.Transactional
    public void statusForStore(ShopMaster shop, RestaurantMaster restaurant, String uuid, Boolean active, SystemUser user) {
        Coupon entity = ownCoupon(shop, restaurant, uuid);
        entity.setActive(active);
        entity.setModifiedBy(user.getRecordId());
        couponRepository.save(entity);
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public DataTableResponsePacket<CouponDTO.Detail> listForStore(ShopMaster shop, RestaurantMaster restaurant, CouponDTO.ListOrSearchData request) {
        Specification<Coupon> mine = (root, query, cb) -> shop != null
                ? cb.equal(root.get("shop").get("recordId"), shop.getRecordId())
                : cb.equal(root.get("restaurant").get("recordId"), restaurant.getRecordId());
        Page<Coupon> page = couponRepository.findAll(createFilterOrSearch(request).and(mine), pageRequestCreate(request));
        return PaginationUtils.createResponse(page.map(this::detail));
    }

    /** Links the coupon to the store and limits it to the store's own order type. */
    private void ownTo(Coupon entity, ShopMaster shop, RestaurantMaster restaurant) {
        entity.setShop(shop);
        entity.setRestaurant(restaurant);
        entity.setFundedBy(com.bt.fretchain.primary.pojo.enums.CouponFunding.STORE);   // a store's own coupon is paid by the store
        entity.setStoreSharePercent(null);
        entity.setAppliesTo(new LinkedHashSet<>(java.util.List.of(shop != null ? DeliveryService.SHOP_DELIVERY : DeliveryService.FOOD_DELIVERY)));
    }

    /** The coupon, only when it belongs to this store (another store's coupon reads as "not found"). */
    private Coupon ownCoupon(ShopMaster shop, RestaurantMaster restaurant, String uuid) {
        Coupon c = couponRepository.findByUuidAndDeletedFalse(uuid).orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        boolean mine = shop != null
                ? c.getShop() != null && c.getShop().getRecordId().equals(shop.getRecordId())
                : c.getRestaurant() != null && c.getRestaurant().getRecordId().equals(restaurant.getRecordId());
        if (!mine) {
            throw new ResourceNotFoundException("record.notfound");
        }
        return c;
    }

    /** The coupon as the screens read it, with the owning store (if any). */
    private CouponDTO.Detail detail(Coupon c) {
        CouponDTO.Detail d = couponMapper.toDetailDto(c);
        d.setAppliesTo(c.getAppliesTo() == null ? new LinkedHashSet<>() : new LinkedHashSet<>(c.getAppliesTo()));
        if (c.getShop() != null) {
            d.setStoreType("SHOP");
            d.setStoreUuid(c.getShop().getUuid());
            d.setStoreName(c.getShop().getNameEn());
        } else if (c.getRestaurant() != null) {
            d.setStoreType("RESTAURANT");
            d.setStoreUuid(c.getRestaurant().getUuid());
            d.setStoreName(c.getRestaurant().getNameEn());
        }
        return d;
    }

    private void validateDuplicate(
            CouponDTO.SaveOrUpdate request
    ) {
        couponRepository
                .findByCouponCodeIgnoreCaseAndDeletedFalse(
                        request.getCouponCode().trim()
                )
                .ifPresent(c -> {
                    throw new DuplicateResourceException("coupon.code.exists");
                });
    }

    private void validateDuplicateForUpdate(
            CouponDTO.SaveOrUpdate request,
            Coupon entity
    ) {
        couponRepository
                .findByCouponCodeIgnoreCaseAndDeletedFalse(
                        request.getCouponCode().trim()
                )
                .ifPresent(c -> {
                    if (!c.getRecordId().equals(entity.getRecordId())) {
                        throw new DuplicateResourceException("coupon.code.exists");
                    }
                });
    }

    private void validateCoupon(
            CouponDTO.SaveOrUpdate request
    ) {
        // an empty limit arrives as 0 from some screens: 0 means "no limit" (never "used up" / "capped at nothing")
        if (request.getUsageLimit() != null && request.getUsageLimit() <= 0) request.setUsageLimit(null);
        if (request.getPerCustomerLimit() != null && request.getPerCustomerLimit() <= 0) request.setPerCustomerLimit(null);
        if (request.getMaxDiscountAmount() != null && request.getMaxDiscountAmount().signum() <= 0) request.setMaxDiscountAmount(null);
        if (request.getMinimumOrderAmount() != null && request.getMinimumOrderAmount().signum() <= 0) request.setMinimumOrderAmount(null);
        if (request.getStartDate() != null
                && request.getEndDate() != null
                && request.getStartDate().isAfter(request.getEndDate())) {

            throw new BadRequestException("date.range.invalid");
        }

        if (request.getDiscountValue() != null
                && request.getDiscountValue()
                .compareTo(BigDecimal.ZERO) <= 0) {

            throw new BadRequestException("discount.value.invalid");
        }

        if (request.getDiscountType() == CouponDiscountType.PERCENTAGE
                && request.getDiscountValue() != null
                && request.getDiscountValue()
                .compareTo(BigDecimal.valueOf(100)) > 0) {

            throw new BadRequestException("discount.percentage.invalid");
        }

        if (request.getStoreSharePercent() != null
                && (request.getStoreSharePercent().compareTo(BigDecimal.ZERO) < 0
                || request.getStoreSharePercent().compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new BadRequestException("discount.percentage.invalid");
        }

        if (request.getUsageLimit() != null
                && request.getUsageLimit() < 0) {

            throw new BadRequestException("usage.limit.invalid");
        }

        if (request.getPerCustomerLimit() != null
                && request.getPerCustomerLimit() < 1) {

            throw new BadRequestException("per.customer.limit.invalid");
        }
    }

    private Pageable pageRequestCreate(
            CouponDTO.ListOrSearchData request
    ) {
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");

        if (request.getSort() != null
                && request.getSort().getField() != null
                && !request.getSort().getField().isBlank()) {

            Sort.Direction direction =
                    "asc".equalsIgnoreCase(request.getSort().getDirection())
                            ? Sort.Direction.ASC
                            : Sort.Direction.DESC;

            sort = Sort.by(direction, request.getSort().getField());
        }

        return PageRequest.of(
                request.getPageNumber(),
                request.getPageSize(),
                sort
        );
    }

    private Specification<Coupon> createFilterOrSearch(
            CouponDTO.ListOrSearchData request
    ) {
        return (root, query, cb) -> {

            List<Predicate> predicates = new ArrayList<>();

            predicates.add(cb.equal(root.get("deleted"), false));

            if (request.getSearch() != null
                    && !request.getSearch().trim().isEmpty()) {

                String search =
                        "%" + request.getSearch().toLowerCase() + "%";

                predicates.add(
                        cb.or(
                                cb.like(cb.lower(root.get("couponCode")), search),
                                cb.like(cb.lower(root.get("titleEn")), search),
                                cb.like(cb.lower(root.get("titleFr")), search)
                        )
                );
            }

            if (request.getFilters() != null) {

                if (request.getFilters().getActive() != null) {
                    predicates.add(
                            cb.equal(
                                    root.get("active"),
                                    request.getFilters().getActive()
                            )
                    );
                }

                if (request.getFilters().getDiscountType() != null) {
                    predicates.add(
                            cb.equal(
                                    root.get("discountType"),
                                    request.getFilters().getDiscountType()
                            )
                    );
                }
            }

            if (request.getDateFilter() != null) {

                if (request.getDateFilter().getFrom() != null) {
                    predicates.add(
                            cb.greaterThanOrEqualTo(
                                    root.get("createdAt"),
                                    request.getDateFilter()
                                            .getFrom()
                                            .atStartOfDay()
                            )
                    );
                }

                if (request.getDateFilter().getTo() != null) {
                    predicates.add(
                            cb.lessThanOrEqualTo(
                                    root.get("createdAt"),
                                    request.getDateFilter()
                                            .getTo()
                                            .atTime(23, 59, 59)
                            )
                    );
                }
            }

            return cb.and(
                    predicates.toArray(new Predicate[0])
            );
        };
    }
}