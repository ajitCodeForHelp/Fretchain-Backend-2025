package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.bean.DataTableResponsePacket;
import com.bt.fretchain.exception.BadRequestException;
import com.bt.fretchain.exception.ResourceNotFoundException;
import com.bt.fretchain.primary.dto.AdminFreightOrderDTO;
import com.bt.fretchain.primary.dto.AvailableDriverResponse;
import com.bt.fretchain.primary.dto.CustomerFreightOrderDTO;
import com.bt.fretchain.primary.dto.DriverAssignmentDTO;
import com.bt.fretchain.primary.pojo.*;
import com.bt.fretchain.primary.pojo.enums.AddressRole;
import com.bt.fretchain.primary.pojo.enums.DriverAssignmentStatus;
import com.bt.fretchain.primary.pojo.enums.FreightOrderType;
import com.bt.fretchain.primary.pojo.enums.OrderStatus;
import com.bt.fretchain.primary.repository.*;
import com.bt.fretchain.primary.service.AdminFreightOrderService;
import com.bt.fretchain.primary.service.DriverNotificationService;
import com.bt.fretchain.utils.PaginationUtils;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminFreightOrderServiceImpl implements AdminFreightOrderService {

    private final FreightOrderRepository freightOrderRepository;

    private final FreightOrderAddressRepository freightOrderAddressRepository;

    private final FreightOrderPricingRepository freightOrderPricingRepository;
    private final FreightTripService trips;
    private final com.bt.fretchain.primary.repository.OrderFinancialRepository orderFinancialRepository;

    private final FreightPricingService pricingService;

    private final FreightOrderDocumentRepository documentRepository;

    private final FreightOrderContainerDetailRepository containerDetailRepository;

    private final FreightOrderContainerItemRepository containerItemRepository;

    private final FreightOrderBreakBulkDetailRepository breakBulkDetailRepository;

    private final FreightOrderParcelDetailRepository parcelDetailRepository;

    private final FreightOrderBulkMaterialDetailRepository bulkMaterialDetailRepository;

    private final FreightOrderStatusLogRepository statusLogRepository;

    private final DriverRepository driverRepository;

    private final OrderDriverAssignmentRepository orderDriverAssignmentRepository;

    private final DriverNotificationService driverNotificationService;

    private final OfferService offers;

    private final OrderNotifier notifier;

    private final DispatchService dispatch;

    private final ProofService proofService;

    private final FreightFinanceService freightFinance;
    @Override
    @Transactional(readOnly = true)
    public DataTableResponsePacket<AdminFreightOrderDTO.ListResponse> getListData(
            AdminFreightOrderDTO.ListRequest request
    ) {

        Pageable pageable = pageRequestCreate(request);

        Specification<FreightOrder> specification =
                createFilterOrSearch(request);

        Page<FreightOrder> page =
                freightOrderRepository.findAll(specification, pageable);

        return PaginationUtils.createResponse(
                page.map(this::toListResponse)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public AdminFreightOrderDTO.DetailResponse getById(
            String orderUuid
    ) {

        FreightOrder order =
                freightOrderRepository
                        .findByUuidAndDeletedFalse(orderUuid)
                        .orElseThrow(() ->
                                new ResourceNotFoundException("order.notfound")
                        );

        AdminFreightOrderDTO.DetailResponse response =
                new AdminFreightOrderDTO.DetailResponse();

        response.setOrderUuid(order.getUuid());
        response.setOrderNumber(order.getOrderNumber());
        response.setOrderType(order.getOrderType());
        response.setOrderStatus(order.getOrderStatus());
        response.setPickupType(order.getPickupType());
        response.setPickupDateTime(order.getPickupDateTime());
        response.setDistanceKm(order.getDistanceKm());
        response.setEstimatedTimeMinutes(order.getEstimatedTimeMinutes());
        response.setInstructionForDriver(order.getInstructionForDriver());
        response.setTotalAmount(order.getTotalAmount());

        mapCustomer(order, response);
        mapCategory(order, response);
        mapVehicleCategory(order, response);
        mapAddresses(order, response);
        mapPricing(order, response);
        mapMoney(order, response);
        if (order.isTripParent()) {
            response.setTrips(trips.tripsView(order));
            int[] p = trips.progress(order);
            response.setTripsDelivered(p[0]); response.setTripsCancelled(p[1]); response.setTripsTotal(p[2]);
            response.setParallelTrucks(order.getParallelTrucks());
        }
        if (order.isTrip()) {
            response.setParentOrderUuid(order.getParentOrder().getUuid());
            response.setParentOrderNumber(order.getParentOrder().getOrderNumber());
            response.setTripNo(order.getTripNo());
        }
        mapDocuments(order, response);
        mapOrderTypeDetail(order, response);
        mapStatusLogs(order, response);
        mapDriverDetail(order, response);
        response.setProofs(proofService.forOrder(order));

        return response;
    }

    @Override
    @Transactional
    public void updateStatus(
            String orderUuid,
            OrderStatus status,
            String remarks,
            SystemUser user
    ) {

        FreightOrder order =
                freightOrderRepository
                        .findByUuidAndDeletedFalse(orderUuid)
                        .orElseThrow(() ->
                                new ResourceNotFoundException("order.notfound")
                        );

        if (order.getOrderStatus() == status) {
            throw new BadRequestException("order.status.same");
        }
        // a multi-trip order is closed through its trips: it is delivered when the last trip is, and cancelling it ends the trips nobody has started
        if (order.isTripParent()) {
            if (status == OrderStatus.CANCELLED_BY_ADMIN || status == OrderStatus.CANCELLED_BY_CUSTOMER || status == OrderStatus.CANCELLED_BY_DRIVER) {
                trips.closeEarly(orderUuid, OrderStatus.CANCELLED_BY_ADMIN, remarks, user);
                return;
            }
            throw new BadRequestException("freight.order.parent.status");
        }

        // "cancelled by the customer" (staff entering the customer's request) carries the same fee the customer would pay in the app;
        // "cancelled by admin" or "by driver" is free for the customer. Worked out before the status changes.
        java.math.BigDecimal cancelFee = java.math.BigDecimal.ZERO;
        if (status == OrderStatus.CANCELLED_BY_CUSTOMER && !order.isTrip()) {
            FreightFinanceService.CancelQuote q = freightFinance.cancelQuote(order);
            if (q.allowed()) cancelFee = q.fee();
        }
        order.setOrderStatus(status);
        order.setModifiedBy(user.getRecordId());

        // order over: withdraw open offers and let the driver take new jobs
        if (status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED_BY_ADMIN
                || status == OrderStatus.CANCELLED_BY_CUSTOMER || status == OrderStatus.CANCELLED_BY_DRIVER) {
            offers.cancelOpen(order, "Order ended");
            if (order.getDriver() != null) {
                order.getDriver().setAvailable(true);
                driverRepository.save(order.getDriver());
            }
        }

        FreightOrder savedOrder =
                freightOrderRepository.save(order);

        FreightOrderStatusLog log =
                new FreightOrderStatusLog();

        log.setFreightOrder(savedOrder);
        log.setOrderStatus(status);
        log.setRemarks(remarks);
        log.setUpdatedBy(user);
        log.setStatusTime(LocalDateTime.now());

        statusLogRepository.save(log);
        if (status == OrderStatus.DELIVERED) freightFinance.onDelivered(savedOrder);
        else if (status == OrderStatus.CANCELLED_BY_ADMIN || status == OrderStatus.CANCELLED_BY_CUSTOMER || status == OrderStatus.CANCELLED_BY_DRIVER) freightFinance.cancelOrder(savedOrder, cancelFee);
        notifier.freight(savedOrder, status);
        if (savedOrder.isTrip() && (status == OrderStatus.DELIVERED || status == OrderStatus.CANCELLED_BY_ADMIN
                || status == OrderStatus.CANCELLED_BY_CUSTOMER || status == OrderStatus.CANCELLED_BY_DRIVER)) trips.onTripFinished(savedOrder);
    }

    private AdminFreightOrderDTO.ListResponse toListResponse(
            FreightOrder order
    ) {

        AdminFreightOrderDTO.ListResponse response =
                new AdminFreightOrderDTO.ListResponse();

        response.setOrderUuid(order.getUuid());
        response.setOrderNumber(order.getOrderNumber());
        response.setOrderType(order.getOrderType());
        response.setOrderStatus(order.getOrderStatus());
        response.setPickupType(order.getPickupType());
        response.setPickupDateTime(order.getPickupDateTime());
        response.setDistanceKm(order.getDistanceKm());
        response.setEstimatedTimeMinutes(order.getEstimatedTimeMinutes());
        response.setTotalAmount(order.getTotalAmount());
        response.setCreatedAt(order.getCreatedAt());
        if (order.isTripParent()) {
            int[] p = trips.progress(order);
            response.setTripsDelivered(p[0]); response.setTripsTotal(p[2]);
        }

        if (order.getCustomer() != null) {
            response.setCustomerName(order.getCustomer().getFullName());
            response.setCustomerPhone(order.getCustomer().getMobile());
        }

        if (order.getCategory() != null) {
            response.setCategoryNameEn(order.getCategory().getNameEn());
            response.setCategoryNameFr(order.getCategory().getNameFr());
        }

        if (order.getSubCategory() != null) {
            response.setSubCategoryNameEn(order.getSubCategory().getNameEn());
            response.setSubCategoryNameFr(order.getSubCategory().getNameFr());
        }

        if (order.getVehicleCategory() != null) {
            response.setVehicleCategoryNameEn(order.getVehicleCategory().getNameEn());
            response.setVehicleCategoryNameFr(order.getVehicleCategory().getNameFr());
        }

        mapDriverList(order, response);

        return response;
    }

    private void mapDriverList(FreightOrder order, AdminFreightOrderDTO.ListResponse r) {
        if (order.getDriver() != null) {
            r.setDriverName(order.getDriver().getFullName());
            r.setDriverMobile((order.getDriver().getCountryCode() == null ? "" : order.getDriver().getCountryCode()) + order.getDriver().getMobile());
            r.setDriverVehicle(order.getDriver().getVehicle() == null ? null : order.getDriver().getVehicle().getVehicleNumber());
        }
        var open = orderDriverAssignmentRepository.findByFreightOrderRecordIdAndAssignmentStatusAndDeletedFalse(
                order.getRecordId(), com.bt.fretchain.primary.pojo.enums.DriverAssignmentStatus.PENDING);
        if (order.getDriver() == null && !open.isEmpty()) {
            r.setOfferDriverName(open.size() == 1 ? open.get(0).getDriver().getFullName() : open.size() + " drivers");
            r.setOfferExpiresAt(open.stream().map(o -> o.getExpiresAt()).filter(java.util.Objects::nonNull).max(java.util.Comparator.naturalOrder()).orElse(null));
            r.setOfferMode(open.get(0).getOfferMode());
        }
        r.setCanAssignDriver(order.getDriver() == null && assignable(order));
    }

    private static boolean assignable(FreightOrder o) {
        if (o.isTripParent()) return false;             // the trips get the drivers, not the order that holds them
        return o.getOrderStatus() == OrderStatus.PLACED || o.getOrderStatus() == OrderStatus.DRIVER_REQUESTED
                || o.getOrderStatus() == OrderStatus.DRIVER_ASSIGNED;
    }

    private void mapDriverDetail(FreightOrder order, AdminFreightOrderDTO.DetailResponse r) {
        AdminFreightOrderDTO.ListResponse tmp = new AdminFreightOrderDTO.ListResponse();
        mapDriverList(order, tmp);
        r.setDriverName(tmp.getDriverName());
        r.setDriverMobile(tmp.getDriverMobile());
        r.setDriverVehicle(tmp.getDriverVehicle());
        r.setOfferDriverName(tmp.getOfferDriverName());
        r.setOfferExpiresAt(tmp.getOfferExpiresAt());
        r.setOfferMode(tmp.getOfferMode());
        r.setCanAssignDriver(tmp.getCanAssignDriver());
    }

    private void mapCustomer(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        if (order.getCustomer() == null) {
            return;
        }

        AdminFreightOrderDTO.CustomerDetail customer =
                new AdminFreightOrderDTO.CustomerDetail();

        customer.setUuid(order.getCustomer().getUuid());
        customer.setName(order.getCustomer().getFullName());
        customer.setMobile(order.getCustomer().getMobile());
        customer.setEmail(order.getCustomer().getEmail());

        response.setCustomer(customer);
    }

    private void mapCategory(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        if (order.getCategory() != null) {
            AdminFreightOrderDTO.CategoryDetail category =
                    new AdminFreightOrderDTO.CategoryDetail();

            category.setUuid(order.getCategory().getUuid());
            category.setNameEn(order.getCategory().getNameEn());
            category.setNameFr(order.getCategory().getNameFr());

            response.setCategory(category);
        }

        if (order.getSubCategory() != null) {
            AdminFreightOrderDTO.CategoryDetail subCategory =
                    new AdminFreightOrderDTO.CategoryDetail();

            subCategory.setUuid(order.getSubCategory().getUuid());
            subCategory.setNameEn(order.getSubCategory().getNameEn());
            subCategory.setNameFr(order.getSubCategory().getNameFr());

            response.setSubCategory(subCategory);
        }
    }

    private void mapVehicleCategory(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        if (order.getVehicleCategory() == null) {
            return;
        }

        VehicleCategory vc = order.getVehicleCategory();

        AdminFreightOrderDTO.VehicleCategoryDetail vehicle =
                new AdminFreightOrderDTO.VehicleCategoryDetail();

        vehicle.setUuid(vc.getUuid());
        vehicle.setNameEn(vc.getNameEn());
        vehicle.setNameFr(vc.getNameFr());
        vehicle.setIconUrl(vc.getIconUrl());
        vehicle.setMaxWeightKg(vc.getMaxWeightKg());

        response.setVehicleCategory(vehicle);
    }

    private void mapAddresses(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        List<FreightOrderAddress> addresses =
                freightOrderAddressRepository
                        .findByFreightOrderOrderBySequenceNoAsc(order);

        List<AdminFreightOrderDTO.AddressDetail> drops =
                new ArrayList<>();

        for (FreightOrderAddress address : addresses) {

            AdminFreightOrderDTO.AddressDetail dto =
                    new AdminFreightOrderDTO.AddressDetail();

            dto.setAddressType(address.getAddressType());
            dto.setAddressName(address.getAddressName());
            dto.setContactName(address.getContactName());
            dto.setContactNumber(address.getContactNumber());
            dto.setFullAddress(address.getFullAddress());
            dto.setLandmark(address.getLandmark());
            dto.setLatitude(address.getLatitude());
            dto.setLongitude(address.getLongitude());
            dto.setSequenceNo(address.getSequenceNo());

            if (address.getAddressRole() == AddressRole.PICKUP) {
                response.setPickupAddress(dto);
            } else {
                drops.add(dto);
            }
        }

        response.setDropAddresses(drops);
    }

    /** Payment and the split of the money, for the admin to cross-check an order. */
    private void mapMoney(FreightOrder order, AdminFreightOrderDTO.DetailResponse response) {
        java.util.Map<String, Object> pay = new java.util.LinkedHashMap<>();
        java.math.BigDecimal total = order.getTotalAmount() == null ? java.math.BigDecimal.ZERO : order.getTotalAmount();
        java.math.BigDecimal wallet = order.getWalletPaid() == null ? java.math.BigDecimal.ZERO : order.getWalletPaid();
        pay.put("paymentMethod", order.getPaymentMethod() == null ? null : order.getPaymentMethod().name());
        pay.put("total", total);
        pay.put("walletPaid", wallet);
        pay.put("cashToCollect", total.subtract(wallet).max(java.math.BigDecimal.ZERO));
        pay.put("couponCode", order.getCouponCode());
        pay.put("discount", order.getDiscountAmount());
        response.setPayment(pay);

        var f = orderFinancialRepository.findByOrderTypeAndOrderUuid("FREIGHT", order.getUuid()).orElse(null);
        if (f == null) return;
        java.util.List<CustomerFreightOrderDTO.ChargeLine> lines = pricingService.lines(order);
        java.math.BigDecimal base = java.math.BigDecimal.ZERO, insurance = java.math.BigDecimal.ZERO;
        for (var l : lines) {
            if ("INSURANCE".equals(l.getCode())) insurance = insurance.add(l.getAmount());
            else if (!"COUPON".equals(l.getCode()) && l.isTaxable()) base = base.add(l.getAmount());
        }
        boolean settled = Boolean.TRUE.equals(f.getSettled());
        java.math.BigDecimal pct = settled && f.getDeliveryCommissionPercent() != null ? f.getDeliveryCommissionPercent()
                : (f.getFreightCommissionPercent() == null ? java.math.BigDecimal.ZERO : f.getFreightCommissionPercent());
        var split = com.bt.fretchain.primary.finance.FinanceCalculator.deliverySplit(settled ? f.getDeliveryFee() : base, pct);
        java.util.Map<String, Object> st = new java.util.LinkedHashMap<>();
        st.put("settled", settled);
        st.put("provider", f.getDeliveryProvider() == null ? (order.getDriver() == null ? null : (order.getDriver().getVendor() == null ? "INDEPENDENT_DRIVER" : "FLEET_OWNER")) : f.getDeliveryProvider().name());
        st.put("commissionPercent", pct);
        st.put("commissionableAmount", settled ? f.getDeliveryFee() : base);
        st.put("commission", settled ? f.getDeliveryCommission() : split.commission());
        st.put("earning", settled ? f.getDeliveryEarning() : split.earning());
        st.put("vat", settled ? f.getVatAmount() : total.subtract(base).subtract(insurance).add(order.getDiscountAmount() == null ? java.math.BigDecimal.ZERO : order.getDiscountAmount()).max(java.math.BigDecimal.ZERO));
        st.put("insurance", insurance);
        st.put("couponCostBorneByFretchain", f.getCouponPlatformBorne());
        st.put("cashCollected", f.getCashCollected());
        st.put("settledAt", f.getSettledAt());
        response.setSettlement(st);
    }

    private void mapPricing(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        freightOrderPricingRepository
                .findByFreightOrder(order)
                .ifPresent(pricing -> {

                    CustomerFreightOrderDTO.EstimateResponse dto =
                            new CustomerFreightOrderDTO.EstimateResponse();

                    dto.setBaseCharges(pricing.getBaseCharges());
                    dto.setBaseFare(pricing.getBaseFare());
                    dto.setExtraKmFare(pricing.getExtraKmFare());
                    dto.setMultiDropCharges(pricing.getMultiDropCharges());
                    dto.setInsuranceCharges(pricing.getInsuranceCharges());
                    dto.setHelperCharges(pricing.getHelperCharges());
                    dto.setTaxAmount(pricing.getTaxAmount());
                    dto.setSubTotal(pricing.getSubTotal());
                    dto.setTotalAmount(pricing.getTotalAmount());
                    dto.setLines(pricingService.lines(order));

                    response.setPricing(dto);
                });
    }

    private void mapDocuments(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        List<CustomerFreightOrderDTO.DocumentRequest> documents =
                documentRepository
                        .findByFreightOrder(order)
                        .stream()
                        .map(doc -> {
                            CustomerFreightOrderDTO.DocumentRequest dto =
                                    new CustomerFreightOrderDTO.DocumentRequest();

                            dto.setDocumentType(doc.getDocumentType());
                            dto.setFileUrl(doc.getFileUrl());

                            return dto;
                        })
                        .toList();

        response.setDocuments(documents);
    }

    private void mapOrderTypeDetail(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        if (order.getOrderType() == null) {
            return;
        }

        switch (order.getOrderType()) {

            case CONTAINER -> mapContainerDetail(order, response);

            case BREAK_BULK -> mapBreakBulkDetail(order, response);

            case PARCEL -> mapParcelDetail(order, response);

            case BULK_MATERIAL -> mapBulkMaterialDetail(order, response);
        }
    }

    private void mapContainerDetail(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        containerDetailRepository
                .findByFreightOrder(order)
                .ifPresent(detail -> {

                    CustomerFreightOrderDTO.ContainerDetailRequest dto =
                            new CustomerFreightOrderDTO.ContainerDetailRequest();

                    dto.setLoadType(detail.getLoadType());
                    dto.setDangerousGoods(detail.getDangerousGoods());
                    dto.setNatureOfGoods(detail.getNatureOfGoods());
                    dto.setShippingLine(detail.getShippingLine());
                    dto.setShippingLineEmail(detail.getShippingLineEmail());
                    dto.setCargoWeightKg(detail.getCargoWeightKg());
                    dto.setInsurance(detail.getInsurance());
                    dto.setCargoValue(detail.getCargoValue());
                    dto.setReturnEmptyContainer(detail.getReturnEmptyContainer());

                    List<CustomerFreightOrderDTO.ContainerItemRequest> items =
                            containerItemRepository
                                    .findByContainerDetail(detail)
                                    .stream()
                                    .map(item -> {
                                        CustomerFreightOrderDTO.ContainerItemRequest itemDto =
                                                new CustomerFreightOrderDTO.ContainerItemRequest();

                                        itemDto.setContainerNumber(item.getContainerNumber());
                                        itemDto.setSealNumber(item.getSealNumber());

                                        return itemDto;
                                    })
                                    .toList();

                    dto.setContainerItems(items);

                    response.setContainerDetail(dto);
                });
    }

    private void mapBreakBulkDetail(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        breakBulkDetailRepository
                .findByFreightOrder(order)
                .ifPresent(detail -> {

                    CustomerFreightOrderDTO.BreakBulkDetailRequest dto =
                            new CustomerFreightOrderDTO.BreakBulkDetailRequest();

                    dto.setCargoType(detail.getCargoType());
                    dto.setOtherCargoType(detail.getOtherCargoType());
                    dto.setCargoDetails(detail.getCargoDetails());
                    dto.setNatureOfGoods(detail.getNatureOfGoods());
                    dto.setTotalWeightKg(detail.getTotalWeightKg());
                    dto.setTotalVolumeCbm(detail.getTotalVolumeCbm());
                    dto.setNumberOfPieces(detail.getNumberOfPieces());
                    dto.setDimensionsPerPiece(detail.getDimensionsPerPiece());
                    dto.setFragile(detail.getFragile());
                    dto.setHandlingRequired(detail.getHandlingRequired());
                    dto.setSafetyRequired(detail.getSafetyRequired());
                    dto.setHazardousMaterial(detail.getHazardousMaterial());
                    dto.setTemperatureSensitive(detail.getTemperatureSensitive());
                    dto.setInsuranceRequired(detail.getInsuranceRequired());
                    dto.setForkliftNeeded(detail.getForkliftNeeded());
                    dto.setCraneNeeded(detail.getCraneNeeded());
                    dto.setTrolleyNeeded(detail.getTrolleyNeeded());
                    dto.setManualLaborRequired(detail.getManualLaborRequired());
                    dto.setCargoValue(detail.getCargoValue());
                    dto.setForkliftHours(detail.getForkliftHours());
                    dto.setCraneHours(detail.getCraneHours());
                    dto.setTrolleyHours(detail.getTrolleyHours());

                    response.setBreakBulkDetail(dto);
                });
    }

    private void mapParcelDetail(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        parcelDetailRepository
                .findByFreightOrder(order)
                .ifPresent(detail -> {

                    CustomerFreightOrderDTO.ParcelDetailRequest dto =
                            new CustomerFreightOrderDTO.ParcelDetailRequest();

                    dto.setPackageType(detail.getPackageType());
                    dto.setNumberOfPackages(detail.getNumberOfPackages());
                    dto.setWeightKg(detail.getWeightKg());
                    dto.setFragile(detail.getFragile());
                    dto.setCodAmount(detail.getCodAmount());
                    dto.setPackageValue(detail.getPackageValue());
                    dto.setPackagingType(detail.getPackagingType());
                    dto.setExpressDelivery(detail.getExpressDelivery());
                    dto.setSameDay(detail.getSameDay());
                    dto.setScheduledDeliveryTime(detail.getScheduledDeliveryTime());
                    dto.setParcelSize(detail.getParcelSize());

                    response.setParcelDetail(dto);
                });
    }

    private void mapBulkMaterialDetail(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        bulkMaterialDetailRepository
                .findByFreightOrder(order)
                .ifPresent(detail -> {

                    CustomerFreightOrderDTO.BulkMaterialDetailRequest dto =
                            new CustomerFreightOrderDTO.BulkMaterialDetailRequest();

                    dto.setMaterialType(detail.getMaterialType());
                    dto.setOtherMaterialType(detail.getOtherMaterialType());
                    dto.setQuantityUnit(detail.getQuantityUnit());
                    dto.setQuantity(detail.getQuantity());
                    dto.setEstimatedWeightKg(detail.getEstimatedWeightKg());
                    dto.setLoadingSite(detail.getLoadingSite());
                    dto.setSiteAccessibility(detail.getSiteAccessibility());
                    dto.setDeliverySite(detail.getDeliverySite());
                    dto.setDeliveryTimeWindow(detail.getDeliveryTimeWindow());
                    dto.setDeliveryInstructions(detail.getDeliveryInstructions());
                    dto.setNumberOfTrucksNeeded(detail.getNumberOfTrucksNeeded());
                    dto.setEstimatedNumberOfTrips(detail.getEstimatedNumberOfTrips());
                    dto.setDeliverySiteAccessibility(detail.getDeliverySiteAccessibility());
                    dto.setLoadingMethod(detail.getLoadingMethod());
                    dto.setUnloadingMethod(detail.getUnloadingMethod());

                    response.setBulkMaterialDetail(dto);
                });
    }

    private void mapStatusLogs(
            FreightOrder order,
            AdminFreightOrderDTO.DetailResponse response
    ) {

        List<AdminFreightOrderDTO.StatusLogResponse> logs =
                statusLogRepository
                        .findByFreightOrderOrderByStatusTimeAsc(order)
                        .stream()
                        .map(log -> {

                            AdminFreightOrderDTO.StatusLogResponse dto =
                                    new AdminFreightOrderDTO.StatusLogResponse();

                            dto.setOrderStatus(log.getOrderStatus());
                            dto.setRemarks(log.getRemarks());
                            dto.setStatusTime(log.getStatusTime());

                            if (log.getUpdatedBy() != null) {
                                dto.setUpdatedByName(
                                        log.getUpdatedBy().getFullName()
                                );
                            }

                            return dto;
                        })
                        .toList();

        response.setStatusLogs(logs);
    }

    private Pageable pageRequestCreate(
            AdminFreightOrderDTO.ListRequest request
    ) {

        Sort sort =
                Sort.by(
                        Sort.Direction.DESC,
                        "createdAt"
                );

        if (request.getSort() != null
                && request.getSort().getField() != null
                && !request.getSort().getField().isBlank()) {

            Sort.Direction direction =
                    "asc".equalsIgnoreCase(request.getSort().getDirection())
                            ? Sort.Direction.ASC
                            : Sort.Direction.DESC;

            sort =
                    Sort.by(
                            direction,
                            request.getSort().getField()
                    );
        }

        return PageRequest.of(
                request.getPageNumber(),
                request.getPageSize(),
                sort
        );
    }

    private Specification<FreightOrder> createFilterOrSearch(
            AdminFreightOrderDTO.ListRequest request
    ) {

        return (root, query, cb) -> {

            List<Predicate> predicates =
                    new ArrayList<>();

            predicates.add(
                    cb.equal(
                            root.get("deleted"),
                            false
                    )
            );

            if (request.getSearch() != null
                    && !request.getSearch().trim().isEmpty()) {

                String search =
                        "%"
                                + request.getSearch().toLowerCase()
                                + "%";

                predicates.add(
                        cb.or(
                                cb.like(
                                        cb.lower(root.get("orderNumber")),
                                        search
                                ),
                                cb.like(
                                        cb.lower(root.get("customer").get("name")),
                                        search
                                ),
                                cb.like(
                                        cb.lower(root.get("customer").get("mobile")),
                                        search
                                )
                        )
                );
            }

            // the trips of a multi-trip order are shown inside their order, not as orders of their own
            predicates.add(cb.isNull(root.get("parentOrder")));

            // drafts are customers' unfinished forms, not orders: they have their own section and never appear in the others
            String stage = request.getFilters() == null || request.getFilters().getStage() == null ? "ALL" : request.getFilters().getStage().toUpperCase();
            boolean statusPicked = request.getFilters() != null && request.getFilters().getOrderStatus() != null;
            if (!statusPicked) {
                java.util.List<com.bt.fretchain.primary.pojo.enums.OrderStatus> in = switch (stage) {
                    case "DRAFT" -> java.util.List.of(com.bt.fretchain.primary.pojo.enums.OrderStatus.DRAFT, com.bt.fretchain.primary.pojo.enums.OrderStatus.SAVED);
                    case "DELIVERED" -> java.util.List.of(com.bt.fretchain.primary.pojo.enums.OrderStatus.DELIVERED);
                    case "CANCELLED" -> java.util.List.of(com.bt.fretchain.primary.pojo.enums.OrderStatus.CANCELLED_BY_CUSTOMER, com.bt.fretchain.primary.pojo.enums.OrderStatus.CANCELLED_BY_DRIVER, com.bt.fretchain.primary.pojo.enums.OrderStatus.CANCELLED_BY_ADMIN);
                    case "ACTIVE" -> java.util.List.of(com.bt.fretchain.primary.pojo.enums.OrderStatus.PLACED, com.bt.fretchain.primary.pojo.enums.OrderStatus.DRIVER_REQUESTED, com.bt.fretchain.primary.pojo.enums.OrderStatus.DRIVER_ASSIGNED,
                            com.bt.fretchain.primary.pojo.enums.OrderStatus.ACCEPTED, com.bt.fretchain.primary.pojo.enums.OrderStatus.PICKUP_STARTED, com.bt.fretchain.primary.pojo.enums.OrderStatus.PICKUP_ARRIVED,
                            com.bt.fretchain.primary.pojo.enums.OrderStatus.LOADING_STARTED, com.bt.fretchain.primary.pojo.enums.OrderStatus.LOADING_COMPLETED, com.bt.fretchain.primary.pojo.enums.OrderStatus.IN_TRANSIT,
                            com.bt.fretchain.primary.pojo.enums.OrderStatus.DROP_ARRIVED, com.bt.fretchain.primary.pojo.enums.OrderStatus.UNLOADING_STARTED, com.bt.fretchain.primary.pojo.enums.OrderStatus.UNLOADING_COMPLETED);
                    default -> null;
                };
                if (in != null) predicates.add(root.get("orderStatus").in(in));
                else predicates.add(cb.not(root.get("orderStatus").in(com.bt.fretchain.primary.pojo.enums.OrderStatus.DRAFT, com.bt.fretchain.primary.pojo.enums.OrderStatus.SAVED)));
            }

            if (request.getFilters() != null) {

                if (request.getFilters().getOrderStatus() != null) {
                    predicates.add(
                            cb.equal(
                                    root.get("orderStatus"),
                                    request.getFilters().getOrderStatus()
                            )
                    );
                }

                if (request.getFilters().getOrderType() != null) {
                    predicates.add(
                            cb.equal(
                                    root.get("orderType"),
                                    request.getFilters().getOrderType()
                            )
                    );
                }

                if (request.getFilters().getPickupType() != null) {
                    predicates.add(
                            cb.equal(
                                    root.get("pickupType"),
                                    request.getFilters().getPickupType()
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

                if (request.getFilters().getVehicleCategoryUuid() != null
                        && !request.getFilters().getVehicleCategoryUuid().isBlank()) {

                    predicates.add(
                            cb.equal(
                                    root.get("vehicleCategory").get("uuid"),
                                    request.getFilters().getVehicleCategoryUuid()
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


    @Override
    @Transactional(readOnly = true)
    public List<AvailableDriverResponse> getAvailableDrivers(
            String orderUuid,
            SystemUser user
    ) {

        FreightOrder order =
                freightOrderRepository
                        .findByUuidAndDeletedFalse(orderUuid)
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "freight.order.not.found"
                                )
                        );

//        validateOrderAccess(order, user);

        return dispatch.freightCandidates(order, null, 50, null, null).stream()
                .map(c -> AvailableDriverResponse.builder()
                        .driverUuid(c.getDriverUuid())
                        .fullName(c.getFullName())
                        .mobile(c.getMobile())
                        .countryCode(c.getCountryCode())
                        .profileImageUrl(c.getProfileImageUrl())
                        .vendorName(c.getVendorName())
                        .overallRating(c.getRating())
                        .distanceKm(c.getDistanceKm())
                        .lastLocationUpdatedAt(c.getLastLocationUpdatedAt())
                        .vehicleNumber(c.getVehicleNumber())
                        .vehicleCategoryNameEn(c.getVehicleCategory())
                        .verified(true).available(true).onlineStatus(true)
                        .build())
                .toList();
    }


    @Override
    @Transactional
    public int autoDispatch(String orderUuid, SystemUser user) {
        FreightOrder order = freightOrderRepository.findByUuidAndDeletedFalse(orderUuid)
                .orElseThrow(() -> new ResourceNotFoundException("freight.order.not.found"));
        if (order.getDriver() != null) {
            throw new BadRequestException("freight.order.driver.already.assigned");
        }
        if (!assignable(order)) {
            throw new BadRequestException("freight.order.cancelled");
        }
        offers.cancelOpen(order, "Re-dispatched");
        int n = offers.dispatchNext(order, true);
        if (n == 0) {
            throw new BadRequestException("freight.driver.none");
        }
        return n;
    }

    @Override
    @Transactional
     public  DriverAssignmentDTO.AssignResponse assignDriver(
            String orderUuid,
            DriverAssignmentDTO.AssignRequest request,
            SystemUser user
    ) {

        FreightOrder order =
                freightOrderRepository
                        .findByUuidAndDeletedFalse(orderUuid)
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "freight.order.not.found"
                                )
                        );

        if (order.getOrderStatus() == OrderStatus.CANCELLED_BY_CUSTOMER) {

            throw new BadRequestException(
                    "freight.order.cancelled"
            );
        }

        if (order.getDriver() != null) {
            throw new BadRequestException(
                    "freight.order.driver.already.assigned"
            );
        }

        Driver driver =
                driverRepository
                        .findByUuidAndDeletedFalse(
                                request.getDriverUuid()
                        )
                        .orElseThrow(() ->
                                new ResourceNotFoundException(
                                        "driver.not.found"
                                )
                        );

        if (!Boolean.TRUE.equals(driver.getVerified())) {

            throw new BadRequestException(
                    "driver.not.verified"
            );
        }


        if (!Boolean.TRUE.equals(driver.getAvailable())) {

            throw new BadRequestException(
                    "driver.not.available"
            );
        }


        if (!Boolean.TRUE.equals(driver.getOnlineStatus())) {

            throw new BadRequestException(
                    "driver.not.online"
            );
        }


        if (driver.getVehicle() == null) {

            throw new ResourceNotFoundException(
                    "driver.vehicle.not.assigned"
            );
        }

        if (order.getVehicleCategory() == null
                || driver.getVehicle().getVehicleCategory() == null) {

            throw new ResourceNotFoundException(
                    "vehicle.category.not.configured"
            );
        }


        if (!order.getVehicleCategory()
                .getRecordId()
                .equals(
                        driver.getVehicle()
                                .getVehicleCategory()
                                .getRecordId()
                )) {

            throw new BadRequestException(
                    "driver.vehicle.category.mismatch"
            );
        }

        if (dispatch.freightBlockingReason(driver, order) != null) {
            throw new BadRequestException("driver.not.available");
        }

        OrderDriverAssignment savedAssignment =
                offers.offerManual(order, driver, "Admin: " + user.getFullName(), user.getRecordId());

        return DriverAssignmentDTO.AssignResponse.builder()

                .assignmentUuid(
                        savedAssignment.getUuid()
                )

                .orderUuid(
                        order.getUuid()
                )

                .orderNumber(
                        order.getOrderNumber()
                )

                .driverUuid(
                        driver.getUuid()
                )

                .driverName(
                        driver.getFullName()
                )

                .assignmentStatus(
                        savedAssignment
                                .getAssignmentStatus()
                )

                .build();
    }
}