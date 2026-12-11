package com.bulkbridge.dataimport.repository;

import com.bulkbridge.dataimport.entity.ImportJob;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ImportJobRepository extends JpaRepository<ImportJob, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from ImportJob j where j.id = :id")
    Optional<ImportJob> findLockedById(@Param("id") UUID id);

    @Modifying(clearAutomatically = true)
    @Query(
            "update ImportJob j set j.status = com.bulkbridge.dataimport.enums.ImportStatus.PROCESSING, "
                    + "j.startedAt = :now where j.id = :id and j.status = com.bulkbridge.dataimport.enums.ImportStatus.PENDING")
    int claim(@Param("id") UUID id, @Param("now") Instant now);
}
