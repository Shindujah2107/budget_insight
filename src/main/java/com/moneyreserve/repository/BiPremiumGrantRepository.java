package com.moneyreserve.repository;

import com.moneyreserve.domain.BiPremiumGrant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BiPremiumGrantRepository extends JpaRepository<BiPremiumGrant, UUID> {

  List<BiPremiumGrant> findAllByUserIdOrderByStartsOnDesc(UUID userId);

  /** Grants not revoked: the admin's "Active and upcoming" list is filtered from these by date. */
  List<BiPremiumGrant> findAllByRevokedAtIsNullOrderByEndsOnAsc();

  @org.springframework.data.jpa.repository.Modifying
  @org.springframework.transaction.annotation.Transactional
  @org.springframework.data.jpa.repository.Query("delete from BiPremiumGrant x where x.userId = :userId")
  int deleteByUserId(@org.springframework.data.repository.query.Param("userId") UUID userId);
}
