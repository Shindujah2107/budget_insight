package com.moneyreserve.repository;

import com.moneyreserve.domain.BiPremiumGrantEvent;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BiPremiumGrantEventRepository extends JpaRepository<BiPremiumGrantEvent, UUID> {

  List<BiPremiumGrantEvent> findAllByUserIdOrderByAtDesc(UUID userId);

  @org.springframework.data.jpa.repository.Modifying
  @org.springframework.transaction.annotation.Transactional
  @org.springframework.data.jpa.repository.Query("delete from BiPremiumGrantEvent x where x.userId = :userId")
  int deleteByUserId(@org.springframework.data.repository.query.Param("userId") UUID userId);
}
