package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.FinanceSetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FinanceSettingRepository extends JpaRepository<FinanceSetting, Long> {

    Optional<FinanceSetting> findTopByOrderByRecordIdAsc();
}
