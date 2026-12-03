package com.moneyreserve.repository;

import com.moneyreserve.domain.BiStartingPicture;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BiStartingPictureRepository extends JpaRepository<BiStartingPicture, UUID> {

  @Modifying
  @Query("DELETE FROM BiStartingPicture p WHERE p.userId = :user")
  int deleteByUserId(@Param("user") UUID user);
}
