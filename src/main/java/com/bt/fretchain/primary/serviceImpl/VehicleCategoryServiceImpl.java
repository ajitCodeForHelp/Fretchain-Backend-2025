package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.bean.KeyValueDto;
import com.bt.fretchain.exception.DuplicateResourceException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.VehicleCategoryDTO;
import com.bt.fretchain.primary.mapper.VehicleCategoryMapper;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.repository.CategoryRepository;
import com.bt.fretchain.primary.repository.SubCategoryRepository;
import com.bt.fretchain.primary.repository.VehicleCategoryRepository;
import com.bt.fretchain.primary.repository.VehicleTypeRepository;
import com.bt.fretchain.primary.service.VehicleCategoryService;
import com.bt.fretchain.utils.PaginationUtils;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class VehicleCategoryServiceImpl implements VehicleCategoryService {

    private final VehicleCategoryRepository vehicleCategoryRepository;
    private final VehicleTypeRepository vehicleTypeRepository;
    private final CategoryRepository categoryRepository;
    private final SubCategoryRepository subCategoryRepository;
    private final VehicleCategoryMapper vehicleCategoryMapper;

    @Override
    public VehicleCategoryDTO.Detail save(
            VehicleCategoryDTO.SaveOrUpdate request,
            SystemUser user
    ) {
        validateDuplicate(request);

        VehicleCategory entity = vehicleCategoryMapper.toEntity(request);

        setRelations(entity, request);

        entity.setCreatedBy(user.getRecordId());
        entity.setModifiedBy(user.getRecordId());

        VehicleCategory saved = vehicleCategoryRepository.save(entity);

        return vehicleCategoryMapper.toDetailDto(saved);
    }

    @Override
    public VehicleCategoryDTO.Detail update(
            String uuid,
            VehicleCategoryDTO.SaveOrUpdate request,
            SystemUser user
    ) {
        VehicleCategory entity = vehicleCategoryRepository
                .findByUuidAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));

        validateDuplicateForUpdate(request, entity);

        vehicleCategoryMapper.updateEntityFromDto(request, entity);

        setRelations(entity, request);

        entity.setModifiedBy(user.getRecordId());

        return vehicleCategoryMapper.toDetailDto(vehicleCategoryRepository.save(entity));
    }

    @Override
    public VehicleCategoryDTO.Detail getById(String uuid) {

        VehicleCategory entity = vehicleCategoryRepository
                .findByUuidAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));

        return vehicleCategoryMapper.toDetailDto(entity);
    }

    @Override
    public void updateStatus(
            String uuid,
            Boolean active,
            SystemUser user
    ) {
        VehicleCategory entity = vehicleCategoryRepository
                .findByUuidAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));

        entity.setActive(active);
        entity.setModifiedBy(user.getRecordId());

        vehicleCategoryRepository.save(entity);
    }

    @Override
    public List<KeyValueDto> getKeyValueList(String lang) {

        return vehicleCategoryRepository
                .findByActiveTrueAndDeletedFalseOrderBySortOrderAsc()
                .stream()
                .map(v -> new KeyValueDto(
                        v.getUuid(),
                        "fr".equalsIgnoreCase(lang)
                                ? v.getNameFr()
                                : v.getNameEn()
                ))
                .toList();
    }

    @Override
    public DataTableResponsePacket<VehicleCategoryDTO.Detail> getListData(
            VehicleCategoryDTO.ListOrSearchData request
    ) {
        Pageable pageable = pageRequestCreate(request);

        Specification<VehicleCategory> specification = createFilterOrSearch(request);

        Page<VehicleCategory> page =
                vehicleCategoryRepository.findAll(specification, pageable);

        return PaginationUtils.createResponse(
                page.map(vehicleCategoryMapper::toDetailDto)
        );
    }

    private void setRelations(
            VehicleCategory entity,
            VehicleCategoryDTO.SaveOrUpdate request
    ) {
        VehicleType vehicleType = vehicleTypeRepository
                .findByUuidAndDeletedFalse(request.getVehicleTypeUuid())
                .orElseThrow(() -> new ResourceNotFoundException("vehicle.type.notfound"));

        entity.setVehicleType(vehicleType);

        if (request.getCategoryUuid() != null
                && !request.getCategoryUuid().isBlank()) {

            Category category = categoryRepository
                    .findByUuidAndDeletedFalse(request.getCategoryUuid())
                    .orElseThrow(() -> new ResourceNotFoundException("category.notfound"));

            entity.setCategory(category);
        } else {
            entity.setCategory(null);
        }

        if (request.getSubCategoryUuid() != null
                && !request.getSubCategoryUuid().isBlank()) {

            SubCategory subCategory = subCategoryRepository
                    .findByUuidAndDeletedFalse(request.getSubCategoryUuid())
                    .orElseThrow(() -> new ResourceNotFoundException("subcategory.notfound"));

            entity.setSubCategory(subCategory);
        } else {
            entity.setSubCategory(null);
        }

        // Freight needs the cargo category (customers filter vehicles by it). Shop / food delivery vehicles
        // (bikes, cars) have no cargo class, dimensions or freight options: keep those fields empty.
        boolean freight = entity.supports(com.bt.fretchain.primary.pojo.enums.DeliveryService.FREIGHT);
        if (freight) {
            if (entity.getCategory() == null) {
                throw new com.bt.fretchain.exception.BadRequestException("vehicle.category.cargo.required");
            }
        } else {
            entity.setCategory(null);
            entity.setSubCategory(null);
            entity.setLengthCm(null);
            entity.setWidthCm(null);
            entity.setHeightCm(null);
            entity.setMultiDropCharges(null);
            entity.setCashServices(false);
            entity.setSpecialHelpAvailable(false);
        }
    }

    // the column names of the admin table are mapped to entity fields; anything unknown sorts by the default
    private static final java.util.Map<String, String> SORT_FIELDS = java.util.Map.ofEntries(
            java.util.Map.entry("nameEn", "nameEn"),
            java.util.Map.entry("nameFr", "nameFr"),
            java.util.Map.entry("active", "active"),
            java.util.Map.entry("sortOrder", "sortOrder"),
            java.util.Map.entry("createdAt", "createdAt"),
            java.util.Map.entry("vehicleTypeNameEn", "vehicleType.nameEn"),
            java.util.Map.entry("categoryNameEn", "category.nameEn"),
            java.util.Map.entry("subCategoryNameEn", "subCategory.nameEn"));

    private static String sortField(String requested) {
        String f = SORT_FIELDS.get(requested);
        return f != null ? f : "sortOrder";
    }

    private Pageable pageRequestCreate(
            VehicleCategoryDTO.ListOrSearchData request
    ) {
        Sort sort = Sort.by(Sort.Direction.ASC, "sortOrder");

        if (request.getSort() != null
                && request.getSort().getField() != null
                && !request.getSort().getField().isBlank()) {

            Sort.Direction direction =
                    "asc".equalsIgnoreCase(request.getSort().getDirection())
                            ? Sort.Direction.ASC
                            : Sort.Direction.DESC;

            sort = Sort.by(direction, sortField(request.getSort().getField()));
        }

        return PageRequest.of(
                request.getPageNumber(),
                request.getPageSize(),
                sort
        );
    }

    private Specification<VehicleCategory> createFilterOrSearch(
            VehicleCategoryDTO.ListOrSearchData request
    ) {
        return (root, query, cb) -> {

            List<Predicate> predicates = new ArrayList<>();

            // fetch joins only for the data query (the page count query cannot fetch); they are to-one, so no DISTINCT is needed
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("vehicleType", JoinType.LEFT);
                root.fetch("category", JoinType.LEFT);
                root.fetch("subCategory", JoinType.LEFT);
            }

            predicates.add(cb.equal(root.get("deleted"), false));

            if (request.getSearch() != null
                    && !request.getSearch().trim().isEmpty()) {

                String search = "%" + request.getSearch().toLowerCase() + "%";

                predicates.add(
                        cb.or(
                                cb.like(cb.lower(root.get("nameEn")), search),
                                cb.like(cb.lower(root.get("nameFr")), search)
                        )
                );
            }

            if (request.getFilters() != null) {

                if (request.getFilters().getActive() != null) {
                    predicates.add(
                            cb.equal(root.get("active"), request.getFilters().getActive())
                    );
                }

                if (request.getFilters().getVehicleTypeUuid() != null
                        && !request.getFilters().getVehicleTypeUuid().isBlank()) {

                    predicates.add(
                            cb.equal(
                                    root.get("vehicleType").get("uuid"),
                                    request.getFilters().getVehicleTypeUuid()
                            )
                    );
                }

                if (request.getFilters().getCategoryUuid() != null
                        && !request.getFilters().getCategoryUuid().isBlank()) {

                    predicates.add(
                            cb.equal(
                                    root.get("category").get("uuid"),
                                    request.getFilters().getCategoryUuid()
                            )
                    );
                }

                if (request.getFilters().getSubCategoryUuid() != null
                        && !request.getFilters().getSubCategoryUuid().isBlank()) {

                    predicates.add(
                            cb.equal(
                                    root.get("subCategory").get("uuid"),
                                    request.getFilters().getSubCategoryUuid()
                            )
                    );
                }
            }

            if (request.getDateFilter() != null) {

                if (request.getDateFilter().getFrom() != null) {
                    predicates.add(
                            cb.greaterThanOrEqualTo(
                                    root.get("createdAt"),
                                    request.getDateFilter().getFrom().atStartOfDay()
                            )
                    );
                }

                if (request.getDateFilter().getTo() != null) {
                    predicates.add(
                            cb.lessThanOrEqualTo(
                                    root.get("createdAt"),
                                    request.getDateFilter().getTo().atTime(23, 59, 59)
                            )
                    );
                }
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private void validateDuplicate(
            VehicleCategoryDTO.SaveOrUpdate request
    ) {
        checkDuplicate(request, null);
    }

    private void validateDuplicateForUpdate(
            VehicleCategoryDTO.SaveOrUpdate request,
            VehicleCategory entity
    ) {
        checkDuplicate(request, entity);
    }

    /**
     * A name may be used once per vehicle type + order category + sub-category (for example "10 ton" can exist for
     * Container and for Mineral). Several rows can share a name, so the lookup returns a list and the record being
     * edited is left out; a single-result lookup threw "query did not return a unique result" on update.
     */
    private void checkDuplicate(VehicleCategoryDTO.SaveOrUpdate request, VehicleCategory self) {
        boolean nameEnTaken = vehicleCategoryRepository
                .findAllByNameEnIgnoreCaseAndDeletedFalse(request.getNameEn().trim())
                .stream().anyMatch(v -> sameScope(v, request, self));
        if (nameEnTaken) {
            throw new DuplicateResourceException("record.name.en.exists");
        }
        boolean nameFrTaken = vehicleCategoryRepository
                .findAllByNameFrIgnoreCaseAndDeletedFalse(request.getNameFr().trim())
                .stream().anyMatch(v -> sameScope(v, request, self));
        if (nameFrTaken) {
            throw new DuplicateResourceException("record.name.fr.exists");
        }
    }

    private static boolean sameScope(VehicleCategory other, VehicleCategoryDTO.SaveOrUpdate request, VehicleCategory self) {
        if (self != null && other.getRecordId().equals(self.getRecordId())) {
            return false;
        }
        return java.util.Objects.equals(uuidOf(other.getVehicleType() == null ? null : other.getVehicleType().getUuid()), blankToNull(request.getVehicleTypeUuid()))
                && java.util.Objects.equals(other.getCategory() == null ? null : other.getCategory().getUuid(), blankToNull(request.getCategoryUuid()))
                && java.util.Objects.equals(other.getSubCategory() == null ? null : other.getSubCategory().getUuid(), blankToNull(request.getSubCategoryUuid()));
    }

    private static String uuidOf(String v) { return v; }

    private static String blankToNull(String v) { return v == null || v.isBlank() ? null : v; }
}
