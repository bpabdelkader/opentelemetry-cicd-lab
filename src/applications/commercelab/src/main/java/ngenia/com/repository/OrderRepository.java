package ngenia.com.repository;

import ngenia.com.domain.PurchaseOrder;
import org.springframework.data.jpa.repository.JpaRepository;

/** @author bpabdelkader */
public interface OrderRepository extends JpaRepository<PurchaseOrder, String> {}
