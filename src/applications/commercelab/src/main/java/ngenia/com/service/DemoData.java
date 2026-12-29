package ngenia.com.service;

import ngenia.com.domain.Product;
import ngenia.com.repository.ProductRepository;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;
import java.util.List;

/** @author bpabdelkader */
@Configuration
public class DemoData {
    @Bean
    ApplicationRunner seedProducts(ProductRepository products) {
        return arguments -> {
            List<Product> sampleProducts = List.of(
                    new Product("book-otel", "OpenTelemetry in Practice", new BigDecimal("39.90"), 30),
                    new Product("keyboard-mech", "Mechanical Keyboard", new BigDecimal("89.00"), 12),
                    new Product("coffee-beans", "Training Coffee", new BigDecimal("14.50"), 50)
            );
            for (Product product : sampleProducts) {
                if (!products.existsById(product.getSku())) {
                    products.save(product);
                }
            }
        };
    }
}
