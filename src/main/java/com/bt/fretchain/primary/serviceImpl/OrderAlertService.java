package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.dto.AlertDTO;
import com.bt.fretchain.primary.pojo.FreightOrder;
import com.bt.fretchain.primary.pojo.FreightOrderStatusLog;
import com.bt.fretchain.primary.pojo.StoreOrder;
import com.bt.fretchain.primary.pojo.enums.OrderStatus;
import com.bt.fretchain.primary.pojo.enums.StoreOrderStatus;
import com.bt.fretchain.primary.pojo.enums.StoreType;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * Feeds the popup + sound in the web panels. The panel asks every few seconds "anything placed since <time>?"
 * and sends back the serverTime it got last, so no order is missed or announced twice.
 */
@Service
public class OrderAlertService {

    private static final int MAX_ITEMS = 20;

    @PersistenceContext
    private EntityManager em;

    /** Platform admin: freight, shop and food orders. */
    @Transactional(readOnly = true)
    public AlertDTO.Response forAdmin(LocalDateTime since) {
        AlertDTO.Response out = new AlertDTO.Response();
        if (since != null) {
            out.getItems().addAll(freightSince(since));
            out.getItems().addAll(storeSince(since, null, null));
            out.getItems().sort(Comparator.comparing(AlertDTO.Item::getPlacedAt, Comparator.nullsLast(Comparator.naturalOrder())));
            trim(out);
        }
        long freight = ((Number) em.createQuery("select count(o) from FreightOrder o where o.deleted = false and o.orderStatus in :st")
                .setParameter("st", List.of(OrderStatus.PLACED, OrderStatus.DRIVER_REQUESTED)).getSingleResult()).longValue();
        long store = ((Number) em.createQuery("select count(o) from StoreOrder o where o.deleted = false and o.status = :st")
                .setParameter("st", StoreOrderStatus.PLACED).getSingleResult()).longValue();
        out.setWaiting(freight + store);
        return out;
    }

    /** A shop or restaurant: only its own orders. */
    @Transactional(readOnly = true)
    public AlertDTO.Response forStore(StoreType type, Long storeId, LocalDateTime since) {
        AlertDTO.Response out = new AlertDTO.Response();
        if (since != null) {
            out.getItems().addAll(storeSince(since, type, storeId));
            trim(out);
        }
        String field = type == StoreType.SHOP ? "shop" : "restaurant";
        out.setWaiting(((Number) em.createQuery("select count(o) from StoreOrder o where o.deleted = false and o.status = :st and o." + field + ".recordId = :id")
                .setParameter("st", StoreOrderStatus.PLACED).setParameter("id", storeId).getSingleResult()).longValue());
        return out;
    }

    private List<AlertDTO.Item> freightSince(LocalDateTime since) {
        // an order is "new" when its PLACED entry was written (drafts have none)
        List<FreightOrderStatusLog> logs = em.createQuery(
                        "select l from FreightOrderStatusLog l join fetch l.freightOrder o where l.orderStatus = :st and l.statusTime > :since and o.deleted = false order by l.statusTime asc",
                        FreightOrderStatusLog.class)
                .setParameter("st", OrderStatus.PLACED).setParameter("since", since).setMaxResults(MAX_ITEMS).getResultList();
        return logs.stream().map(l -> {
            FreightOrder o = l.getFreightOrder();
            AlertDTO.Item i = new AlertDTO.Item();
            i.setType("FREIGHT");
            i.setUuid(o.getUuid());
            i.setOrderNumber(o.getOrderNumber());
            i.setTitle((o.getOrderType() == null ? "Freight" : pretty(o.getOrderType().name())) + " order");
            i.setCustomerName(o.getCustomer() == null ? null : o.getCustomer().getFullName());
            i.setTotalAmount(o.getTotalAmount());
            i.setStatus(o.getOrderStatus() == null ? null : o.getOrderStatus().name());
            i.setPlacedAt(l.getStatusTime());
            return i;
        }).toList();
    }

    private List<AlertDTO.Item> storeSince(LocalDateTime since, StoreType type, Long storeId) {
        String where = "";
        if (type != null) where = " and o." + (type == StoreType.SHOP ? "shop" : "restaurant") + ".recordId = :id";
        var q = em.createQuery("select o from StoreOrder o where o.deleted = false and o.createdAt > :since" + where + " order by o.createdAt asc", StoreOrder.class)
                .setParameter("since", since).setMaxResults(MAX_ITEMS);
        if (type != null) q.setParameter("id", storeId);
        return q.getResultList().stream().map(o -> {
            AlertDTO.Item i = new AlertDTO.Item();
            i.setType(o.getStoreType() == StoreType.SHOP ? "SHOP" : "FOOD");
            i.setUuid(o.getUuid());
            i.setOrderNumber(o.getOrderNumber());
            i.setTitle(o.getStoreType() == StoreType.SHOP ? "Shop order" : "Food order");
            i.setStoreName(o.getStoreName());
            i.setCustomerName(o.getContactName());
            i.setTotalAmount(o.getTotalAmount());
            i.setStatus(o.getStatus().name());
            i.setAutoAccepted(o.getStatus() != StoreOrderStatus.PLACED);
            i.setPlacedAt(o.getCreatedAt());
            return i;
        }).toList();
    }

    private static void trim(AlertDTO.Response r) {
        if (r.getItems().size() > MAX_ITEMS) r.setItems(r.getItems().subList(0, MAX_ITEMS));
    }

    private static String pretty(String code) {
        String t = code.replace('_', ' ').toLowerCase();
        return Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
