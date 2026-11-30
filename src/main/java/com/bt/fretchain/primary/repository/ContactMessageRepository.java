package com.bt.fretchain.primary.repository;

import com.bt.fretchain.primary.pojo.ContactMessage;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContactMessageRepository extends JpaRepository<ContactMessage, Long> {
}
