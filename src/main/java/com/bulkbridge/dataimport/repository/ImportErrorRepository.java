package com.bulkbridge.dataimport.repository;

import com.bulkbridge.dataimport.entity.ImportError;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ImportErrorRepository extends JpaRepository<ImportError, Long> {

    Page<ImportError> findByImportJobId(UUID importJobId, Pageable pageable);

    Slice<ImportError> findByImportJobIdAndIdGreaterThanOrderByIdAsc(
            UUID importJobId, long id, Pageable pageable);
}
