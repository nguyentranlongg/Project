package iuh.fit.se.repositories;

import iuh.fit.se.entities.VnPayTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface VnPayTransactionRepository extends JpaRepository<VnPayTransaction, String> {
    List<VnPayTransaction> findByStatusAndStockReservedTrueAndCreatedAtBefore(String status, LocalDateTime createdAt);
}
