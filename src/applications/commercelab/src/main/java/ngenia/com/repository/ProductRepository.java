package ngenia.com.repository;

import ngenia.com.domain.Product;
import org.springframework.data.jpa.repository.JpaRepository;

/** @author bpabdelkader */
public interface ProductRepository extends JpaRepository<Product, String> {}
