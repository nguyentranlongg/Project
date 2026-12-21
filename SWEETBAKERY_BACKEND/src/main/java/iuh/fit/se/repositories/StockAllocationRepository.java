package iuh.fit.se.repositories;

import iuh.fit.se.entities.StockAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface StockAllocationRepository extends JpaRepository<StockAllocation, String> {
    List<StockAllocation> findByRefIdAndReleasedFalse(String refId);

    boolean existsByRefIdAndReleasedFalse(String refId);

    boolean existsByRefId(String refId);
}
