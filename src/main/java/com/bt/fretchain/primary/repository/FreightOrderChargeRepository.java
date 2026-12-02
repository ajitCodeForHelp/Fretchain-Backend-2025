package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.FreightOrderCharge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FreightOrderChargeRepository extends JpaRepository<FreightOrderCharge, Long> {

    List<FreightOrderCharge> findByFreightOrder_RecordIdOrderBySortOrderAscRecordIdAsc(Long freightOrderId);

    @Modifying
    @Query("delete from FreightOrderCharge c where c.freightOrder.recordId = :orderId and (c.actual = false or c.actual is null)")
    void deleteEstimateLines(Long orderId);
}
