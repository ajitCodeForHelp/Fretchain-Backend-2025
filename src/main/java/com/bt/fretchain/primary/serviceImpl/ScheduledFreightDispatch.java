package com.bt.fretchain.primary.serviceImpl;

import com.bt.fretchain.primary.pojo.FreightOrder;
import com.bt.fretchain.primary.pojo.enums.AssignmentMode;
import com.bt.fretchain.primary.repository.FreightOrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * Freight jobs the customer scheduled for later. In AUTO mode they are offered to drivers when the pickup time comes
 * within the lead time (Dispatch settings), so a driver is not blocked for hours. In MANUAL mode staff assign them by hand
 * from the order list at any time. A job nobody took is offered again every minute until it is taken (or cancelled).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledFreightDispatch {

    private final FreightOrderRepository orders;
    private final OfferService offers;
    private final DispatchService dispatch;

    @Scheduled(fixedDelay = 60_000, initialDelay = 45_000)
    @Transactional
    public void offerDueJobs() {
        var st = dispatch.settings();
        if (st.getFreightMode() != AssignmentMode.AUTO) return;
        LocalDateTime limit = LocalDateTime.now().plusMinutes(st.getFreightScheduleLeadMinutes());
        for (FreightOrder o : orders.findScheduledDue(limit)) {
            try {
                int sent = offers.dispatchNext(o);
                if (sent > 0) log.info("Scheduled freight order {} offered to {} driver(s)", o.getOrderNumber(), sent);
            } catch (Exception e) {
                log.warn("Could not offer scheduled order {}: {}", o.getOrderNumber(), e.getMessage());
            }
        }
    }
}
