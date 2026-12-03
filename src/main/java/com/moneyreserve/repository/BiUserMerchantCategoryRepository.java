package com.moneyreserve.repository;

import com.moneyreserve.domain.BiUserMerchantCategory;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BiUserMerchantCategoryRepository
    extends JpaRepository<BiUserMerchantCategory, UUID> {

  Optional<BiUserMerchantCategory> findByUserIdAndMerchantKey(UUID userId, String merchantKey);

  List<BiUserMerchantCategory> findAllByUserIdOrderByMerchantKeyAsc(UUID userId);

  /**
   * Customers' own shop choices, counted: [merchantKey, categoryId, distinct customers]. Counts
   * only, for the admin's "Suggested by customers" list (V1.35.0); no user id leaves this query.
   */
  @org.springframework.data.jpa.repository.Query(
      "select c.merchantKey, c.categoryId, count(distinct c.userId) from BiUserMerchantCategory c"
          + " group by c.merchantKey, c.categoryId")
  List<Object[]> countChoicesByMerchantAndCategory();
}
