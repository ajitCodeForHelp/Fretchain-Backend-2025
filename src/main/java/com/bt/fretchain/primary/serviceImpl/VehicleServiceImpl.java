package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.bean.KeyValueDto;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.DuplicateResourceException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.VehicleDTO;
import com.bt.fretchain.primary.mapper.VehicleMapper;
import com.bt.fretchain.primary.pojo.SystemUser;
import com.bt.fretchain.primary.pojo.enums.UserTypeEnum;
import com.bt.fretchain.primary.pojo.Vehicle;
import com.bt.fretchain.primary.pojo.VehicleCategory;
import com.bt.fretchain.primary.repository.SystemUserRepository;
import com.bt.fretchain.primary.repository.VehicleCategoryRepository;
import com.bt.fretchain.primary.repository.VehicleRepository;
import com.bt.fretchain.primary.service.VehicleService;
import com.bt.fretchain.utils.PaginationUtils;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class VehicleServiceImpl implements VehicleService {

    private final VehicleRepository vehicleRepository;
    private final com.bt.fretchain.primary.repository.DriverRepository driverRepository;
    private final VehicleCategoryRepository vehicleCategoryRepository;
    private final SystemUserRepository systemUserRepository;
    private final VehicleMapper vehicleMapper;

    @Override
    public VehicleDTO.Detail save(
            VehicleDTO.SaveOrUpdate request,
            SystemUser user
    ) {
        validateDuplicate(request);

        Vehicle entity = vehicleMapper.toEntity(request);

        setRelations(entity, request);
        entity.syncReviewWithFlag(user.getFullName());

        entity.setCreatedBy(user.getRecordId());
        entity.setModifiedBy(user.getRecordId());

        Vehicle saved = vehicleRepository.save(entity);

        return vehicleMapper.toDetailDto(saved);
    }

    @Override
    public VehicleDTO.Detail saveUnverified(VehicleDTO.SaveOrUpdate request) {
        request.setVendorUuid(null);          // a platform driver's vehicle has no fleet owner
        request.setVerified(false);
        validateDuplicate(request);
        Vehicle entity = vehicleMapper.toEntity(request);
        setRelations(entity, request);
        entity.review(com.bt.fretchain.primary.pojo.enums.DriverVerificationStatus.PENDING, null, null);
        return vehicleMapper.toDetailDto(vehicleRepository.save(entity));
    }

    @Override
    public VehicleDTO.Detail update(
            String uuid,
            VehicleDTO.SaveOrUpdate request,
            SystemUser user
    ) {
        Vehicle entity = vehicleRepository
                .findByUuidAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));

        validateDuplicateForUpdate(request, entity);

        vehicleMapper.updateEntityFromDto(request, entity);

        setRelations(entity, request);
        entity.syncReviewWithFlag(user.getFullName());

        entity.setModifiedBy(user.getRecordId());

        return vehicleMapper.toDetailDto(vehicleRepository.save(entity));
    }

    @Override
    public VehicleDTO.Detail review(String uuid, com.bt.fretchain.primary.pojo.enums.DriverVerificationStatus status,
                                    String reason, SystemUser user) {
        Vehicle entity = vehicleRepository.findByUuidAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));
        if (status == null) {
            throw new com.bt.fretchain.exception.BadRequestException("driver.review.status.required");
        }
        String why = reason == null ? null : reason.trim();
        if (status == com.bt.fretchain.primary.pojo.enums.DriverVerificationStatus.REJECTED && (why == null || why.isEmpty())) {
            throw new com.bt.fretchain.exception.BadRequestException("vehicle.review.reason.required");
        }
        entity.review(status, why, user == null ? null : user.getFullName());
        entity.setModifiedBy(user == null ? null : user.getRecordId());
        return vehicleMapper.toDetailDto(vehicleRepository.save(entity));
    }

    @Override
    public void resubmitIfRejected(String uuid) {
        vehicleRepository.findByUuidAndDeletedFalse(uuid).ifPresent(v -> {
            if (v.getVerificationStatus() == com.bt.fretchain.primary.pojo.enums.DriverVerificationStatus.REJECTED) {
                v.review(com.bt.fretchain.primary.pojo.enums.DriverVerificationStatus.PENDING, null, null);
                vehicleRepository.save(v);
            }
        });
    }

    @Override
    public VehicleDTO.Detail getById(String uuid) {

        Vehicle entity = vehicleRepository
                .findByUuidAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));

        return vehicleMapper.toDetailDto(entity);
    }

    @Override
    public DataTableResponsePacket<VehicleDTO.Detail> getListData(
            VehicleDTO.ListOrSearchData request
    ) {
        Pageable pageable = pageRequestCreate(request);

        Specification<Vehicle> specification = createFilterOrSearch(request);

        Page<Vehicle> page = vehicleRepository.findAll(specification, pageable);

        return PaginationUtils.createResponse(
                page.map(vehicleMapper::toDetailDto)
        );
    }

    @Override
    public void updateStatus(
            String uuid,
            Boolean active,
            SystemUser user
    ) {
        Vehicle entity = vehicleRepository
                .findByUuidAndDeletedFalse(uuid)
                .orElseThrow(() -> new ResourceNotFoundException("record.notfound"));

        entity.setActive(active);
        entity.setModifiedBy(user.getRecordId());

        vehicleRepository.save(entity);
    }

    @Override
    public List<KeyValueDto> getKeyValueList(String vendorUuid) {
        if (vendorUuid == null || vendorUuid.isBlank()) {
            return getKeyValueList();
        }
        return vehicleRepository
                .findByVendor_UuidAndActiveTrueAndDeletedFalseOrderByVehicleNumberAsc(vendorUuid)
                .stream()
                .map(v -> new KeyValueDto(v.getUuid(), v.getVehicleNumber()))
                .toList();
    }

    /**
     * Vehicles a driver can be given: those of the chosen fleet owner, or (platformOnly) the platform's own vehicles with no owner,
     * that no other driver has yet. The driver's current vehicle stays in the list so editing him does not lose it.
     */
    @Override
    public List<KeyValueDto> assignable(String vendorUuid, boolean platformOnly, String currentVehicleUuid) {
        java.util.Set<Long> taken = new java.util.HashSet<>(driverRepository.assignedVehicleIds());
        return vehicleRepository.findByActiveTrueAndDeletedFalseOrderByVehicleNumberAsc().stream()
                .filter(v -> platformOnly ? v.getVendor() == null
                        : (vendorUuid != null && !vendorUuid.isBlank() && v.getVendor() != null && vendorUuid.equals(v.getVendor().getUuid())))
                .filter(v -> !taken.contains(v.getRecordId()) || v.getUuid().equals(currentVehicleUuid))
                .map(v -> new KeyValueDto(v.getUuid(), v.getVehicleNumber()))
                .toList();
    }

    @Override
    public List<KeyValueDto> getKeyValueList() {

        return vehicleRepository
                .findByActiveTrueAndDeletedFalseOrderByVehicleNumberAsc()
                .stream()
                .map(v -> new KeyValueDto(
                        v.getUuid(),
                        v.getVehicleNumber()
                ))
                .toList();
    }

    private void setRelations(
            Vehicle entity,
            VehicleDTO.SaveOrUpdate request
    ) {
        VehicleCategory vehicleCategory = vehicleCategoryRepository
                .findByUuidAndDeletedFalse(request.getVehicleCategoryUuid())
                .orElseThrow(() -> new ResourceNotFoundException("vehicle.category.notfound"));

        entity.setVehicleCategory(vehicleCategory);

        SystemUser vendor = null;
        if (request.getVendorUuid() != null
                && !request.getVendorUuid().isBlank()) {

            // only vendor (fleet owner) logins can own vehicles
            vendor = systemUserRepository
                    .findByUuidAndDeletedFalse(request.getVendorUuid())
                    .filter(u -> u.getUserType() == UserTypeEnum.VENDOR)
                    .orElseThrow(() -> new ResourceNotFoundException("vendor.notfound"));
        }

        // a driver of another fleet cannot stay on the vehicle when its vendor changes
        if (entity.getDriver() != null && !entity.getDriver().isDeleted()) {
            String driverVendor = entity.getDriver().getVendor() == null ? null : entity.getDriver().getVendor().getUuid();
            String vehicleVendor = vendor == null ? null : vendor.getUuid();
            if (!java.util.Objects.equals(driverVendor, vehicleVendor)) {
                throw new BadRequestException("vehicle.driver.vendor.mismatch");
            }
        }
        entity.setVendor(vendor);
    }

    // the column names of the admin table are mapped to entity fields; anything unknown sorts by the default
    private static final java.util.Map<String, String> SORT_FIELDS = java.util.Map.ofEntries(
            java.util.Map.entry("vehicleNumber", "vehicleNumber"),
            java.util.Map.entry("rcNumber", "rcNumber"),
            java.util.Map.entry("fitnessCertificateNumber", "fitnessCertificateNumber"),
            java.util.Map.entry("chassisNumber", "chassisNumber"),
            java.util.Map.entry("active", "active"),
            java.util.Map.entry("verified", "verified"),
            java.util.Map.entry("createdAt", "createdAt"),
            java.util.Map.entry("vehicleCategoryNameEn", "vehicleCategory.nameEn"));

    private static String sortField(String requested) {
        String f = SORT_FIELDS.get(requested);
        return f != null ? f : "createdAt";
    }

    private Pageable pageRequestCreate(
            VehicleDTO.ListOrSearchData request
    ) {
        Sort sort = Sort.by(Sort.Direction.DESC, "createdAt");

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

    private Specification<Vehicle> createFilterOrSearch(
            VehicleDTO.ListOrSearchData request
    ) {
        return (root, query, cb) -> {

            List<Predicate> predicates = new ArrayList<>();

            // fetch joins only for the data query (the page count query cannot fetch); they are to-one, so no DISTINCT is needed
            if (query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("vehicleCategory", JoinType.LEFT);
                root.fetch("vendor", JoinType.LEFT);
                root.fetch("driver", JoinType.LEFT);
            }

            predicates.add(cb.equal(root.get("deleted"), false));

            if (request.getSearch() != null
                    && !request.getSearch().trim().isEmpty()) {

                String search = "%" + request.getSearch().toLowerCase() + "%";

                predicates.add(
                        cb.or(
                                cb.like(cb.lower(root.get("vehicleNumber")), search),
                                cb.like(cb.lower(root.get("rcNumber")), search),
                                cb.like(cb.lower(root.get("fitnessCertificateNumber")), search),
                                cb.like(cb.lower(root.get("chassisNumber")), search)
                        )
                );
            }

            if (request.getFilters() != null) {

                if (request.getFilters().getActive() != null) {
                    predicates.add(
                            cb.equal(root.get("active"), request.getFilters().getActive())
                    );
                }

                if (request.getFilters().getVerified() != null) {
                    predicates.add(
                            cb.equal(root.get("verified"), request.getFilters().getVerified())
                    );
                }

                if (request.getFilters().getVerificationStatus() != null) {
                    var st = request.getFilters().getVerificationStatus();
                    if (st == com.bt.fretchain.primary.pojo.enums.DriverVerificationStatus.REJECTED) {
                        predicates.add(cb.equal(root.get("verificationStatus"), st));
                    } else if (st == com.bt.fretchain.primary.pojo.enums.DriverVerificationStatus.VERIFIED) {
                        predicates.add(cb.equal(root.get("verified"), true));
                    } else {
                        predicates.add(cb.equal(root.get("verified"), false));
                        predicates.add(cb.or(cb.isNull(root.get("verificationStatus")),
                                cb.equal(root.get("verificationStatus"), st)));
                    }
                }

                if (request.getFilters().getVehicleCategoryUuid() != null
                        && !request.getFilters().getVehicleCategoryUuid().isBlank()) {

                    predicates.add(
                            cb.equal(
                                    root.get("vehicleCategory").get("uuid"),
                                    request.getFilters().getVehicleCategoryUuid()
                            )
                    );
                }

                if (request.getFilters().getVendorUuid() != null
                        && !request.getFilters().getVendorUuid().isBlank()) {

                    predicates.add(
                            cb.equal(
                                    root.get("vendor").get("uuid"),
                                    request.getFilters().getVendorUuid()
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
            VehicleDTO.SaveOrUpdate request
    ) {
        vehicleRepository
                .findByVehicleNumberIgnoreCaseAndDeletedFalse(
                        request.getVehicleNumber().trim()
                )
                .ifPresent(v -> {
                    throw new DuplicateResourceException("vehicle.number.exists");
                });

        if (request.getRcNumber() != null
                && !request.getRcNumber().isBlank()) {

            vehicleRepository
                    .findByRcNumberIgnoreCaseAndDeletedFalse(
                            request.getRcNumber().trim()
                    )
                    .ifPresent(v -> {
                        throw new DuplicateResourceException("vehicle.rc.number.exists");
                    });
        }
    }

    private void validateDuplicateForUpdate(
            VehicleDTO.SaveOrUpdate request,
            Vehicle entity
    ) {
        vehicleRepository
                .findByVehicleNumberIgnoreCaseAndDeletedFalse(
                        request.getVehicleNumber().trim()
                )
                .ifPresent(v -> {
                    if (!v.getRecordId().equals(entity.getRecordId())) {
                        throw new DuplicateResourceException("vehicle.number.exists");
                    }
                });

        if (request.getRcNumber() != null
                && !request.getRcNumber().isBlank()) {

            vehicleRepository
                    .findByRcNumberIgnoreCaseAndDeletedFalse(
                            request.getRcNumber().trim()
                    )
                    .ifPresent(v -> {
                        if (!v.getRecordId().equals(entity.getRecordId())) {
                            throw new DuplicateResourceException("vehicle.rc.number.exists");
                        }
                    });
        }
    }
}