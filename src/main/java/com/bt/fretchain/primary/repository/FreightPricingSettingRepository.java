package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.FreightPricingSetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FreightPricingSettingRepository extends JpaRepository<FreightPricingSetting, Long> {

    Optional<FreightPricingSetting> findTopByOrderByRecordIdAsc();
}
